package com.almizan.accounting.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

data class DiscoveredBridge(
    val ip: String,
    val port: Int,
    val hostName: String,
    val defaultA4Printer: String,
    val defaultTsplPrinter: String
)

data class BridgeStatus(
    val ok: Boolean,
    val ip: String,
    val port: Int,
    val computerName: String,
    val defaultA4Printer: String,
    val defaultTsplPrinter: String,
    val printers: List<String>,
    val jobCount: Int,
    val version: String = ""
)

/**
 * LAN client communicating with Al-Mizan Windows 7 32-bit Print Bridge (HTTP :9191 + UDP :9192).
 * Renders A4 PDFs into crisp monochrome/color PNG pages via Android's native PdfRenderer,
 * verifies physical Windows 7 A4 printer selection, streams fixed-length HTTP payloads with
 * zero stale connection reuse, and provides automatic driver-compatibility retry.
 */
object PrintBridgeClient {

    private val gson = Gson()
    private const val UDP_DISCOVERY_PORT = 9192
    private const val DISCOVERY_MAGIC = "ALMIZAN_BRIDGE_DISCOVER"

    fun isVirtualA4Sink(printerName: String): Boolean {
        val low = printerName.trim().lowercase()
        if (low.isEmpty()) return false
        return low == "fax" ||
            low.contains("xps document writer") ||
            low.contains("onenote") ||
            low.contains("microsoft shared fax")
    }

    fun isThermalLabelPrinter(printerName: String): Boolean {
        val low = printerName.trim().lowercase()
        if (low.isEmpty()) return false
        return low.contains("xprinter") ||
            low.contains("tsc") ||
            low.contains("barcode") ||
            low.contains("label") ||
            low.contains("gp-") ||
            low.contains("xp-") ||
            low.contains("rongta") ||
            low.contains("zjiang") ||
            low.contains("pos-58") ||
            low.contains("pos-80") ||
            low.contains("pos58") ||
            low.contains("pos80")
    }

    private fun stripCopySuffix(lowName: String): String {
        val paren = lowName.lastIndexOf('(')
        if (paren > 2) {
            val tail = lowName.substring(paren)
            if (tail.contains("copy") || tail.contains("نسخ")) {
                return lowName.substring(0, paren).trim()
            }
        }
        return lowName
    }

    private fun matchInstalledPrinter(candidate: String, installed: List<String>): String {
        val cleanCand = candidate.trim()
        if (cleanCand.isEmpty()) return ""
        val lowCand = cleanCand.lowercase()

        // 1. Exact match
        installed.firstOrNull { it == cleanCand }?.let { return it }
        // 2. Case-insensitive match
        installed.firstOrNull { it.trim().lowercase() == lowCand }?.let { return it }
        // 3. Match ignoring Windows USB "(Copy 1)" / "(نسخة 1)" suffix
        val baseCand = stripCopySuffix(lowCand)
        if (baseCand.isNotEmpty()) {
            installed.firstOrNull { stripCopySuffix(it.trim().lowercase()) == baseCand }?.let { return it }
        }
        // 4. Substring match for abbreviated/extended driver names
        if (baseCand.length >= 5) {
            installed.firstOrNull {
                val lowInst = it.trim().lowercase()
                lowInst.contains(baseCand) || baseCand.contains(lowInst)
            }?.let { return it }
        }
        return ""
    }

    /**
     * Resolves the best real physical A4 printer from Windows 7's installed printers list,
     * automatically avoiding virtual sinks ("Fax", "Microsoft XPS Document Writer") and
     * thermal label printers ("Xprinter", "TSC") whenever a physical A4 printer is present.
     */
    fun selectBestA4Printer(
        requested: String,
        bridgeDefault: String,
        installedPrinters: List<String>
    ): String {
        if (installedPrinters.isEmpty()) {
            return requested.trim().ifBlank { bridgeDefault.trim() }
        }
        val firstPhysicalA4 = installedPrinters.firstOrNull {
            !isVirtualA4Sink(it) && !isThermalLabelPrinter(it)
        }.orEmpty()

        val matchedReq = matchInstalledPrinter(requested, installedPrinters)
        if (matchedReq.isNotEmpty()) {
            if (firstPhysicalA4.isNotEmpty() && (isVirtualA4Sink(matchedReq) || isThermalLabelPrinter(matchedReq))) {
                return firstPhysicalA4
            }
            return matchedReq
        }

        val matchedBridge = matchInstalledPrinter(bridgeDefault, installedPrinters)
        if (matchedBridge.isNotEmpty()) {
            if (firstPhysicalA4.isNotEmpty() && (isVirtualA4Sink(matchedBridge) || isThermalLabelPrinter(matchedBridge))) {
                return firstPhysicalA4
            }
            return matchedBridge
        }

        if (firstPhysicalA4.isNotEmpty()) return firstPhysicalA4
        return installedPrinters.firstOrNull { !isVirtualA4Sink(it) } ?: installedPrinters.first()
    }

