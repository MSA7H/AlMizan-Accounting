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
    val safeWidthMm: Int get() = widthMm.coerceIn(20, 110)
    val safeHeightMm: Int get() = heightMm.coerceIn(15, 100)
    val safeGapMm: Int get() = gapMm.coerceIn(1, 10)
    val dotsPerMm: Int get() = 8 // Standard 203 DPI thermal barcode printers (Xprinter, TSC, Gprinter, Rongta)
    val widthDots: Int get() = safeWidthMm * dotsPerMm
    val heightDots: Int get() = safeHeightMm * dotsPerMm
}

data class CenteredBarcodeMetrics(
    val narrowDots: Int,
    val estimatedModules: Int,
    val barWidthDots: Int,
    val barcodeX: Int
)

data class CenteredVerticalLayout(
    val topY: Int,
    val topHeight: Int,
    val barcodeY: Int,
    val barcodeHeight: Int,
    val bottomY: Int,
    val bottomHeight: Int
)

/**
 * Pure Kotlin TSPL2 protocol builder (zero Android dependencies for full JUnit testability).
 * Supports 1-bit monochrome BITMAP encoding (TSPL2 convention: 0 = black dot, 1 = white)
 * combined with native TSPL BARCODE 128 with exact horizontal and vertical center alignment
 * across any manually configured width × height (mm) label size.
 */
object TsplCommandBuilder {

    fun sanitizeCode128(rawSku: String, fallbackId: Long): String {
        val cleaned = rawSku.trim().filter { it.code in 32..126 && it != '"' && it != '\\' }
        return if (cleaned.isNotEmpty()) cleaned.take(24)
        else "PRD-${fallbackId.toString().padStart(5, '0')}"
    }

    /**
     * Accurately estimates Code 128 auto-subset module count (matching TSC/Xprinter TSPL "128"
     * auto-switching between Subset B and Subset C) so horizontal centering is spot-on for both
     * numeric (e.g., 6280001234567) and alphanumeric (e.g., ALM-1001) barcodes.
     */
    fun estimateCode128Modules(barcodeValue: String): Int {
        if (barcodeValue.isEmpty()) return 35
        var symbols = 0
        var inSubsetC = false
        var i = 0
        val n = barcodeValue.length

        fun digitRunFrom(start: Int): Int {
            var k = start
            while (k < n && barcodeValue[k].isDigit()) k++
            return k - start
        }

        // Start code (11 modules)
        val initialDigits = digitRunFrom(0)
        if (initialDigits >= 4 || (initialDigits == n && n >= 2 && n % 2 == 0)) {
            inSubsetC = true
        }
        symbols += 1 // Start symbol

        while (i < n) {
            if (inSubsetC) {
                if (i + 1 < n && barcodeValue[i].isDigit() && barcodeValue[i + 1].isDigit()) {
                    symbols += 1 // Pair of digits in Subset C
                    i += 2
                } else {
                    symbols += 1 // Switch to Subset B
                    inSubsetC = false
                }
            } else {
                val run = digitRunFrom(i)
                val shouldSwitchToC = run >= 6 || (run >= 4 && i + run == n)
                if (shouldSwitchToC) {
                    if (run % 2 == 1) {
                        // Consume 1 digit in B first so remaining run is even
                        symbols += 1
                        i += 1
                    }
                    symbols += 1 // Switch to Subset C
                    inSubsetC = true
                } else {
                    symbols += 1 // Single char in Subset B
                    i += 1
                }
            }
        }

        // Start+data+switches (11 each) + checksum (11) + stop (13)
        return (symbols * 11) + 11 + 13
    }

    /**
     * Picks the crispest narrow bar width (1..3 dots) that fits cleanly within 86% of label width
     * (preserving >=7% quiet zone on both sides) and computes exact horizontal center X in dots.
     */
    fun computeCenteredBarcodeMetrics(widthDots: Int, barcodeValue: String): CenteredBarcodeMetrics {
        val modules = estimateCode128Modules(barcodeValue).coerceAtLeast(35)
        val maxUsableWidth = (widthDots * 0.86).toInt().coerceAtLeast(64)
        var chosenNarrow = 1
        for (candidate in 3 downTo 1) {
            if (modules * candidate <= maxUsableWidth) {
                chosenNarrow = candidate
                break
            }
        }
        val barWidth = modules * chosenNarrow
        val barcodeX = ((widthDots - barWidth) / 2).coerceAtLeast(8)
        return CenteredBarcodeMetrics(
            narrowDots = chosenNarrow,
            estimatedModules = modules,
            barWidthDots = barWidth,
            barcodeX = barcodeX
        )
    }

