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
    val showCompanyName: Boolean = false,
    val showPrice: Boolean = false,
    val textScale: Float = 1.0f
) {
    val safeWidthMm: Int get() = widthMm.coerceIn(20, 110)
    val safeHeightMm: Int get() = heightMm.coerceIn(15, 100)
    val safeGapMm: Int get() = gapMm.coerceIn(1, 10)
    val safeTextScale: Float get() = textScale.coerceIn(0.65f, 1.60f)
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
     * Trims any leading/trailing white (false) padding modules so horizontal centering is measured
     * strictly from the outermost black bar to the outermost black bar.
     */
    fun trimModuleQuietZone(modules: BooleanArray): BooleanArray {
        if (modules.isEmpty()) return modules
        var first = 0
        while (first < modules.size && !modules[first]) first++
        if (first >= modules.size) return BooleanArray(0)
        var last = modules.size - 1
        while (last > first && !modules[last]) last--
        return if (first == 0 && last == modules.size - 1) modules else modules.copyOfRange(first, last + 1)
    }

    /**
     * Picks the crispest integer dot width per module (1..3) for an exact Code 128 module sequence
     * and computes exact centered horizontal X in dots so left & right quiet zones match within <= 1 dot.
     */
    fun computeExactCenteredBitmapBarMetrics(widthDots: Int, moduleCount: Int): CenteredBarcodeMetrics {
        val safeModules = moduleCount.coerceAtLeast(1)
        val maxUsableWidth = (widthDots * 0.86).toInt().coerceAtLeast(48)
        var chosenNarrow = 1
        for (candidate in 3 downTo 1) {
            if (safeModules * candidate <= maxUsableWidth) {
                chosenNarrow = candidate
                break
            }
        }
        val barWidth = (safeModules * chosenNarrow).coerceAtMost((widthDots - 8).coerceAtLeast(32))
        val barcodeX = ((widthDots - barWidth) / 2).coerceAtLeast(4)
        return CenteredBarcodeMetrics(
            narrowDots = chosenNarrow,
            estimatedModules = safeModules,
            barWidthDots = barWidth,
            barcodeX = barcodeX
        )
    }

    /**
     * Builds a complete TSPL2 full-label 1-bit BITMAP packet with explicit hardware origin reset
     * (SHIFT 0, OFFSET 0 mm, DIRECTION 1,0, REFERENCE 0,0) so every thermal printer (Xprinter,
     * TSC, Gprinter, Rongta) prints strictly dead-centered with zero firmware barcode-width drift.
     */
    fun buildCenteredFullBitmapLabelPacket(
        spec: TsplLabelSpec,
        widthDots: Int,
        heightDots: Int,
        packedBits: ByteArray
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val safeCopies = spec.copies.coerceIn(1, 200)
        val safeDensity = spec.density.coerceIn(1, 15)
        val header = buildString {
            append("SIZE ${spec.safeWidthMm} mm,${spec.safeHeightMm} mm\r\n")
            append("GAP ${spec.safeGapMm} mm,0 mm\r\n")
            append("SHIFT 0\r\n")
            append("OFFSET 0 mm\r\n")
            append("DIRECTION 1,0\r\n")
            append("DENSITY $safeDensity\r\n")
            append("REFERENCE 0,0\r\n")
            append("CLS\r\n")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))
        if (widthDots > 0 && heightDots > 0 && packedBits.isNotEmpty()) {
            val bitmapX = ((spec.widthDots - widthDots) / 2).coerceAtLeast(0)
            val bitmapY = ((spec.heightDots - heightDots) / 2).coerceAtLeast(0)
            out.write(buildBitmapChunkCommand(bitmapX, bitmapY, widthDots, heightDots, packedBits))
        }
        out.write("PRINT $safeCopies,1\r\n".toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    /**
     * Builds a complete center-aligned TSPL2 hybrid packet (kept for protocol compatibility):
     * - Hardware origin reset (SHIFT 0, OFFSET 0 mm, REFERENCE 0,0)
     * - Top Arabic BITMAP strip (Company Name + Product Name)
     * - Center native TSPL BARCODE 128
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
            append("SHIFT 0\r\n")
            append("OFFSET 0 mm\r\n")
            append("DIRECTION 1,0\r\n")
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
 * Android Canvas-based Arabic RTL renderer for TSPL2 barcode labels + pixel-identical WYSIWYG preview.
 * Renders the entire label (text + razor-sharp integer-dot Code 128 barcode) as one unified,
 * strictly dead-centered 1-bit monochrome bitmap so physical thermal output matches the preview 1:1.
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
        val targetPx: Float,
        val minPx: Float,
        val bold: Boolean,
        val monospace: Boolean = false
    )

    private data class MeasuredStripLine(
        val line: StripLine,
        val fittedPx: Float,
        val ascent: Float,
        val descent: Float,
        val boxH: Float
    )

    private fun measureStripLine(
        paint: Paint,
        line: StripLine,
        maxWidthPx: Float,
        extraScale: Float = 1f
    ): MeasuredStripLine {
        val family = if (line.monospace) Typeface.MONOSPACE else Typeface.DEFAULT
        paint.typeface = Typeface.create(family, if (line.bold) Typeface.BOLD else Typeface.NORMAL)
        val minSz = (line.minPx * extraScale.coerceAtMost(1f)).coerceAtLeast(9f)
        var sz = (line.targetPx * extraScale).coerceAtLeast(minSz)
        paint.textSize = sz
        while (sz > minSz && paint.measureText(line.text) > maxWidthPx) {
            sz -= 0.75f
            paint.textSize = sz
        }
        val fm = paint.fontMetrics
        val boxH = ((fm.descent - fm.ascent) * 1.06f).coerceAtLeast(sz * 1.05f)
        return MeasuredStripLine(line, sz, fm.ascent, fm.descent, boxH)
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
        val wf = w.toFloat()
        val hf = h.toFloat()
        val textScale = spec.safeTextScale

        val (barcodeCode, rawModules) = VectorLabelMath.encodeCode128VectorModules(rawSku, productId)
        val trimmedModules = TsplCommandBuilder.trimModuleQuietZone(rawModules)
        val barMetrics = TsplCommandBuilder.computeExactCenteredBitmapBarMetrics(w, trimmedModules.size)

        val hasCompany = spec.showCompanyName && companyName.isNotBlank()
        val hasPrice = spec.showPrice && priceFormatted.isNotBlank()

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
        }
        val barPaint = Paint().apply {
            isAntiAlias = false // Pure razor-sharp 1-bit dots with zero fuzzy edges
            color = Color.BLACK
            style = Paint.Style.FILL
        }

        val padX = (wf * 0.055f).coerceAtLeast(8f)
        val maxTextW = (wf - padX * 2f).coerceAtLeast(48f)

        // Build only the active text lines, scaled cleanly by spec.safeTextScale
        val topSpecs = buildList {
            if (hasCompany) {
                add(
                    StripLine(
                        text = companyName.trim(),
                        targetPx = (hf * 0.088f).coerceIn(13f, 28f) * textScale,
                        minPx = 10f,
                        bold = false
                    )
                )
            }
            add(
                StripLine(
                    text = productName.trim(),
                    targetPx = (hf * (if (hasCompany) 0.115f else 0.132f)).coerceIn(16f, 38f) * textScale,
                    minPx = 11f,
                    bold = true
                )
            )
        }

        val bottomSpecs = buildList {
            add(
                StripLine(
                    text = barcodeCode,
                    targetPx = (hf * (if (hasPrice) 0.085f else 0.102f)).coerceIn(12f, 28f) * textScale,
                    minPx = 10f,
                    bold = !hasPrice,
                    monospace = true
                )
            )
            if (hasPrice) {
                add(
                    StripLine(
                        text = priceFormatted.trim(),
                        targetPx = (hf * 0.125f).coerceIn(16f, 38f) * textScale,
                        minPx = 11f,
                        bold = true
                    )
                )
            }
        }

        val padY = (hf * 0.045f).coerceIn(6f, 16f)
        val lineGap = (hf * 0.016f).coerceIn(2f, 6f)
        val gapAboveBar = (hf * 0.032f).coerceIn(4f, 11f)
        val gapBelowBar = (hf * 0.025f).coerceIn(3f, 9f)
        val minBarH = (hf * 0.30f).coerceAtLeast(32f)

        var measuredTop = topSpecs.map { measureStripLine(textPaint, it, maxTextW) }
        var measuredBottom = bottomSpecs.map { measureStripLine(textPaint, it, maxTextW) }

        fun stackH(lines: List<MeasuredStripLine>): Float =
            lines.sumOf { it.boxH.toDouble() }.toFloat() + (lines.size - 1).coerceAtLeast(0) * lineGap

        var topTotalH = stackH(measuredTop)
        var bottomTotalH = stackH(measuredBottom)
        val maxTextBudget = (hf - padY * 2f - gapAboveBar - gapBelowBar - minBarH).coerceAtLeast(28f)
        if (topTotalH + bottomTotalH > maxTextBudget && (topTotalH + bottomTotalH) > 0f) {
            val shrink = (maxTextBudget / (topTotalH + bottomTotalH)).coerceIn(0.45f, 1f)
            measuredTop = topSpecs.map { measureStripLine(textPaint, it, maxTextW, shrink) }
            measuredBottom = bottomSpecs.map { measureStripLine(textPaint, it, maxTextW, shrink) }
            topTotalH = stackH(measuredTop)
            bottomTotalH = stackH(measuredBottom)
        }

        val remainingForBar = (hf - padY * 2f - topTotalH - bottomTotalH - gapAboveBar - gapBelowBar).coerceAtLeast(minBarH)
        val idealBarRatio = if (!hasCompany && !hasPrice) 0.44f else 0.38f
        val barH = (hf * idealBarRatio).coerceIn(minBarH, remainingForBar)

        val totalStackH = topTotalH + gapAboveBar + barH + gapBelowBar + bottomTotalH
        val startY = ((hf - totalStackH) / 2f).coerceAtLeast(2f)

        // Render unified dead-centered full-label monochrome canvas
        val fullBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(fullBmp)
        canvas.drawColor(Color.WHITE)

        // 1. Top centered text
        var cursorY = startY
        measuredTop.forEachIndexed { idx, m ->
            val family = if (m.line.monospace) Typeface.MONOSPACE else Typeface.DEFAULT
            textPaint.typeface = Typeface.create(family, if (m.line.bold) Typeface.BOLD else Typeface.NORMAL)
            textPaint.textSize = m.fittedPx
            val baseline = cursorY + (m.boxH - (m.ascent + m.descent)) / 2f
            canvas.drawText(m.line.text, wf / 2f, baseline, textPaint)
            cursorY += m.boxH + if (idx < measuredTop.lastIndex) lineGap else 0f
        }

        // 2. Center crisp 1-bit Code 128 bars (exact integer dot width when fitting, zero firmware drift)
        val barTop = startY + topTotalH + gapAboveBar
        val barBottom = barTop + barH
        val narrow = barMetrics.narrowDots
        if (trimmedModules.isNotEmpty() && trimmedModules.size * narrow <= w - 8) {
            val exactBarW = trimmedModules.size * narrow
            val barLeft = (w - exactBarW) / 2
            var i = 0
            while (i < trimmedModules.size) {
                if (trimmedModules[i]) {
                    val runStart = i
                    while (i < trimmedModules.size && trimmedModules[i]) i++
                    canvas.drawRect(
                        (barLeft + runStart * narrow).toFloat(),
                        barTop,
                        (barLeft + i * narrow).toFloat(),
                        barBottom,
                        barPaint
                    )
                } else {
                    i++
                }
            }
        } else {
            val vecBars = VectorLabelMath.computeCenteredVectorBars(wf, trimmedModules, quietZoneRatio = 0.05f)
            for (b in vecBars) {
                canvas.drawRect(b.leftPt, barTop, b.rightPt, barBottom, barPaint)
            }
        }

        // 3. Bottom centered text (SKU + optional Price)
        var bottomCursorY = barBottom + gapBelowBar
        measuredBottom.forEachIndexed { idx, m ->
            val family = if (m.line.monospace) Typeface.MONOSPACE else Typeface.DEFAULT
            textPaint.typeface = Typeface.create(family, if (m.line.bold) Typeface.BOLD else Typeface.NORMAL)
            textPaint.textSize = m.fittedPx
            val baseline = bottomCursorY + (m.boxH - (m.ascent + m.descent)) / 2f
            canvas.drawText(m.line.text, wf / 2f, baseline, textPaint)
            bottomCursorY += m.boxH + if (idx < measuredBottom.lastIndex) lineGap else 0f
        }

        val packedBits = bitmapToTsplBits(fullBmp)
        val tsplBytes = TsplCommandBuilder.buildCenteredFullBitmapLabelPacket(
            spec = spec,
            widthDots = w,
            heightDots = h,
            packedBits = packedBits
        )

        // Build exact WYSIWYG preview (copy of fullBmp + subtle label edge border for UI only)
        val preview = fullBmp.copy(Bitmap.Config.ARGB_8888, true)
        fullBmp.recycle()
        val previewCanvas = Canvas(preview)
        val borderPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        previewCanvas.drawRect(1f, 1f, w - 1f, h - 1f, borderPaint)

        return RenderedTsplLabel(
            tsplBytes = tsplBytes,
            barcodeCode = barcodeCode,
            previewBitmap = preview,
            barcodeMetrics = barMetrics
        )
    }
}