    fun selectBestTsplPrinter(
        requested: String,
        bridgeDefault: String,
        installedPrinters: List<String>
    ): String {
        if (installedPrinters.isEmpty()) {
            return requested.trim().ifBlank { bridgeDefault.trim() }
        }
        val matchedReq = matchInstalledPrinter(requested, installedPrinters)
        if (matchedReq.isNotEmpty() && !isVirtualA4Sink(matchedReq)) return matchedReq

        val matchedBridge = matchInstalledPrinter(bridgeDefault, installedPrinters)
        if (matchedBridge.isNotEmpty() && !isVirtualA4Sink(matchedBridge)) return matchedBridge

        return installedPrinters.firstOrNull { isThermalLabelPrinter(it) }.orEmpty()
    }

    suspend fun discoverOnLan(timeoutMs: Int = 2200): List<DiscoveredBridge> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, DiscoveredBridge>()
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 600
            }
            val payload = DISCOVERY_MAGIC.toByteArray(Charsets.UTF_8)
            val targets = listOf("255.255.255.255")
            for (target in targets) {
                runCatching {
                    val pkt = DatagramPacket(payload, payload.size, InetAddress.getByName(target), UDP_DISCOVERY_PORT)
                    socket.send(pkt)
                }
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val recvBuf = ByteArray(2048)
            while (System.currentTimeMillis() < deadline) {
                try {
                    val respPkt = DatagramPacket(recvBuf, recvBuf.size)
                    socket.receive(respPkt)
                    val text = String(respPkt.data, 0, respPkt.length, Charsets.UTF_8)
                    val obj = gson.fromJson(text, JsonObject::class.java)
                    if (obj != null && obj.get("app")?.asString == "AlMizanPrintBridge") {
                        val ip = obj.get("ip")?.asString?.takeIf { it.isNotBlank() }
                            ?: respPkt.address.hostAddress.orEmpty()
                        val port = obj.get("port")?.asInt ?: 9191
                        val host = obj.get("host")?.asString ?: "Windows-7-PC"
                        val a4 = obj.get("defaultA4")?.asString ?: ""
                        val tspl = obj.get("defaultTspl")?.asString ?: ""
                        found["$ip:$port"] = DiscoveredBridge(ip, port, host, a4, tspl)
                    }
                } catch (_: SocketTimeoutException) {
                    if (found.isEmpty()) {
                        runCatching {
                            val pkt = DatagramPacket(payload, payload.size, InetAddress.getByName("255.255.255.255"), UDP_DISCOVERY_PORT)
                            socket.send(pkt)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Ignored; caller handles empty result gracefully
        } finally {
            socket?.close()
        }
        found.values.toList()
    }

    suspend fun fetchStatus(host: String, port: Int, token: String, timeoutMs: Int = 5000): Result<BridgeStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHost = normalizeHost(host)
            require(cleanHost.isNotBlank()) { "يرجى إدخال عنوان IP لجسر الطباعة في الإعدادات أولاً" }
            val (code, body) = httpRequest("GET", "http://$cleanHost:$port/api/status", token, null, timeoutMs, timeoutMs)
            val obj = gson.fromJson(body, JsonObject::class.java) ?: error("استجابة غير صالحة من الجسر")
            if (code !in 200..299 || obj.get("ok")?.asBoolean != true) {
                error(obj.get("message")?.asString ?: "فشل الاتصال بالجسر (HTTP $code)")
            }
            val printers = obj.getAsJsonArray("printers")?.mapNotNull { it.asString } ?: emptyList()
            BridgeStatus(
                ok = true,
                ip = obj.get("ip")?.asString ?: cleanHost,
                port = obj.get("port")?.asInt ?: port,
                computerName = obj.get("computerName")?.asString ?: "Windows-PC",
                defaultA4Printer = obj.get("defaultA4Printer")?.asString ?: "",
                defaultTsplPrinter = obj.get("defaultTsplPrinter")?.asString ?: "",
                printers = printers,
                jobCount = obj.get("jobCount")?.asInt ?: 0,
                version = obj.get("version")?.asString ?: ""
            )
        }
    }

    suspend fun saveRemotePrinters(
        host: String,
        port: Int,
        token: String,
        a4Printer: String,
        tsplPrinter: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHost = normalizeHost(host)
            val payload = JsonObject().apply {
                addProperty("defaultA4Printer", a4Printer)
                addProperty("defaultTsplPrinter", tsplPrinter)
                addProperty("authToken", token)
            }
            val (code, body) = httpRequest("POST", "http://$cleanHost:$port/api/config", token, gson.toJson(payload), 5000, 6000)
            val obj = gson.fromJson(body, JsonObject::class.java)
            if (code !in 200..299 || obj?.get("ok")?.asBoolean != true) {
                error(obj?.get("message")?.asString ?: "تعذر حفظ إعدادات الجسر")
            }
            obj.get("message")?.asString ?: "تم حفظ الطابعات على جسر ويندوز 7"
        }
    }

    suspend fun resetRemotePrintQueue(
        host: String,
        port: Int,
        token: String,
        printerName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHost = normalizeHost(host)
            require(cleanHost.isNotBlank()) { "أدخل عنوان IP للجسر أولاً" }
            val payload = JsonObject().apply { addProperty("printer", printerName) }
            val (code, body) = httpRequest("POST", "http://$cleanHost:$port/api/print/reset-queue", token, gson.toJson(payload), 5000, 12000)
            if (code == 404) {
                error("يرجى تحديث ملف الجسر AlMizan-PrintBridge-Win7-x86.exe على حاسوب ويندوز 7 إلى الإصدار v1.5.2 لتفعيل الإصلاح التلقائي للطابور")
            }
            val obj = gson.fromJson(body, JsonObject::class.java)
            if (code !in 200..299 || obj?.get("ok")?.asBoolean != true) {
                error(obj?.get("message")?.asString ?: "تعذر تنظيف طابور الطباعة (HTTP $code)")
            }
            obj.get("message")?.asString ?: "تم تنظيف وتنشيط طابور الطباعة بنجاح ✓"
        }
    }

    /**
     * Sends an A4 PDF invoice/report to the Windows 7 Print Bridge with:
     * 1. Automatic verification of the physical Windows 7 A4 printer name (avoiding Fax/XPS/Thermal sinks).
     * 2. Fast B&W paper-white pixel optimization (~8x smaller PNG payload over Wi-Fi) + fixed-length streaming.
     * 3. Automatic 2nd-attempt Universal Driver Compatibility Retry (300 DPI + native driver DEVMODE defaults)
     *    so printing succeeds even on legacy host-based Windows 7 USB drivers or older bridge binaries!
     */
    suspend fun printA4PdfViaBridge(
        host: String,
        port: Int,
        token: String,
        printerName: String,
        documentTitle: String,
        pdfFile: File,
        copies: Int = 1,
        dpi: Int = 600,
        monochrome: Boolean = true,
        archivePdf: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHost = normalizeHost(host)
            require(cleanHost.isNotBlank()) { "لم يتم ضبط عنوان جسر الطباعة (ويندوز 7) في الإعدادات" }
            require(pdfFile.exists() && pdfFile.length() > 0L) { "ملف الفاتورة PDF غير موجود أو فارغ" }

            // Pre-verify live bridge connection & resolve best physical A4 printer name
            val liveStatus = fetchStatus(cleanHost, port, token, timeoutMs = 2800).getOrNull()
            val resolvedPrinter = if (liveStatus != null && liveStatus.printers.isNotEmpty()) {
                selectBestA4Printer(printerName, liveStatus.defaultA4Printer, liveStatus.printers)
            } else {
                printerName.trim()
            }

            val safeCopies = copies.coerceIn(1, 20)
            val safeDpi = dpi.coerceIn(150, 600)
            val (pagesBase64, effectiveDpi) = renderPdfToBase64PngPages(pdfFile, safeDpi, monochrome)
            require(pagesBase64.isNotEmpty()) { "تعذر تحويل ملف الفاتورة إلى صفحات A4 للطباعة" }

            val pdfB64 = if (archivePdf) {
                Base64.encodeToString(pdfFile.readBytes(), Base64.NO_WRAP)
            } else {
                null
            }

            val primaryJson = buildA4PrintJson(
                printer = resolvedPrinter,
                title = documentTitle,
                copies = safeCopies,
                monochromeFlag = if (monochrome) 1 else 0,
                dpiField = effectiveDpi,
                pagesBase64 = pagesBase64,
                pdfBase64 = pdfB64
            )

            val firstAttempt = runCatching {
                sendA4PrintPayload(cleanHost, port, token, primaryJson, timeoutMs = 75000)
            }

            val firstResp = firstAttempt.getOrNull()
            if (firstResp != null) {
                val (code, body) = firstResp
                if (code == 401) {
                    val obj = runCatching { gson.fromJson(body, JsonObject::class.java) }.getOrNull()
                    error(obj?.get("message")?.asString ?: "رمز الحماية (Token) لجسر الطباعة غير متطابق")
                }
                val obj = runCatching { gson.fromJson(body, JsonObject::class.java) }.getOrNull()
                if (code in 200..299 && obj?.get("ok")?.asBoolean == true) {
                    return@runCatching obj.get("message")?.asString
                        ?: "تمت طباعة فاتورة A4 على (${resolvedPrinter.ifBlank { "الطابعة الافتراضية" }}) بنجاح ✓"
                }
            }

            // Attempt 2: Universal Windows 7 Driver Compatibility Fallback
            // Uses 300 DPI pre-monochromed pages with dpi=0 & monochrome=0 (untouched native Windows driver DEVMODE)
            // and omits duplicate raw PDF bytes for ultra-lightweight Wi-Fi & spooler transfer.
            runCatching {
                httpRequest(
                    "POST",
                    "http://$cleanHost:$port/api/print/reset-queue",
                    token,
                    gson.toJson(JsonObject().apply { addProperty("printer", resolvedPrinter) }),
                    3000,
                    5000
                )
            }

            val fallbackDpi = if (effectiveDpi > 300) 300 else 200
            val (compatPages, actualCompatDpi) = renderPdfToBase64PngPages(pdfFile, fallbackDpi, monochrome)
            val compatJson = buildA4PrintJson(
                printer = resolvedPrinter,
                title = documentTitle,
                copies = safeCopies,
                monochromeFlag = 0,
                dpiField = 0,
                pagesBase64 = compatPages,
                pdfBase64 = null
            )

            val (code2, body2) = sendA4PrintPayload(cleanHost, port, token, compatJson, timeoutMs = 60000)
            val obj2 = runCatching { gson.fromJson(body2, JsonObject::class.java) }.getOrNull()
            if (code2 !in 200..299 || obj2?.get("ok")?.asBoolean != true) {
                val primaryErr = firstResp?.second?.let {
                    runCatching { gson.fromJson(it, JsonObject::class.java)?.get("message")?.asString }.getOrNull()
                } ?: firstAttempt.exceptionOrNull()?.message
                val secondErr = obj2?.get("message")?.asString ?: primaryErr ?: "فشلت مهمة الطباعة على ويندوز 7 (HTTP $code2)"
                error(secondErr)
            }
            obj2.get("message")?.asString
                ?: "تمت طباعة فاتورة A4 بنجاح (${actualCompatDpi} DPI متوافق) ✓"
        }
    }

    private fun sendA4PrintPayload(
        cleanHost: String,
        port: Int,
        token: String,
        bodyJson: String,
        timeoutMs: Int
    ): Pair<Int, String> {
        var (code, body) = httpRequest(
            method = "POST",
            urlStr = "http://$cleanHost:$port/api/print/a4-pdf",
            token = token,
            jsonBody = bodyJson,
            connectTimeoutMs = 8000,
            readTimeoutMs = timeoutMs
        )
        if (code == 404) {
            val fallback = httpRequest(
                method = "POST",
                urlStr = "http://$cleanHost:$port/api/print/a4-images",
                token = token,
                jsonBody = bodyJson,
                connectTimeoutMs = 8000,
                readTimeoutMs = timeoutMs
            )
            code = fallback.first
            body = fallback.second
        }
        return code to body
    }

    private fun buildA4PrintJson(
        printer: String,
        title: String,
        copies: Int,
        monochromeFlag: Int,
        dpiField: Int,
        pagesBase64: List<String>,
        pdfBase64: String?
    ): String {
        val estimatedSize = pagesBase64.sumOf { it.length + 4 } + (pdfBase64?.length ?: 0) + 256
        val sb = StringBuilder(estimatedSize)
        sb.append('{')
        sb.append("\"printer\":").append(gson.toJson(printer)).append(',')
        sb.append("\"title\":").append(gson.toJson(title)).append(',')
        sb.append("\"copies\":").append(copies).append(',')
        sb.append("\"monochrome\":").append(monochromeFlag).append(',')
        sb.append("\"dpi\":").append(dpiField).append(',')
        sb.append("\"pagesBase64\":[")
        pagesBase64.forEachIndexed { index, b64 ->
            if (index > 0) sb.append(',')
            sb.append('"').append(b64).append('"')
        }
        sb.append(']')
        if (!pdfBase64.isNullOrEmpty()) {
            sb.append(",\"pdfBase64\":\"").append(pdfBase64).append('"')
        }
        sb.append('}')
        return sb.toString()
    }

    suspend fun printTsplRawViaBridge(
        host: String,
        port: Int,
        token: String,
        printerName: String,
        title: String,
        tsplBytes: ByteArray
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHost = normalizeHost(host)
            require(cleanHost.isNotBlank()) { "لم يتم ضبط عنوان جسر الطباعة (ويندوز 7) في الإعدادات" }
            val b64 = Base64.encodeToString(tsplBytes, Base64.NO_WRAP)
            val payload = JsonObject().apply {
                addProperty("printer", printerName)
                addProperty("title", title)
                addProperty("rawBase64", b64)
            }
            val (code, body) = httpRequest(
                method = "POST",
                urlStr = "http://$cleanHost:$port/api/print/tspl-raw",
                token = token,
                jsonBody = gson.toJson(payload),
                connectTimeoutMs = 6000,
                readTimeoutMs = 18000
            )
            val obj = gson.fromJson(body, JsonObject::class.java)
            if (code !in 200..299 || obj?.get("ok")?.asBoolean != true) {
                error(obj?.get("message")?.asString ?: "فشلت طباعة ملصق TSPL (HTTP $code)")
            }
            obj.get("message")?.asString ?: "تمت طباعة ملصق الباركود (TSPL) بنجاح ✓"
        }
    }

    /**
     * Prints a Vector PDF thermal barcode label (`PDF متجهي`) via the Windows 7 Bridge using GDI
     * at exact physical millimeter dimensions (`widthMm × heightMm`) and crisp 600-DPI vector rasterization,
     * plus optional raw Vector PDF archival (`pdfBase64`) and backwards-compatible fallback.
     */
    suspend fun printVectorLabelPdfViaBridge(
        host: String,
        port: Int,
        token: String,
        printerName: String,
        title: String,
        vectorPdfFile: File,
        widthMm: Int,
        heightMm: Int,
        copies: Int = 1,
        archivePdf: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHost = normalizeHost(host)
            require(cleanHost.isNotBlank()) { "لم يتم ضبط عنوان جسر الطباعة (ويندوز 7) في الإعدادات" }
            require(vectorPdfFile.exists() && vectorPdfFile.length() > 0L) { "ملف الملصق المتجهي PDF غير موجود" }

            val liveStatus = fetchStatus(cleanHost, port, token, timeoutMs = 2500).getOrNull()
            val resolvedPrinter = if (liveStatus != null && liveStatus.printers.isNotEmpty()) {
                selectBestTsplPrinter(printerName, liveStatus.defaultTsplPrinter, liveStatus.printers)
                    .ifBlank { printerName.trim().ifBlank { liveStatus.defaultTsplPrinter } }
            } else {
                printerName.trim()
            }

            val safeW = widthMm.coerceIn(20, 110)
            val safeH = heightMm.coerceIn(15, 100)
            val safeCopies = copies.coerceIn(1, 200)
            val pagesB64 = renderLabelPdfToBase64PngPages(vectorPdfFile, safeW, safeH, dpi = 600)
            require(pagesB64.isNotEmpty()) { "تعذر تجهيز صفحة الملصق المتجهي للطباعة" }

            val pdfB64 = if (archivePdf) Base64.encodeToString(vectorPdfFile.readBytes(), Base64.NO_WRAP) else null
            val sb = StringBuilder(pagesB64.sumOf { it.length + 4 } + (pdfB64?.length ?: 0) + 256)
            sb.append('{')
            sb.append("\"printer\":").append(gson.toJson(resolvedPrinter)).append(',')
            sb.append("\"title\":").append(gson.toJson(title)).append(',')
            sb.append("\"copies\":").append(safeCopies).append(',')
            sb.append("\"widthMm\":").append(safeW).append(',')
            sb.append("\"heightMm\":").append(safeH).append(',')
            sb.append("\"monochrome\":1,")
            sb.append("\"dpi\":600,")
            sb.append("\"pagesBase64\":[")
            pagesB64.forEachIndexed { idx, p ->
                if (idx > 0) sb.append(',')
                sb.append('"').append(p).append('"')
            }
            sb.append(']')
            if (!pdfB64.isNullOrEmpty()) {
                sb.append(",\"pdfBase64\":\"").append(pdfB64).append('"')
            }
            sb.append('}')
            val jsonPayload = sb.toString()

            var (code, body) = httpRequest(
                method = "POST",
                urlStr = "http://$cleanHost:$port/api/print/label-pdf",
                token = token,
                jsonBody = jsonPayload,
                connectTimeoutMs = 6000,
                readTimeoutMs = 30000
            )
            if (code == 404) {
                // Backwards compatibility if Windows 7 PC is still running pre-v1.6.0 bridge binary
                val compatJson = buildA4PrintJson(
                    printer = resolvedPrinter,
                    title = title,
                    copies = safeCopies,
                    monochromeFlag = 0,
                    dpiField = 0,
                    pagesBase64 = pagesB64,
                    pdfBase64 = null
                )
                val fallback = sendA4PrintPayload(cleanHost, port, token, compatJson, timeoutMs = 30000)
                code = fallback.first
                body = fallback.second
            }
            val obj = runCatching { gson.fromJson(body, JsonObject::class.java) }.getOrNull()
            if (code !in 200..299 || obj?.get("ok")?.asBoolean != true) {
                error(obj?.get("message")?.asString ?: "فشلت طباعة الملصق المتجهي PDF عبر الجسر (HTTP $code)")
            }
            obj.get("message")?.asString ?: "تمت طباعة ملصق الباركود (PDF متجهي • ${safeW}×${safeH} مم) بنجاح ✓"
        }
    }

    private fun renderLabelPdfToBase64PngPages(
        pdfFile: File,
        widthMm: Int,
        heightMm: Int,
        dpi: Int = 600
    ): List<String> {
        val result = mutableListOf<String>()
        val targetW = ((widthMm / 25.4f) * dpi).toInt().coerceIn(300, 2600)
        val targetH = ((heightMm / 25.4f) * dpi).toInt().coerceIn(200, 2400)
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                for (i in 0 until r.pageCount) {
                    r.openPage(i).use { p ->
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        try {
                            val canvas = Canvas(bmp)
                            canvas.drawColor(Color.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            optimizeBitmapForLaserMonochrome(bmp)
                            val baos = ByteArrayOutputStream(65536)
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
                            result.add(Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP))
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }
        }
        return result
    }

    suspend fun printTestA4(host: String, port: Int, token: String, printerName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHost = normalizeHost(host)
            require(cleanHost.isNotBlank()) { "أدخل عنوان IP للجسر أولاً" }
            val liveStatus = fetchStatus(cleanHost, port, token, timeoutMs = 2500).getOrNull()
            val resolvedPrinter = if (liveStatus != null && liveStatus.printers.isNotEmpty()) {
                selectBestA4Printer(printerName, liveStatus.defaultA4Printer, liveStatus.printers)
            } else {
                printerName.trim()
            }
            val payload = JsonObject().apply { addProperty("printer", resolvedPrinter) }
            val (code, body) = httpRequest("POST", "http://$cleanHost:$port/api/print/test-a4", token, gson.toJson(payload), 6000, 18000)
            val obj = gson.fromJson(body, JsonObject::class.java)
            if (code !in 200..299 || obj?.get("ok")?.asBoolean != true) {
                error(obj?.get("message")?.asString ?: "فشل اختبار A4 (HTTP $code)")
            }
            obj.get("message")?.asString ?: "تم إرسال صفحة الاختبار A4 ✓"
        }
    }

    suspend fun printTestTspl(host: String, port: Int, token: String, printerName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHost = normalizeHost(host)
            require(cleanHost.isNotBlank()) { "أدخل عنوان IP للجسر أولاً" }
            val payload = JsonObject().apply { addProperty("printer", printerName) }
            val (code, body) = httpRequest("POST", "http://$cleanHost:$port/api/print/test-tspl", token, gson.toJson(payload), 6000, 18000)
            val obj = gson.fromJson(body, JsonObject::class.java)
            if (code !in 200..299 || obj?.get("ok")?.asBoolean != true) {
                error(obj?.get("message")?.asString ?: "فشل اختبار TSPL (HTTP $code)")
            }
            obj.get("message")?.asString ?: "تم إرسال ملصق الاختبار TSPL ✓"
        }
    }

    private fun optimizeBitmapForLaserMonochrome(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        val row = IntArray(w)
        for (y in 0 until h) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val px = row[x]
                if (px == -1) continue // Already pure white 0xFFFFFFFF (90%+ of A4 page)
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                var lum = (r * 77 + g * 150 + b * 29) ushr 8
                if (lum >= 246) lum = 255
                else if (lum <= 28) lum = 0
                row[x] = (-0x1000000) or (lum shl 16) or (lum shl 8) or lum
            }
            bmp.setPixels(row, 0, w, 0, y, w, 1)
        }
    }

    private fun renderPdfToBase64PngPages(
        pdfFile: File,
        requestedDpi: Int = 600,
        monochrome: Boolean = true
    ): Pair<List<String>, Int> {
        val dpiCandidates = when {
            requestedDpi >= 600 -> listOf(600, 450, 300)
            requestedDpi >= 300 -> listOf(requestedDpi, 200)
            else -> listOf(requestedDpi.coerceAtLeast(150))
        }
        var lastOom: OutOfMemoryError? = null
        for (dpi in dpiCandidates) {
            try {
                val result = mutableListOf<String>()
                // A4 width = 8.27 inches -> 200 DPI = 1654px, 300 DPI = 2480px, 600 DPI = 4960px
                val targetWidth = (8.27f * dpi.coerceIn(150, 600)).toInt().coerceIn(1240, 4960)
                val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                pfd.use { fd ->
                    val renderer = PdfRenderer(fd)
                    renderer.use { r ->
                        for (i in 0 until r.pageCount) {
                            val page = r.openPage(i)
                            page.use { p ->
                                val scale = targetWidth.toFloat() / p.width.toFloat().coerceAtLeast(1f)
                                val targetHeight = (p.height * scale).toInt().coerceAtLeast(100)
                                val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                                try {
                                    val canvas = Canvas(bmp)
                                    canvas.drawColor(Color.WHITE)
                                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                    if (monochrome) {
                                        optimizeBitmapForLaserMonochrome(bmp)
                                    }
                                    val baos = ByteArrayOutputStream(262144)
                                    bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
                                    result.add(Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP))
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                    }
                }
                return result to dpi
            } catch (oom: OutOfMemoryError) {
                lastOom = oom
                System.gc()
            }
        }
        throw lastOom ?: OutOfMemoryError("تعذر تخصيص الذاكرة لتحضير صفحات الطباعة")
    }

    fun normalizeHost(host: String): String {
        return host.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
            .substringBefore(":")
    }

    private fun httpRequest(
        method: String,
        urlStr: String,
        token: String,
        jsonBody: String?,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): Pair<Int, String> {
        val bodyBytes = jsonBody?.toByteArray(Charsets.UTF_8)
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Connection", "close")
            if (token.isNotBlank()) {
                setRequestProperty("X-Bridge-Token", token)
            }
            if (bodyBytes != null) {
                doOutput = true
                setFixedLengthStreamingMode(bodyBytes.size)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (bodyBytes != null) {
                conn.outputStream.use { os ->
                    os.write(bodyBytes)
                    os.flush()
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) {
                runCatching { conn.inputStream }.getOrNull()
            } else {
                conn.errorStream ?: runCatching { conn.inputStream }.getOrNull()
            }
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return code to body
        } finally {
            conn.disconnect()
        }
    }
}
