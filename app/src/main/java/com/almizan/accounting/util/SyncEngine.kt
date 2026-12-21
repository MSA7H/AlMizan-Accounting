package com.almizan.accounting.util

import com.almizan.accounting.data.local.DeviceIdentityStore
import com.almizan.accounting.data.local.dao.SyncDao
import com.almizan.accounting.data.local.entity.CompanySettingsEntity
import com.almizan.accounting.data.local.entity.SyncMode
import com.almizan.accounting.data.local.entity.SyncOutboxEntity
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Unified Multi-Admin Synchronization Engine supporting 3 Iraq-compatible backends:
 * 1. WINDOWS_BRIDGE — Local shop Sync Hub inside AlMizan-PrintBridge-Win7-x86.exe (zero account, zero internet)
 * 2. SUPABASE — Free Cloud PostgreSQL REST API (works 100% in Iraq over 4G/5G/Wi-Fi via GitHub login)
 * 3. FIREBASE_RTDB — Free Spark Firebase Realtime Database REST API
 */
object SyncEngine {

    private val gson = Gson()

    suspend fun syncOnce(
        settings: CompanySettingsEntity,
        syncDao: SyncDao,
        deviceStore: DeviceIdentityStore,
        applyRemoteEvent: suspend (RemoteSyncEvent) -> Boolean
    ): Result<SyncRunResult> = withContext(Dispatchers.IO) {
        runCatching {
            validateConfig(settings)
            val shopCode = SyncCodec.sanitizeShopCode(settings.syncShopCode)
            val deviceId = deviceStore.deviceId

            // 1. Push all local pending outbox events first
            val pending = syncDao.getPendingOutbox(limit = 60)
            var pushedCount = 0
            for (item in pending) {
                pushEventToBackend(settings, shopCode, deviceId, item)
                syncDao.markPushed(item.eventId)
                pushedCount++
            }

            // 2. Pull remote events since our cursor
            val pullBundle = pullEventsFromBackend(settings, shopCode, deviceStore)
            var appliedCount = 0
            var maxSeq = deviceStore.lastPulledSeq
            var maxTs = deviceStore.lastPulledTimestamp

            for (ev in pullBundle.events) {
                if (ev.seq > maxSeq) maxSeq = ev.seq
                if (ev.timestampMillis > maxTs) maxTs = ev.timestampMillis

                if (ev.deviceId.equals(deviceId, ignoreCase = true)) {
                    // Our own event echoed back from server — mark applied & skip
                    continue
                }
                if (syncDao.isApplied(ev.eventId)) {
                    continue
                }
                val applied = applyRemoteEvent(ev)
                if (applied) {
                    appliedCount++
                }
            }

            if (pullBundle.latestSeq > maxSeq && pullBundle.events.isEmpty()) {
                // Only advance seq if server had no unapplied events beyond cursor
                maxSeq = maxOf(maxSeq, deviceStore.lastPulledSeq)
            }
            if (maxSeq > deviceStore.lastPulledSeq) {
                deviceStore.lastPulledSeq = maxSeq
            }
            if (maxTs > deviceStore.lastPulledTimestamp) {
                deviceStore.lastPulledTimestamp = maxTs
            }
            deviceStore.lastSyncAtMillis = System.currentTimeMillis()

            val msg = when {
                pushedCount > 0 && appliedCount > 0 -> "تم رفع $pushedCount وتطبيق $appliedCount حركة من الأجهزة الأخرى ✓"
                pushedCount > 0 -> "تم رفع $pushedCount حركة للمزامنة ✓"
                appliedCount > 0 -> "تم استلام وتطبيق $appliedCount حركة جديدة ✓"
                else -> "البيانات متزامنة بالكامل ✓"
            }

            SyncRunResult(
                pushedCount = pushedCount,
                pulledCount = pullBundle.events.size,
                appliedCount = appliedCount,
                remoteHasSnapshot = pullBundle.hasSnapshot,
                remoteSnapshotId = pullBundle.snapshotId,
                message = msg
            )
        }
    }

