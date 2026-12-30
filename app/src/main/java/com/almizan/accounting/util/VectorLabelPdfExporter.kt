package com.almizan.accounting.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.zxing.oned.Code128Writer
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

data class VectorBarRect(
    val leftPt: Float,
    val rightPt: Float
) {
    val widthPt: Float get() = rightPt - leftPt
}

/**
 * Pure mathematical vector layout & Code 128 1D module calculator (zero Android Context dependency,
 * 100% unit-testable on JVM).
 * Uses ISO physical PDF points (1 mm = 72 / 25.4 pt) and merges contiguous black Code 128 modules
 * into exact floating-point vector rectangles for razor-sharp output at any thermal or laser DPI.
 */
object VectorLabelMath {

    const val POINTS_PER_MM: Float = 72f / 25.4f

    fun mmToPt(mm: Int): Float = mm * POINTS_PER_MM

    fun mmToPagePt(mm: Int): Int = (mm * POINTS_PER_MM).roundToInt().coerceAtLeast(36)

    /**
     * Encodes a Code 128 string into its exact 1D boolean module sequence (true = black bar, false = space)
     * with zero bitmap rasterization.
     */
    fun encodeCode128VectorModules(rawCode: String, fallbackId: Long = 1L): Pair<String, BooleanArray> {
        val clean = TsplCommandBuilder.sanitizeCode128(rawCode, fallbackId)
        val modules = Code128Writer().encode(clean)
        return clean to modules
    }

    /**
     * Maps a 1D boolean module sequence into horizontally centered, contiguous vector bar rectangles
     * in PDF points while preserving >= 7% quiet zones on left and right edges.
     */
    fun computeCenteredVectorBars(
        pageWidthPt: Float,
        modules: BooleanArray,
        quietZoneRatio: Float = 0.07f
    ): List<VectorBarRect> {
        val trimmed = TsplCommandBuilder.trimModuleQuietZone(modules)
        if (trimmed.isEmpty() || pageWidthPt <= 10f) return emptyList()
        val safeQuiet = quietZoneRatio.coerceIn(0.04f, 0.20f)
        val usableWidthPt = (pageWidthPt * (1f - 2f * safeQuiet)).coerceAtLeast(16f)
        val moduleWidthPt = usableWidthPt / trimmed.size.toFloat()
        val startX = (pageWidthPt - usableWidthPt) / 2f

        val bars = ArrayList<VectorBarRect>(trimmed.size / 2)
        var i = 0
        while (i < trimmed.size) {
            if (trimmed[i]) {
                val runStart = i
                while (i < trimmed.size && trimmed[i]) {
                    i++
                }
                val left = startX + runStart * moduleWidthPt
                val right = startX + i * moduleWidthPt
                bars.add(VectorBarRect(leftPt = left, rightPt = right))
            } else {
                i++
            }
        }
        return bars
    }
}

data class RenderedVectorLabel(
    val pdfFile: File,
    val barcodeCode: String,
    val previewBitmap: Bitmap,
    val pageWidthPt: Int,
    val pageHeightPt: Int,
    val vectorBarCount: Int
)

/**
 * True Vector PDF Thermal Label Generator (`PDF متجهي`).
 * Draws mathematical Code 128 vector rectangles + crisp centered Arabic RTL typography directly onto
 * an exact physical-millimeter `PdfDocument` page (`widthMm × heightMm`), strictly dead-centered
 * both horizontally and vertically, compatible with 100% of Windows GDI thermal printers,
 * Android Print Services, and PDF viewers.
 */
object VectorLabelPdfExporter {

    private data class VectorLineSpec(
        val text: String,
        val targetPt: Float,
        val minPt: Float,
        val bold: Boolean,
        val monospace: Boolean = false
    )

    private data class MeasuredVectorLine(
        val spec: VectorLineSpec,
        val sizePt: Float,
        val ascent: Float,
        val descent: Float,
        val boxH: Float
    )

    private fun measureLine(
        paint: Paint,
        line: VectorLineSpec,
        maxWidthPt: Float,
        extraScale: Float = 1f
    ): MeasuredVectorLine {
        val family = if (line.monospace) Typeface.MONOSPACE else Typeface.DEFAULT
        paint.typeface = Typeface.create(family, if (line.bold) Typeface.BOLD else Typeface.NORMAL)
        val minSz = (line.minPt * extraScale.coerceAtMost(1f)).coerceAtLeast(3.6f)
        var sz = (line.targetPt * extraScale).coerceAtLeast(minSz)
        paint.textSize = sz
        while (sz > minSz && paint.measureText(line.text) > maxWidthPt) {
            sz -= 0.3f
            paint.textSize = sz
        }
        val fm = paint.fontMetrics
        val boxH = ((fm.descent - fm.ascent) * 1.08f).coerceAtLeast(sz * 1.05f)
        return MeasuredVectorLine(line, sz, fm.ascent, fm.descent, boxH)
    }