    /**
     * Vertically centers the entire 3-section label stack (top text, barcode, bottom code/price)
     * inside any custom label height (mm -> dots).
     */
    fun computeCenteredVerticalLayout(
        heightDots: Int,
        hasCompanyLine: Boolean,
        hasPriceLine: Boolean
    ): CenteredVerticalLayout {
        val topGap = (heightDots * 0.025f).toInt().coerceIn(3, 8)
        val bottomGap = (heightDots * 0.02f).toInt().coerceIn(2, 6)

        val topRatio = if (hasCompanyLine) 0.28f else 0.19f
        val bottomRatio = if (hasPriceLine) 0.27f else 0.13f

        val topH = (heightDots * topRatio).toInt().coerceIn(22, (heightDots * 0.34f).toInt().coerceAtLeast(22))
        val bottomH = (heightDots * bottomRatio).toInt().coerceIn(20, (heightDots * 0.34f).toInt().coerceAtLeast(20))
        val availableForBar = (heightDots - topH - bottomH - topGap - bottomGap - 12).coerceAtLeast(28)
        val barcodeH = availableForBar.coerceIn(28, (heightDots * 0.48f).toInt().coerceAtLeast(28))

        val totalBlockH = topH + topGap + barcodeH + bottomGap + bottomH
        val startY = ((heightDots - totalBlockH) / 2).coerceAtLeast(4)
        val barY = startY + topH + topGap
        val bottomY = barY + barcodeH + bottomGap

        return CenteredVerticalLayout(
            topY = startY,
            topHeight = topH,
            barcodeY = barY,
            barcodeHeight = barcodeH,
            bottomY = bottomY,
            bottomHeight = bottomH
        )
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
     * Builds a complete center-aligned TSPL2 hybrid packet:
     * - Top Arabic BITMAP strip (Company Name + Product Name), centered horizontally & vertically
     * - Center native TSPL BARCODE 128 (humanReadable=0 so digits are rendered cleanly & centered in bottom strip)
     * - Bottom Arabic+Monospace BITMAP strip (Centered Code128 digits + Formatted Price)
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
        barcodeHeight: Int,
        topBitmapY: Int = 6,
        humanReadableMode: Int = 0
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val safeCopies = spec.copies.coerceIn(1, 200)
        val safeDensity = spec.density.coerceIn(1, 15)
        val header = buildString {
            append("SIZE ${spec.safeWidthMm} mm,${spec.safeHeightMm} mm\r\n")
            append("GAP ${spec.safeGapMm} mm,0 mm\r\n")
            append("DIRECTION 1\r\n")
            append("DENSITY $safeDensity\r\n")
            append("REFERENCE 0,0\r\n")
            append("CLS\r\n")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))

        // Top Arabic header + product name bitmap (centered inside widthDots)
        if (topBitmapHeight > 0 && topPackedBits.isNotEmpty()) {
            val topX = ((spec.widthDots - topBitmapWidth) / 2).coerceAtLeast(0)
            out.write(buildBitmapChunkCommand(topX, topBitmapY.coerceAtLeast(0), topBitmapWidth, topBitmapHeight, topPackedBits))
        }

        // Native Code 128 Barcode (exact horizontal centering via Code 128 auto-subset module calculation)
        val metrics = computeCenteredBarcodeMetrics(spec.widthDots, barcodeValue)
        val barcodeCmd = "BARCODE ${metrics.barcodeX},$barcodeY,\"128\",$barcodeHeight,$humanReadableMode,0,${metrics.narrowDots},${metrics.narrowDots},\"$barcodeValue\"\r\n"
        out.write(barcodeCmd.toByteArray(Charsets.US_ASCII))

        // Bottom centered Code128 label + Arabic Price bitmap
        if (bottomPackedBits != null && bottomBitmapHeight > 0) {
            val bottomX = ((spec.widthDots - bottomBitmapWidth) / 2).coerceAtLeast(0)
            out.write(buildBitmapChunkCommand(bottomX, bottomBitmapY.coerceAtLeast(0), bottomBitmapWidth, bottomBitmapHeight, bottomPackedBits))
        }

        out.write("PRINT $safeCopies,1\r\n".toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }
}

/**
 * Android Canvas-based Arabic RTL renderer for TSPL2 barcode labels + WYSIWYG center-aligned UI preview.
 */
object TsplLabelRenderer {

    val presetSizes = listOf(
        50 to 30,
        40 to 30,
        40 to 25,
        50 to 25,
        58 to 40,
        60 to 40,
        80 to 50
    )