    suspend fun publishSnapshot(
        settings: CompanySettingsEntity,
        actorName: String,
        backupJson: String,
        deviceStore: DeviceIdentityStore
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            validateConfig(settings)
            val shopCode = SyncCodec.sanitizeShopCode(settings.syncShopCode)
            val snapId = "SNAP-${deviceStore.deviceId}-${UUID.randomUUID().toString().take(8)}"
            val now = System.currentTimeMillis()
            val backupB64 = SyncCodec.toBase64Utf8(backupJson)

            when (settings.syncMode) {
                SyncMode.SUPABASE -> {
                    val base = cleanBaseUrl(settings.syncCloudUrl)
                    // Query latest seq for this shop so joining devices start cleanly after this snapshot
                    val latestSeq = fetchSupabaseLatestSeq(base, settings.syncApiKey.trim(), shopCode)
                    val body = JsonObject().apply {
                        addProperty("shop_code", shopCode)
                        addProperty("snapshot_id", snapId)
                        addProperty("snapshot_seq", latestSeq)
                        addProperty("actor", actorName)
                        addProperty("ts", now)
                        addProperty("backup_base64", backupB64)
                    }
                    val headers = supabaseHeaders(settings.syncApiKey.trim()).toMutableMap()
                    headers["Prefer"] = "resolution=merge-duplicates,return=minimal"
                    val res = httpRequest(
                        method = "POST",
                        urlStr = "$base/rest/v1/almizan_sync_snapshots?on_conflict=shop_code",
                        headers = headers,
                        body = gson.toJson(body),
                        timeoutMs = 25000
                    )
                    if (res.code !in 200..299) {
                        error("فشل رفع النسخة الأساسية إلى Supabase (HTTP ${res.code}): ${res.body.take(180)}")
                    }
                    deviceStore.lastPulledSeq = maxOf(deviceStore.lastPulledSeq, latestSeq)
                    deviceStore.appliedSnapshotId = snapId
                    deviceStore.lastSyncAtMillis = now
                    "تم رفع النسخة الأساسية إلى Supabase ✓ (رقم التسلسل #$latestSeq)"
                }

                SyncMode.FIREBASE_RTDB -> {
                    val base = cleanBaseUrl(settings.syncCloudUrl)
                    val authQuery = buildFirebaseAuthQuery(settings.syncApiKey.trim())
                    val body = JsonObject().apply {
                        addProperty("snapshotId", snapId)
                        addProperty("snapshotSeq", 0L)
                        addProperty("actor", actorName)
                        addProperty("ts", now)
                        addProperty("backupBase64", backupB64)
                    }
                    val res = httpRequest(
                        method = "PUT",
                        urlStr = "$base/almizan/$shopCode/snapshot.json$authQuery",
                        headers = mapOf("Content-Type" to "application/json; charset=utf-8"),
                        body = gson.toJson(body),
                        timeoutMs = 25000
                    )
                    if (res.code !in 200..299) {
                        error("فشل رفع النسخة إلى Firebase (HTTP ${res.code}): ${res.body.take(180)}")
                    }
                    deviceStore.lastPulledTimestamp = now
                    deviceStore.appliedSnapshotId = snapId
                    deviceStore.lastSyncAtMillis = now
                    "تم رفع النسخة الأساسية إلى Firebase RTDB ✓"
                }

                else -> {
                    val bridgeUrl = "http://${settings.bridgeHost.trim()}:${settings.bridgePort}/api/sync/snapshot"
                    val body = JsonObject().apply {
                        addProperty("shopCode", shopCode)
                        addProperty("snapshotId", snapId)
                        addProperty("actor", actorName)
                        addProperty("ts", now)
                        addProperty("backupBase64", backupB64)
                    }
                    val res = httpRequest(
                        method = "POST",
                        urlStr = bridgeUrl,
                        headers = bridgeHeaders(settings.bridgeToken.trim()),
                        body = gson.toJson(body),
                        timeoutMs = 25000
                    )
                    if (res.code !in 200..299) {
                        error("فشل رفع النسخة إلى جسر ويندوز 7 (HTTP ${res.code}): ${res.body.take(180)}")
                    }
                    val obj = runCatching { JsonParser.parseString(res.body).asJsonObject }.getOrNull()
                    val seq = obj?.get("snapshotSeq")?.asLong ?: 0L
                    deviceStore.lastPulledSeq = maxOf(deviceStore.lastPulledSeq, seq)
                    deviceStore.appliedSnapshotId = snapId
                    deviceStore.lastSyncAtMillis = now
                    "تم رفع النسخة الأساسية إلى جسر ويندوز 7 ✓ (تسلسل #$seq)"
                }
            }
        }
    }

    suspend fun fetchSnapshot(
        settings: CompanySettingsEntity
    ): Result<RemoteSyncSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            validateConfig(settings)
            val shopCode = SyncCodec.sanitizeShopCode(settings.syncShopCode)

            when (settings.syncMode) {
                SyncMode.SUPABASE -> {
                    val base = cleanBaseUrl(settings.syncCloudUrl)
                    val encodedShop = URLEncoder.encode(shopCode, "UTF-8")
                    val res = httpRequest(
                        method = "GET",
                        urlStr = "$base/rest/v1/almizan_sync_snapshots?shop_code=eq.$encodedShop&select=snapshot_id,snapshot_seq,actor,ts,backup_base64&limit=1",
                        headers = supabaseHeaders(settings.syncApiKey.trim()),
                        body = null,
                        timeoutMs = 25000
                    )
                    if (res.code !in 200..299) {
                        error("تعذر قراءة النسخة من Supabase (HTTP ${res.code}): ${res.body.take(180)}")
                    }
                    val arr = JsonParser.parseString(res.body).asJsonArray
                    if (arr.size() == 0) {
                        return@runCatching RemoteSyncSnapshot(exists = false)
                    }
                    val row = arr[0].asJsonObject
                    val b64 = row.strOrEmpty("backup_base64")
                    RemoteSyncSnapshot(
                        exists = b64.isNotBlank(),
                        snapshotId = row.strOrEmpty("snapshot_id"),
                        snapshotSeq = row.longOrZero("snapshot_seq"),
                        actor = row.strOrEmpty("actor"),
                        timestampMillis = row.longOrZero("ts"),
                        backupJson = SyncCodec.fromBase64Utf8(b64)
                    )
                }

                SyncMode.FIREBASE_RTDB -> {
                    val base = cleanBaseUrl(settings.syncCloudUrl)
                    val authQuery = buildFirebaseAuthQuery(settings.syncApiKey.trim())
                    val res = httpRequest(
                        method = "GET",
                        urlStr = "$base/almizan/$shopCode/snapshot.json$authQuery",
                        headers = mapOf("Accept" to "application/json"),
                        body = null,
                        timeoutMs = 25000
                    )
                    if (res.code !in 200..299) {
                        error("تعذر قراءة النسخة من Firebase (HTTP ${res.code}): ${res.body.take(180)}")
                    }
                    val trimmed = res.body.trim()
                    if (trimmed.isEmpty() || trimmed == "null") {
                        return@runCatching RemoteSyncSnapshot(exists = false)
                    }
                    val row = JsonParser.parseString(trimmed).asJsonObject
                    val b64 = row.strOrEmpty("backupBase64")
                    RemoteSyncSnapshot(
                        exists = b64.isNotBlank(),
                        snapshotId = row.strOrEmpty("snapshotId"),
                        snapshotSeq = row.longOrZero("snapshotSeq"),
                        actor = row.strOrEmpty("actor"),
                        timestampMillis = row.longOrZero("ts"),
                        backupJson = SyncCodec.fromBase64Utf8(b64)
                    )
                }

                else -> {
                    val bridgeUrl = "http://${settings.bridgeHost.trim()}:${settings.bridgePort}/api/sync/snapshot-get"
                    val body = JsonObject().apply { addProperty("shopCode", shopCode) }
                    val res = httpRequest(
                        method = "POST",
                        urlStr = bridgeUrl,
                        headers = bridgeHeaders(settings.bridgeToken.trim()),
                        body = gson.toJson(body),
                        timeoutMs = 25000
                    )
                    if (res.code !in 200..299) {
                        error("تعذر قراءة النسخة من جسر ويندوز 7 (HTTP ${res.code}): ${res.body.take(180)}")
                    }
                    val obj = JsonParser.parseString(res.body).asJsonObject
                    val exists = obj.get("hasSnapshot")?.asBoolean == true
                    if (!exists) return@runCatching RemoteSyncSnapshot(exists = false)
                    val b64 = obj.strOrEmpty("backupBase64")
                    RemoteSyncSnapshot(
                        exists = b64.isNotBlank(),
                        snapshotId = obj.strOrEmpty("snapshotId"),
                        snapshotSeq = obj.longOrZero("snapshotSeq"),
                        actor = obj.strOrEmpty("actor"),
                        timestampMillis = obj.longOrZero("ts"),
                        backupJson = SyncCodec.fromBase64Utf8(b64)
                    )
                }
            }
        }
    }

    // --- Backend Transport Internals ---

    private data class PullBundle(
        val events: List<RemoteSyncEvent>,
        val latestSeq: Long = 0L,
        val hasSnapshot: Boolean = false,
        val snapshotId: String = ""
    )

    private fun validateConfig(settings: CompanySettingsEntity) {
        when (settings.syncMode) {
            SyncMode.SUPABASE -> {
                require(settings.syncCloudUrl.trim().startsWith("http")) {
                    "أدخل رابط مشروع Supabase (مثال: https://xxxx.supabase.co)"
                }
                require(settings.syncApiKey.isNotBlank()) {
                    "أدخل مفتاح Supabase (anon public key)"
                }
            }
            SyncMode.FIREBASE_RTDB -> {
                require(settings.syncCloudUrl.trim().startsWith("http")) {
                    "أدخل رابط قاعدة بيانات Firebase RTDB (مثال: https://xxx-default-rtdb.firebaseio.com)"
                }
            }
            else -> {
                require(settings.bridgeHost.isNotBlank()) {
                    "أدخل عنوان IP لجسر ويندوز 7 أولاً من إعدادات جسر الطباعة"
                }
            }
        }
    }

    private fun pushEventToBackend(
        settings: CompanySettingsEntity,
        shopCode: String,
        deviceId: String,
        item: SyncOutboxEntity
    ) {
        val payloadB64 = SyncCodec.toBase64Utf8(item.payloadJson)
        when (settings.syncMode) {
            SyncMode.SUPABASE -> {
                val base = cleanBaseUrl(settings.syncCloudUrl)
                val body = JsonObject().apply {
                    addProperty("shop_code", shopCode)
                    addProperty("event_id", item.eventId)
                    addProperty("device_id", deviceId)
                    addProperty("actor", item.actorName)
                    addProperty("ts", item.timestampMillis)
                    addProperty("op_type", item.opType)
                    addProperty("payload_base64", payloadB64)
                }
                val headers = supabaseHeaders(settings.syncApiKey.trim()).toMutableMap()
                headers["Prefer"] = "resolution=ignore-duplicates,return=minimal"
                val res = httpRequest(
                    method = "POST",
                    urlStr = "$base/rest/v1/almizan_sync_events?on_conflict=event_id",
                    headers = headers,
                    body = gson.toJson(body),
                    timeoutMs = 12000
                )
                if (res.code !in 200..299 && res.code != 409) {
                    error("فشل إرسال الحركة إلى Supabase (HTTP ${res.code}): ${res.body.take(150)}")
                }
            }

            SyncMode.FIREBASE_RTDB -> {
                val base = cleanBaseUrl(settings.syncCloudUrl)
                val authQuery = buildFirebaseAuthQuery(settings.syncApiKey.trim())
                val key = "${item.timestampMillis.toString().padStart(13, '0')}_${item.eventId}"
                val body = JsonObject().apply {
                    addProperty("eventId", item.eventId)
                    addProperty("deviceId", deviceId)
                    addProperty("actor", item.actorName)
                    addProperty("ts", item.timestampMillis)
                    addProperty("opType", item.opType)
                    addProperty("payloadBase64", payloadB64)
                }
                val res = httpRequest(
                    method = "PUT",
                    urlStr = "$base/almizan/$shopCode/events/$key.json$authQuery",
                    headers = mapOf("Content-Type" to "application/json; charset=utf-8"),
                    body = gson.toJson(body),
                    timeoutMs = 12000
                )
                if (res.code !in 200..299) {
                    error("فشل إرسال الحركة إلى Firebase (HTTP ${res.code}): ${res.body.take(150)}")
                }
            }

            else -> {
                val bridgeUrl = "http://${settings.bridgeHost.trim()}:${settings.bridgePort}/api/sync/push"
                val body = JsonObject().apply {
                    addProperty("shopCode", shopCode)
                    addProperty("eventId", item.eventId)
                    addProperty("deviceId", deviceId)
                    addProperty("actor", item.actorName)
                    addProperty("ts", item.timestampMillis)
                    addProperty("opType", item.opType)
                    addProperty("payloadBase64", payloadB64)
                }
                val res = httpRequest(
                    method = "POST",
                    urlStr = bridgeUrl,
                    headers = bridgeHeaders(settings.bridgeToken.trim()),
                    body = gson.toJson(body),
                    timeoutMs = 8000
                )
                if (res.code !in 200..299) {
                    error("فشل إرسال الحركة إلى جسر ويندوز 7 (HTTP ${res.code}): ${res.body.take(150)}")
                }
            }
        }
    }

    private fun pullEventsFromBackend(
        settings: CompanySettingsEntity,
        shopCode: String,
        deviceStore: DeviceIdentityStore
    ): PullBundle {
        return when (settings.syncMode) {
            SyncMode.SUPABASE -> {
                val base = cleanBaseUrl(settings.syncCloudUrl)
                val encodedShop = URLEncoder.encode(shopCode, "UTF-8")
                val since = deviceStore.lastPulledSeq
                val res = httpRequest(
                    method = "GET",
                    urlStr = "$base/rest/v1/almizan_sync_events?shop_code=eq.$encodedShop&seq=gt.$since&order=seq.asc&limit=120",
                    headers = supabaseHeaders(settings.syncApiKey.trim()),
                    body = null,
                    timeoutMs = 12000
                )
                if (res.code !in 200..299) {
                    error("تعذر سحب حركات Supabase (HTTP ${res.code}): ${res.body.take(150)}")
                }
                val arr: JsonArray = JsonParser.parseString(res.body).asJsonArray
                val list = mutableListOf<RemoteSyncEvent>()
                var latest = since
                for (el in arr) {
                    val o = el.asJsonObject
                    val seq = o.longOrZero("seq")
                    if (seq > latest) latest = seq
                    val payloadB64 = o.strOrEmpty("payload_base64")
                    list.add(
                        RemoteSyncEvent(
                            seq = seq,
                            eventId = o.strOrEmpty("event_id"),
                            deviceId = o.strOrEmpty("device_id"),
                            actor = o.strOrEmpty("actor"),
                            timestampMillis = o.longOrZero("ts"),
                            opType = o.strOrEmpty("op_type"),
                            payloadJson = SyncCodec.fromBase64Utf8(payloadB64)
                        )
                    )
                }
                PullBundle(events = list, latestSeq = latest)
            }

            SyncMode.FIREBASE_RTDB -> {
                val base = cleanBaseUrl(settings.syncCloudUrl)
                val startTs = (deviceStore.lastPulledTimestamp - 2_000L).coerceAtLeast(0L)
                val startKey = "${startTs.toString().padStart(13, '0')}_"
                val qp = StringBuilder("?orderBy=%22\$key%22&startAt=%22${URLEncoder.encode(startKey, "UTF-8")}%22&limitToFirst=150")
                if (settings.syncApiKey.isNotBlank()) {
                    qp.append("&auth=").append(URLEncoder.encode(settings.syncApiKey.trim(), "UTF-8"))
                }
                val res = httpRequest(
                    method = "GET",
                    urlStr = "$base/almizan/$shopCode/events.json$qp",
                    headers = mapOf("Accept" to "application/json"),
                    body = null,
                    timeoutMs = 12000
                )
                if (res.code !in 200..299) {
                    error("تعذر سحب حركات Firebase (HTTP ${res.code}): ${res.body.take(150)}")
                }
                val trimmed = res.body.trim()
                if (trimmed.isEmpty() || trimmed == "null") {
                    return PullBundle(events = emptyList())
                }
                val root = JsonParser.parseString(trimmed).asJsonObject
                val list = root.entrySet()
                    .sortedBy { it.key }
                    .mapNotNull { (_, value) ->
                        if (!value.isJsonObject) return@mapNotNull null
                        val o = value.asJsonObject
                        RemoteSyncEvent(
                            seq = 0L,
                            eventId = o.strOrEmpty("eventId"),
                            deviceId = o.strOrEmpty("deviceId"),
                            actor = o.strOrEmpty("actor"),
                            timestampMillis = o.longOrZero("ts"),
                            opType = o.strOrEmpty("opType"),
                            payloadJson = SyncCodec.fromBase64Utf8(o.strOrEmpty("payloadBase64"))
                        )
                    }
                PullBundle(events = list)
            }

            else -> {
                val bridgeUrl = "http://${settings.bridgeHost.trim()}:${settings.bridgePort}/api/sync/pull"
                val body = JsonObject().apply {
                    addProperty("shopCode", shopCode)
                    addProperty("since", deviceStore.lastPulledSeq)
                    addProperty("limit", 120)
                }
                val res = httpRequest(
                    method = "POST",
                    urlStr = bridgeUrl,
                    headers = bridgeHeaders(settings.bridgeToken.trim()),
                    body = gson.toJson(body),
                    timeoutMs = 8000
                )
                if (res.code !in 200..299) {
                    error("تعذر الاتصال بمركز المزامنة في جسر ويندوز 7 (HTTP ${res.code})")
                }
                val obj = JsonParser.parseString(res.body).asJsonObject
                val latestSeq = obj.longOrZero("latestSeq")
                val hasSnap = obj.get("hasSnapshot")?.asBoolean == true
                val snapId = obj.strOrEmpty("snapshotId")
                val eventsArr = obj.getAsJsonArray("events") ?: JsonArray()
                val list = mutableListOf<RemoteSyncEvent>()
                for (el in eventsArr) {
                    val o = el.asJsonObject
                    list.add(
                        RemoteSyncEvent(
                            seq = o.longOrZero("seq"),
                            eventId = o.strOrEmpty("eventId"),
                            deviceId = o.strOrEmpty("deviceId"),
                            actor = o.strOrEmpty("actor"),
                            timestampMillis = o.longOrZero("ts"),
                            opType = o.strOrEmpty("opType"),
                            payloadJson = SyncCodec.fromBase64Utf8(o.strOrEmpty("payloadBase64"))
                        )
                    )
                }
                PullBundle(
                    events = list,
                    latestSeq = latestSeq,
                    hasSnapshot = hasSnap,
                    snapshotId = snapId
                )
            }
        }
    }

    private fun fetchSupabaseLatestSeq(baseUrl: String, apiKey: String, shopCode: String): Long {
        val encodedShop = URLEncoder.encode(shopCode, "UTF-8")
        val res = httpRequest(
            method = "GET",
            urlStr = "$baseUrl/rest/v1/almizan_sync_events?shop_code=eq.$encodedShop&select=seq&order=seq.desc&limit=1",
            headers = supabaseHeaders(apiKey),
            body = null,
            timeoutMs = 10000
        )
        if (res.code !in 200..299) return 0L
        return runCatching {
            val arr = JsonParser.parseString(res.body).asJsonArray
            if (arr.size() > 0) arr[0].asJsonObject.longOrZero("seq") else 0L
        }.getOrDefault(0L)
    }

    private fun cleanBaseUrl(url: String): String = url.trim().trimEnd('/')

    private fun buildFirebaseAuthQuery(apiKey: String): String {
        return if (apiKey.isBlank()) "" else "?auth=${URLEncoder.encode(apiKey, "UTF-8")}"
    }

    private fun supabaseHeaders(apiKey: String): Map<String, String> = mapOf(
        "apikey" to apiKey,
        "Authorization" to "Bearer $apiKey",
        "Content-Type" to "application/json; charset=utf-8",
        "Accept" to "application/json"
    )

    private fun bridgeHeaders(token: String): Map<String, String> {
        val map = mutableMapOf(
            "Content-Type" to "application/json; charset=utf-8",
            "Accept" to "application/json"
        )
        if (token.isNotBlank()) map["X-Bridge-Token"] = token
        return map
    }

    private data class HttpRes(val code: Int, val body: String)

    private fun httpRequest(
        method: String,
        urlStr: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int
    ): HttpRes {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            useCaches = false
            doInput = true
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
            }
        }
        try {
            if (body != null) {
                val bytes = body.toByteArray(StandardCharsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            return HttpRes(code, text)
        } finally {
            conn.disconnect()
        }
    }

    private fun JsonObject.strOrEmpty(key: String): String {
        val el = get(key) ?: return ""
        return if (el.isJsonNull) "" else el.asString
    }

    private fun JsonObject.longOrZero(key: String): Long {
        val el = get(key) ?: return 0L
        return if (el.isJsonNull) 0L else runCatching { el.asLong }.getOrDefault(0L)
    }
}