    fun generateVectorLabelPdfFile(
        context: Context,
        companyName: String,
        productName: String,
        rawSku: String,
        productId: Long,
        priceFormatted: String,
        spec: TsplLabelSpec,
        pageCopies: Int = 1
    ): Pair<File, Pair<String, Int>> {
        val widthMm = spec.safeWidthMm
        val heightMm = spec.safeHeightMm
        val pageW = VectorLabelMath.mmToPagePt(widthMm)
        val pageH = VectorLabelMath.mmToPagePt(heightMm)
        val wf = pageW.toFloat()
        val hf = pageH.toFloat()
        val textScale = spec.safeTextScale

        val (barcodeCode, modules) = VectorLabelMath.encodeCode128VectorModules(rawSku, productId)
        val vectorBars = VectorLabelMath.computeCenteredVectorBars(wf, modules, quietZoneRatio = 0.07f)

        val hasCompany = spec.showCompanyName && companyName.isNotBlank()
        val hasPrice = spec.showPrice && priceFormatted.isNotBlank()

        val doc = PdfDocument()
        val totalPages = pageCopies.coerceIn(1, 200)

        val barPaint = Paint().apply {
            isAntiAlias = false // Crisp razor edges on barcode vertical bars
            color = Color.BLACK
            style = Paint.Style.FILL
        }

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
            isSubpixelText = true
        }

        val padX = (wf * 0.055f).coerceAtLeast(4f)
        val maxTextW = (wf - padX * 2f).coerceAtLeast(24f)

        // Build active text line definitions scaled cleanly by user's textScale
        val topSpecs = buildList {
            if (hasCompany) {
                add(
                    VectorLineSpec(
                        text = companyName.trim(),
                        targetPt = (hf * 0.088f).coerceIn(5.0f, 11.5f) * textScale,
                        minPt = 4.0f,
                        bold = false
                    )
                )
            }
            add(
                VectorLineSpec(
                    text = productName.trim(),
                    targetPt = (hf * (if (hasCompany) 0.115f else 0.132f)).coerceIn(6.0f, 15.5f) * textScale,
                    minPt = 4.6f,
                    bold = true
                )
            )
        }

        val bottomSpecs = buildList {
            add(
                VectorLineSpec(
                    text = barcodeCode,
                    targetPt = (hf * (if (hasPrice) 0.085f else 0.102f)).coerceIn(4.8f, 12.0f) * textScale,
                    minPt = 4.0f,
                    bold = !hasPrice,
                    monospace = true
                )
            )
            if (hasPrice) {
                add(
                    VectorLineSpec(
                        text = priceFormatted.trim(),
                        targetPt = (hf * 0.125f).coerceIn(6.2f, 15.5f) * textScale,
                        minPt = 4.8f,
                        bold = true
                    )
                )
            }
        }

        val padY = (hf * 0.045f).coerceIn(2.0f, 6.0f)
        val lineGap = (hf * 0.016f).coerceIn(0.8f, 2.5f)
        val gapTop = (hf * 0.032f).coerceIn(1.5f, 4.0f)
        val gapBottom = (hf * 0.025f).coerceIn(1.2f, 3.2f)
        val minBarH = (hf * 0.30f).coerceAtLeast(14f)

        var measuredTop = topSpecs.map { measureLine(textPaint, it, maxTextW) }
        var measuredBottom = bottomSpecs.map { measureLine(textPaint, it, maxTextW) }

        fun stackHeight(lines: List<MeasuredVectorLine>): Float =
            lines.sumOf { it.boxH.toDouble() }.toFloat() + (lines.size - 1).coerceAtLeast(0) * lineGap

        var topTotalH = stackHeight(measuredTop)
        var bottomTotalH = stackHeight(measuredBottom)
        val maxTextBudget = (hf - padY * 2f - gapTop - gapBottom - minBarH).coerceAtLeast(12f)
        if (topTotalH + bottomTotalH > maxTextBudget && (topTotalH + bottomTotalH) > 0f) {
            val shrink = (maxTextBudget / (topTotalH + bottomTotalH)).coerceIn(0.45f, 1f)
            measuredTop = topSpecs.map { measureLine(textPaint, it, maxTextW, shrink) }
            measuredBottom = bottomSpecs.map { measureLine(textPaint, it, maxTextW, shrink) }
            topTotalH = stackHeight(measuredTop)
            bottomTotalH = stackHeight(measuredBottom)
        }

