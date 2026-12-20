package com.almizan.accounting.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.io.ByteArrayOutputStream

data class TsplLabelSpec(
    val widthMm: Int = 50,
    val heightMm: Int = 30,
    val gapMm: Int = 2,
    val density: Int = 10,
    val copies: Int = 1,
    val showCompanyName: Boolean = true,
    val showPrice: Boolean = true
) {
    val dotsPerMm: Int get() = 8 // Standard 203 DPI thermal barcode printers (Xprinter, TSC, Gprinter, Rongta)
    val widthDots: Int get() = widthMm * dotsPerMm
    val heightDots: Int get() = heightMm * dotsPerMm
}

/**
 * Pure Kotlin TSPL2 protocol builder (zero Android dependencies for full JUnit testability).
 * Supports 1-bit monochrome BITMAP encoding (TSPL2 convention: 0 = black dot, 1 = white)
 * combined with native TSPL BARCODE 128 for laser-sharp scanning + flawless Arabic rendering.
 */
object TsplCommandBuilder {

    fun sanitizeCode128(rawSku: String, fallbackId: Long): String {
        val cleaned = rawSku.trim().filter { it.code in 32..126 && it != '"' && it != '\\' }
        return if (cleaned.isNotEmpty()) cleaned.take(24)
        else "PRD-${fallbackId.toString().padStart(5, '0')}"
    }

    /**
     * Converts a 2D boolean black-pixel matrix (true = print black dot) into TSPL2 BITMAP bytes.
     * TSPL2 standard: 1 bit per pixel, MSB first, 0 = black dot, 1 = white background.
     */
    fun packMonochromeTsplBits(width: Int, height: Int, isBlack: (x: Int, y: Int) -> Boolean): ByteArray {
        val widthBytes = (width + 7) / 8
        val out = ByteArray(widthBytes * height) { 0xFF.toByte() }
        for (y in 0 until height) {
            val rowOffset = y * widthBytes
            for (x in 0 until width) {
                if (isBlack(x, y)) {
                    val byteIndex = rowOffset + (x / 8)
                    val bitMask = (1 shl (7 - (x % 8))).inv()
                    out[byteIndex] = (out[byteIndex].toInt() and bitMask).toByte()
                }
            }
        }
        return out
    }