    private data class StripLine(
        val text: String,
        val sizePx: Float,
        val bold: Boolean,
        val monospace: Boolean = false
    )

    private fun renderTextStripBitmap(
        widthDots: Int,
        heightDots: Int,
        lines: List<StripLine>
    ): Bitmap {
        val safeW = widthDots.coerceAtLeast(16)
        val safeH = heightDots.coerceAtLeast(8)
        val bmp = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
        }

        val step = safeH.toFloat() / lines.size.coerceAtLeast(1)
        lines.forEachIndexed { idx, line ->
            val family = if (line.monospace) Typeface.MONOSPACE else Typeface.DEFAULT
            paint.typeface = Typeface.create(family, if (line.bold) Typeface.BOLD else Typeface.NORMAL)
            var s = line.sizePx.coerceAtMost(step * 0.88f)
            paint.textSize = s
            val maxW = (safeW - 14).coerceAtLeast(40)
            while (paint.measureText(line.text) > maxW && s > 10f) {
                s -= 1f
                paint.textSize = s
            }
            val fm = paint.fontMetrics
            val centerY = step * idx + step / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(line.text, safeW / 2f, centerY, paint)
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
        val previewBitmap: Bitmap,
        val barcodeMetrics: CenteredBarcodeMetrics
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
        val hasCompany = spec.showCompanyName && companyName.isNotBlank()
        val hasPrice = spec.showPrice && priceFormatted.isNotBlank()

        val layout = TsplCommandBuilder.computeCenteredVerticalLayout(
            heightDots = h,
            hasCompanyLine = hasCompany,
            hasPriceLine = hasPrice
        )
        val barMetrics = TsplCommandBuilder.computeCenteredBarcodeMetrics(w, barcodeCode)

        // Top centered lines (Company + Product)
        val topLines = mutableListOf<StripLine>()
        if (hasCompany) {
            topLines.add(StripLine(companyName, (w * 0.048f).coerceIn(13f, 24f), bold = false))
        }
        topLines.add(StripLine(productName, (w * 0.060f).coerceIn(15f, 30f), bold = true))

        val topBmp = renderTextStripBitmap(w, layout.topHeight, topLines)
        val topBits = bitmapToTsplBits(topBmp)

        // Bottom centered lines (Code128 text + optional Price) — guaranteed exact horizontal center on all printers
        val bottomLines = mutableListOf<StripLine>()
        bottomLines.add(StripLine(barcodeCode, (w * 0.044f).coerceIn(12f, 21f), bold = false, monospace = true))
        if (hasPrice) {
            bottomLines.add(StripLine(priceFormatted, (w * 0.068f).coerceIn(16f, 34f), bold = true))
        }
        val bottomBmp = renderTextStripBitmap(w, layout.bottomHeight, bottomLines)
        val bottomBits = bitmapToTsplBits(bottomBmp)

        val tsplBytes = TsplCommandBuilder.buildHybridLabelPacket(
            spec = spec,
            barcodeValue = barcodeCode,
            topBitmapWidth = w,
            topBitmapHeight = layout.topHeight,
            topPackedBits = topBits,
            bottomBitmapY = layout.bottomY,
            bottomBitmapWidth = w,
            bottomBitmapHeight = layout.bottomHeight,
            bottomPackedBits = bottomBits,
            barcodeY = layout.barcodeY,
            barcodeHeight = layout.barcodeHeight,
            topBitmapY = layout.topY,
            humanReadableMode = 0
        )

        // Compose WYSIWYG centered preview bitmap for Android UI
        val preview = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(preview)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(topBmp, 0f, layout.topY.toFloat(), null)

        val previewBarW = barMetrics.barWidthDots.coerceIn(60, (w - 16).coerceAtLeast(60))
        val previewBarX = ((w - previewBarW) / 2f).coerceAtLeast(8f)
        val realBars = QrCodeGenerator.generateCode128Bitmap(barcodeCode, previewBarW, layout.barcodeHeight)
        if (realBars != null) {
            canvas.drawBitmap(realBars, previewBarX, layout.barcodeY.toFloat(), null)
            realBars.recycle()
        }

        canvas.drawBitmap(bottomBmp, 0f, layout.bottomY.toFloat(), null)

        // Subtle label boundary outline
        val borderPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRect(1f, 1f, w - 1f, h - 1f, borderPaint)

        topBmp.recycle()
        bottomBmp.recycle()

        return RenderedTsplLabel(
            tsplBytes = tsplBytes,
            barcodeCode = barcodeCode,
            previewBitmap = preview,
            barcodeMetrics = barMetrics
        )
    }
}