        val remainingForBar = (hf - padY * 2f - topTotalH - bottomTotalH - gapTop - gapBottom).coerceAtLeast(minBarH)
        val idealBarRatio = if (!hasCompany && !hasPrice) 0.44f else 0.38f
        val barH = (hf * idealBarRatio).coerceIn(minBarH, remainingForBar)

        val totalContentH = topTotalH + gapTop + barH + gapBottom + bottomTotalH
        val startY = ((hf - totalContentH) / 2f).coerceAtLeast(1.0f)

        for (pageNum in 1..totalPages) {
            val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            // 1. Top Vector Typography — strictly centered horizontally & vertically
            var cursorY = startY
            measuredTop.forEachIndexed { idx, m ->
                val family = if (m.spec.monospace) Typeface.MONOSPACE else Typeface.DEFAULT
                textPaint.typeface = Typeface.create(family, if (m.spec.bold) Typeface.BOLD else Typeface.NORMAL)
                textPaint.textSize = m.sizePt
                val baseline = cursorY + (m.boxH - (m.ascent + m.descent)) / 2f
                canvas.drawText(m.spec.text, wf / 2f, baseline, textPaint)
                cursorY += m.boxH + if (idx < measuredTop.lastIndex) lineGap else 0f
            }

            // 2. Center Mathematical Vector Code 128 Bars
            val barTop = startY + topTotalH + gapTop
            val barBottom = barTop + barH
            for (bar in vectorBars) {
                canvas.drawRect(RectF(bar.leftPt, barTop, bar.rightPt, barBottom), barPaint)
            }

            // 3. Bottom Vector Typography — strictly centered horizontally & vertically
            var bottomCursorY = barBottom + gapBottom
            measuredBottom.forEachIndexed { idx, m ->
                val family = if (m.spec.monospace) Typeface.MONOSPACE else Typeface.DEFAULT
                textPaint.typeface = Typeface.create(family, if (m.spec.bold) Typeface.BOLD else Typeface.NORMAL)
                textPaint.textSize = m.sizePt
                val baseline = bottomCursorY + (m.boxH - (m.ascent + m.descent)) / 2f
                canvas.drawText(m.spec.text, wf / 2f, baseline, textPaint)
                bottomCursorY += m.boxH + if (idx < measuredBottom.lastIndex) lineGap else 0f
            }

            doc.finishPage(page)
        }

        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "VectorLabel_${barcodeCode}_${widthMm}x${heightMm}mm.pdf")
        FileOutputStream(file).use { fos ->
            doc.writeTo(fos)
        }
        doc.close()
        return file to (barcodeCode to vectorBars.size)
    }

    fun renderProductVectorLabel(
        context: Context,
        companyName: String,
        productName: String,
        rawSku: String,
        productId: Long,
        priceFormatted: String,
        spec: TsplLabelSpec
    ): RenderedVectorLabel {
        val (pdfFile, meta) = generateVectorLabelPdfFile(
            context = context,
            companyName = companyName,
            productName = productName,
            rawSku = rawSku,
            productId = productId,
            priceFormatted = priceFormatted,
            spec = spec,
            pageCopies = 1
        )
        val (barcodeCode, barCount) = meta
        val pageW = VectorLabelMath.mmToPagePt(spec.safeWidthMm)
        val pageH = VectorLabelMath.mmToPagePt(spec.safeHeightMm)

        // Render live crisp preview directly from the Vector PDF at ~12 px/mm (~300 DPI equivalent)
        val previewW = (spec.safeWidthMm * 12).coerceIn(320, 960)
        val previewH = (spec.safeHeightMm * 12).coerceIn(200, 720)
        val previewBmp = Bitmap.createBitmap(previewW, previewH, Bitmap.Config.ARGB_8888)
        val previewCanvas = Canvas(previewBmp)
        previewCanvas.drawColor(Color.WHITE)

        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount > 0) {
                        renderer.openPage(0).use { p ->
                            p.render(previewBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        }

        val borderPaint = Paint().apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        previewCanvas.drawRect(1f, 1f, previewW - 1f, previewH - 1f, borderPaint)

        return RenderedVectorLabel(
            pdfFile = pdfFile,
            barcodeCode = barcodeCode,
            previewBitmap = previewBmp,
            pageWidthPt = pageW,
            pageHeightPt = pageH,
            vectorBarCount = barCount
        )
    }
}
