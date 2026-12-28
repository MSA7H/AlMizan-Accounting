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
        if (modules.isEmpty() || pageWidthPt <= 10f) return emptyList()
        val safeQuiet = quietZoneRatio.coerceIn(0.04f, 0.20f)
        val usableWidthPt = (pageWidthPt * (1f - 2f * safeQuiet)).coerceAtLeast(16f)
        val moduleWidthPt = usableWidthPt / modules.size.toFloat()
        val startX = (pageWidthPt - usableWidthPt) / 2f

        val bars = ArrayList<VectorBarRect>(modules.size / 2)
        var i = 0
        while (i < modules.size) {
            if (modules[i]) {
                val runStart = i
                while (i < modules.size && modules[i]) {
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
 * an exact physical-millimeter `PdfDocument` page (`widthMm × heightMm`), compatible with 100% of
 * Windows GDI thermal printers (Zebra, Brother, Dymo, Xprinter GDI), Android Print Services, and PDF viewers.
 */
object VectorLabelPdfExporter {

    private fun fitCenteredTextSize(
        paint: Paint,
        text: String,
        targetSizePt: Float,
        minSizePt: Float,
        maxWidthPt: Float
    ): Float {
        var sz = targetSizePt
        paint.textSize = sz
        while (sz > minSizePt && paint.measureText(text) > maxWidthPt) {
            sz -= 0.35f
            paint.textSize = sz
        }
        return sz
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

        for (pageNum in 1..totalPages) {
            val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            // Vertical proportions centered cleanly inside any custom mm label height
            val topBandH = hf * (if (hasCompany) 0.28f else 0.20f)
            val bottomBandH = hf * (if (hasPrice) 0.27f else 0.15f)
            val gapTop = (hf * 0.025f).coerceAtLeast(1.5f)
            val gapBottom = (hf * 0.02f).coerceAtLeast(1.2f)
            val barH = (hf - topBandH - bottomBandH - gapTop - gapBottom - (hf * 0.06f))
                .coerceIn(hf * 0.28f, hf * 0.50f)

            val contentH = topBandH + gapTop + barH + gapBottom + bottomBandH
            val startY = ((hf - contentH) / 2f).coerceAtLeast(1.5f)

            // 1. Top Vector Typography (Company Name + Product Name)
            if (hasCompany) {
                val compSlotH = topBandH * 0.43f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                fitCenteredTextSize(textPaint, companyName, (hf * 0.090f).coerceIn(5.2f, 11f), 4.2f, maxTextW)
                val fm1 = textPaint.fontMetrics
                val cy1 = startY + compSlotH / 2f - (fm1.ascent + fm1.descent) / 2f
                canvas.drawText(companyName, wf / 2f, cy1, textPaint)

                val prodSlotH = topBandH * 0.57f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                fitCenteredTextSize(textPaint, productName, (hf * 0.118f).coerceIn(6.2f, 14.5f), 4.8f, maxTextW)
                val fm2 = textPaint.fontMetrics
                val cy2 = startY + compSlotH + prodSlotH / 2f - (fm2.ascent + fm2.descent) / 2f
                canvas.drawText(productName, wf / 2f, cy2, textPaint)
            } else {
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                fitCenteredTextSize(textPaint, productName, (hf * 0.128f).coerceIn(6.5f, 15.5f), 5.0f, maxTextW)
                val fm = textPaint.fontMetrics
                val cy = startY + topBandH / 2f - (fm.ascent + fm.descent) / 2f
                canvas.drawText(productName, wf / 2f, cy, textPaint)
            }

            // 2. Center Mathematical Vector Code 128 Bars
            val barTop = startY + topBandH + gapTop
            val barBottom = barTop + barH
            for (bar in vectorBars) {
                canvas.drawRect(RectF(bar.leftPt, barTop, bar.rightPt, barBottom), barPaint)
            }

            // 3. Bottom Vector Typography (Monospace Code 128 Digits + Optional Bold Price)
            val bottomStart = barBottom + gapBottom
            if (hasPrice) {
                val skuSlotH = bottomBandH * 0.42f
                textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                fitCenteredTextSize(textPaint, barcodeCode, (hf * 0.085f).coerceIn(4.8f, 10.5f), 4.0f, maxTextW)
                val fmSku = textPaint.fontMetrics
                val cySku = bottomStart + skuSlotH / 2f - (fmSku.ascent + fmSku.descent) / 2f
                canvas.drawText(barcodeCode, wf / 2f, cySku, textPaint)

                val priceSlotH = bottomBandH * 0.58f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                fitCenteredTextSize(textPaint, priceFormatted, (hf * 0.125f).coerceIn(6.5f, 15.5f), 5.0f, maxTextW)
                val fmPrice = textPaint.fontMetrics
                val cyPrice = bottomStart + skuSlotH + priceSlotH / 2f - (fmPrice.ascent + fmPrice.descent) / 2f
                canvas.drawText(priceFormatted, wf / 2f, cyPrice, textPaint)
            } else {
                textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                fitCenteredTextSize(textPaint, barcodeCode, (hf * 0.10f).coerceIn(5.2f, 12f), 4.2f, maxTextW)
                val fmSku = textPaint.fontMetrics
                val cySku = bottomStart + bottomBandH / 2f - (fmSku.ascent + fmSku.descent) / 2f
                canvas.drawText(barcodeCode, wf / 2f, cySku, textPaint)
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