    fun buildBitmapChunkCommand(
        x: Int,
        y: Int,
        widthDots: Int,
        heightDots: Int,
        packedBits: ByteArray
    ): ByteArray {
        val widthBytes = (widthDots + 7) / 8
        val header = "BITMAP $x,$y,$widthBytes,$heightDots,0,".toByteArray(Charsets.US_ASCII)
        val out = ByteArrayOutputStream(header.size + packedBits.size + 2)
        out.write(header)
        out.write(packedBits)
        out.write("\r\n".toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    /**
     * Builds a complete TSPL2 hybrid packet:
     * - Top Arabic BITMAP strip (Company Name + Product Name)
     * - Center native TSPL BARCODE 128 (guaranteed scanner accuracy)
     * - Bottom Arabic BITMAP strip (Formatted Price in IQD / USD)
     */
    fun buildHybridLabelPacket(
        spec: TsplLabelSpec,
        barcodeValue: String,
        topBitmapWidth: Int,
        topBitmapHeight: Int,
        topPackedBits: ByteArray,
        bottomBitmapY: Int,
        bottomBitmapWidth: Int,
        bottomBitmapHeight: Int,
        bottomPackedBits: ByteArray?,
        barcodeY: Int,
        barcodeHeight: Int
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val safeCopies = spec.copies.coerceIn(1, 200)
        val safeDensity = spec.density.coerceIn(1, 15)
        val header = buildString {
            append("SIZE ${spec.widthMm} mm,${spec.heightMm} mm\r\n")
            append("GAP ${spec.gapMm} mm,0 mm\r\n")
            append("DIRECTION 1\r\n")
            append("DENSITY $safeDensity\r\n")
            append("REFERENCE 0,0\r\n")
            append("CLS\r\n")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))

        // Top Arabic header + product name bitmap
        if (topBitmapHeight > 0 && topPackedBits.isNotEmpty()) {
            out.write(buildBitmapChunkCommand(0, 6, topBitmapWidth, topBitmapHeight, topPackedBits))
        }

        // Native Code 128 Barcode (centered horizontally based on code length)
        val narrow = if (spec.widthMm >= 58 && barcodeValue.length <= 14) 2 else if (barcodeValue.length > 16) 1 else 2
        val estimatedBarWidth = ((barcodeValue.length * 11) + 35) * narrow
        val barcodeX = ((spec.widthDots - estimatedBarWidth) / 2).coerceAtLeast(14)
        val barcodeCmd = "BARCODE $barcodeX,$barcodeY,\"128\",$barcodeHeight,1,0,$narrow,$narrow,\"$barcodeValue\"\r\n"
        out.write(barcodeCmd.toByteArray(Charsets.US_ASCII))

        // Bottom Arabic Price bitmap
        if (bottomPackedBits != null && bottomBitmapHeight > 0) {
            out.write(buildBitmapChunkCommand(0, bottomBitmapY, bottomBitmapWidth, bottomBitmapHeight, bottomPackedBits))
        }

        out.write("PRINT $safeCopies,1\r\n".toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }
}

/**
 * Android Canvas-based Arabic RTL renderer for TSPL2 barcode labels + visual UI preview.
 */
object TsplLabelRenderer {

    val presetSizes = listOf(
        50 to 30,
        40 to 30,
        50 to 25,
        58 to 40,
        60 to 40,
        80 to 50
    )

    private fun renderTextStripBitmap(
        widthDots: Int,
        heightDots: Int,
        lines: List<Pair<String, Float>>,
        boldFlags: List<Boolean>
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthDots, heightDots.coerceAtLeast(8), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
        }

        val step = heightDots.toFloat() / lines.size.coerceAtLeast(1)
        lines.forEachIndexed { idx, (text, sizePx) ->
            paint.textSize = sizePx
            paint.typeface = Typeface.create(Typeface.DEFAULT, if (boldFlags.getOrElse(idx) { false }) Typeface.BOLD else Typeface.NORMAL)
            // Shrink font if wider than label width
            var s = sizePx
            while (paint.measureText(text) > widthDots - 16 && s > 13f) {
                s -= 1.5f
                paint.textSize = s
            }
            val fm = paint.fontMetrics
            val centerY = step * idx + step / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(text, widthDots / 2f, centerY, paint)
        }
        return bmp
    }

    private fun bitmapToTsplBits(bmp: Bitmap): ByteArray {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        return TsplCommandBuilder.packMonochromeTsplBits(w, h) { x, y ->
            val px = pixels[y * w + x]
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            val lum = (0.299 * r + 0.587 * g + 0.114 * b)
            lum < 165.0
        }
    }

    data class RenderedTsplLabel(
        val tsplBytes: ByteArray,
        val barcodeCode: String,
        val previewBitmap: Bitmap
    )

    fun renderProductLabel(
        companyName: String,
        productName: String,
        rawSku: String,
        productId: Long,
        priceFormatted: String,
        spec: TsplLabelSpec
    ): RenderedTsplLabel {
        val w = spec.widthDots
        val h = spec.heightDots
        val barcodeCode = TsplCommandBuilder.sanitizeCode128(rawSku, productId)

        // Vertical layout proportions (203 DPI dots)
        val topH = (h * (if (spec.showCompanyName) 0.34f else 0.22f)).toInt().coerceAtLeast(36)
        val bottomH = if (spec.showPrice) (h * 0.22f).toInt().coerceAtLeast(32) else 0
        val barcodeY = topH + 10
        val barcodeHeight = (h - topH - bottomH - 42).coerceAtLeast(44)
        val bottomY = (h - bottomH - 4).coerceAtLeast(barcodeY + barcodeHeight + 22)

        val topLines = mutableListOf<Pair<String, Float>>()
        val topBold = mutableListOf<Boolean>()
        if (spec.showCompanyName && companyName.isNotBlank()) {
            topLines.add(companyName to (w * 0.052f).coerceIn(16f, 26f))
            topBold.add(false)
        }
        topLines.add(productName to (w * 0.062f).coerceIn(18f, 30f))
        topBold.add(true)

        val topBmp = renderTextStripBitmap(w, topH, topLines, topBold)
        val topBits = bitmapToTsplBits(topBmp)

        var bottomBmp: Bitmap? = null
        var bottomBits: ByteArray? = null
        if (spec.showPrice && priceFormatted.isNotBlank()) {
            bottomBmp = renderTextStripBitmap(
                w,
                bottomH,
                listOf(priceFormatted to (w * 0.072f).coerceIn(20f, 34f)),
                listOf(true)
            )
            bottomBits = bitmapToTsplBits(bottomBmp)
        }

        val tsplBytes = TsplCommandBuilder.buildHybridLabelPacket(
            spec = spec,
            barcodeValue = barcodeCode,
            topBitmapWidth = w,
            topBitmapHeight = topH,
            topPackedBits = topBits,
            bottomBitmapY = bottomY,
            bottomBitmapWidth = w,
            bottomBitmapHeight = bottomH,
            bottomPackedBits = bottomBits,
            barcodeY = barcodeY,
            barcodeHeight = barcodeHeight
        )

        // Compose visual preview bitmap for Android UI
        val preview = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(preview)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(topBmp, 0f, 6f, null)

        // Draw crisp visual barcode representation in preview
        val barPaint = Paint().apply { color = Color.BLACK }
        val leftMargin = (w * 0.12f).toInt()
        val usableW = w - leftMargin * 2
        val barsCount = (barcodeCode.length * 6 + 18).coerceAtLeast(36)
        val barStep = usableW.toFloat() / barsCount
        for (i in 0 until barsCount) {
            val ch = barcodeCode[i % barcodeCode.length].code
            val drawBar = ((ch + i * 7) % 3 != 0) || i < 3 || i >= barsCount - 3
            if (drawBar) {
                val x0 = leftMargin + i * barStep
                canvas.drawRect(x0, barcodeY.toFloat(), x0 + barStep * 0.72f, (barcodeY + barcodeHeight).toFloat(), barPaint)
            }
        }
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
            textSize = (w * 0.044f).coerceIn(13f, 20f)
            typeface = Typeface.MONOSPACE
        }
        canvas.drawText(barcodeCode, w / 2f, (barcodeY + barcodeHeight + 17).toFloat(), codePaint)

        if (bottomBmp != null) {
            canvas.drawBitmap(bottomBmp, 0f, bottomY.toFloat(), null)
        }

        // Subtle preview border
        val borderPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRect(1f, 1f, w - 1f, h - 1f, borderPaint)

        topBmp.recycle()
        bottomBmp?.recycle()

        return RenderedTsplLabel(
            tsplBytes = tsplBytes,
            barcodeCode = barcodeCode,
            previewBitmap = preview
        )
    }
}
