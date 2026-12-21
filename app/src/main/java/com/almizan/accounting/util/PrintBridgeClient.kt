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
    val jobCount: Int
)

/**
 * LAN client communicating with Al-Mizan Windows 7 32-bit Print Bridge (HTTP :9191 + UDP :9192).
 * Renders A4 PDFs into high-resolution 200-DPI PNG pages via Android's native PdfRenderer
 * so Windows 7 prints Arabic RTL documents silently with zero external PDF readers!
 */
object PrintBridgeClient {

    private val gson = Gson()
    private const val UDP_DISCOVERY_PORT = 9192
    private const val DISCOVERY_MAGIC = "ALMIZAN_BRIDGE_DISCOVER"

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
                    // Retry broadcast once mid-window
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

    suspend fun fetchStatus(host: String, port: Int, token: String): Result<BridgeStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHost = normalizeHost(host)
            require(cleanHost.isNotBlank()) { "يرجى إدخال عنوان IP لجسر الطباعة في الإعدادات أولاً" }
            val (code, body) = httpRequest("GET", "http://$cleanHost:$port/api/status", token, null, 5000)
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
                jobCount = obj.get("jobCount")?.asInt ?: 0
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
            val (code, body) = httpRequest("POST", "http://$cleanHost:$port/api/config", token, gson.toJson(payload), 6000)
            val obj = gson.fromJson(body, JsonObject::class.java)
            if (code !in 200..299 || obj?.get("ok")?.asBoolean != true) {
                error(obj?.get("message")?.asString ?: "تعذر حفظ إعدادات الجسر")
            }
            obj.get("message")?.asString ?: "تم حفظ الطابعات على جسر ويندوز 7"
        }
    }

    /**
     * Renders every page of a High-Res A4 PDF at the configured DPI (200 / 300 / 600 DPI;
     * 600 DPI = 4960x7016 px native laser sharpness) and optionally includes the raw High-Res PDF
     * file (pdfBase64) for Windows 7 archival/printing, with monochrome B&W laser optimization enabled by default.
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

            val safeDpi = dpi.coerceIn(150, 600)
            val (pagesBase64, effectiveDpi) = renderPdfToBase64PngPages(pdfFile, safeDpi)
            require(pagesBase64.isNotEmpty()) { "تعذر تحويل ملف الفاتورة إلى صفحات A4 للطباعة" }

            val payload = JsonObject().apply {
                addProperty("printer", printerName)
                addProperty("title", documentTitle)
                addProperty("copies", copies.coerceIn(1, 20))
                addProperty("monochrome", if (monochrome) 1 else 0)
                addProperty("dpi", effectiveDpi)
                if (archivePdf && pdfFile.exists()) {
                    addProperty("pdfBase64", Base64.encodeToString(pdfFile.readBytes(), Base64.NO_WRAP))
                }
                val arr = com.google.gson.JsonArray()
                pagesBase64.forEach { arr.add(it) }
                add("pagesBase64", arr)
            }

            val bodyJson = gson.toJson(payload)
            var (code, body) = httpRequest(
                method = "POST",
                urlStr = "http://$cleanHost:$port/api/print/a4-pdf",
                token = token,
                jsonBody = bodyJson,
                timeoutMs = 60000
            )
            if (code == 404) {
                val fallback = httpRequest(
                    method = "POST",
                    urlStr = "http://$cleanHost:$port/api/print/a4-images",
                    token = token,
                    jsonBody = bodyJson,
                    timeoutMs = 60000
                )
                code = fallback.first
                body = fallback.second
            }
            val obj = gson.fromJson(body, JsonObject::class.java)
            if (code !in 200..299 || obj?.get("ok")?.asBoolean != true) {
                error(obj?.get("message")?.asString ?: "فشلت طباعة A4 عبر الجسر (HTTP $code)")
            }
            obj.get("message")?.asString ?: "تمت طباعة A4 بدقة $effectiveDpi DPI بنجاح ✓"
        }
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
                timeoutMs = 15000
            )
            val obj = gson.fromJson(body, JsonObject::class.java)
            if (code !in 200..299 || obj?.get("ok")?.asBoolean != true) {
                error(obj?.get("message")?.asString ?: "فشلت طباعة ملصق TSPL (HTTP $code)")
            }
            obj.get("message")?.asString ?: "تمت طباعة ملصق الباركود بنجاح ✓"
        }
    }

    suspend fun printTestA4(host: String, port: Int, token: String, printerName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHost = normalizeHost(host)
            require(cleanHost.isNotBlank()) { "أدخل عنوان IP للجسر أولاً" }
            val payload = JsonObject().apply { addProperty("printer", printerName) }
            val (code, body) = httpRequest("POST", "http://$cleanHost:$port/api/print/test-a4", token, gson.toJson(payload), 15000)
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
            val (code, body) = httpRequest("POST", "http://$cleanHost:$port/api/print/test-tspl", token, gson.toJson(payload), 15000)
            val obj = gson.fromJson(body, JsonObject::class.java)
            if (code !in 200..299 || obj?.get("ok")?.asBoolean != true) {
                error(obj?.get("message")?.asString ?: "فشل اختبار TSPL (HTTP $code)")
            }
            obj.get("message")?.asString ?: "تم إرسال ملصق الاختبار TSPL ✓"
        }
    }

    private fun renderPdfToBase64PngPages(pdfFile: File, requestedDpi: Int = 600): Pair<List<String>, Int> {
        // Attempt requested DPI (up to 600 DPI = 4960x7016 px); safely fall back only if a low-RAM phone hits OOM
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
                val targetWidth = ((8.27f * dpi.coerceIn(150, 600)).toInt()).coerceIn(1240, 4960)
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
                                    val baos = ByteArrayOutputStream()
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

    private fun normalizeHost(host: String): String {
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
        timeoutMs: Int
    ): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
            if (token.isNotBlank()) {
                setRequestProperty("X-Bridge-Token", token)
            }
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (jsonBody != null) {
                conn.outputStream.use { os ->
                    os.write(jsonBody.toByteArray(Charsets.UTF_8))
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return code to body
        } finally {
            conn.disconnect()
        }
    }
}
