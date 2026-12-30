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
import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.*
import java.io.File
import java.io.FileOutputStream

/**
 * Native Android RTL Arabic PDF & Image generator supporting:
 * 1) Full Color Emerald/Gold mode for sharing as PDF or PNG Image (WhatsApp/Telegram)
 * 2) Dedicated Laser-Optimized Pure Black & White mode (monochrome = true) for B&W printers via Windows 7 Bridge
 * 3) Full template customization from Settings (margins, font scale, title, tax #, units, notes, signatures, QR)
 */
object PdfExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842

    private data class Palette(
        val monochrome: Boolean,
        val bannerBg: Int,
        val bannerAccent: Int,
        val bannerTitleText: Int,
        val bannerSubText: Int,
        val bannerBorder: Int?,
        val tableHeaderBg: Int,
        val tableHeaderText: Int,
        val zebraBg: Int,
        val lightBoxBg: Int,
        val border: Int,
        val textDark: Int,
        val textMuted: Int,
        val primaryAccent: Int,
        val profitColor: Int,
        val lossColor: Int
    )

    private fun palette(monochrome: Boolean): Palette = if (monochrome) {
        Palette(
            monochrome = true,
            bannerBg = Color.WHITE,
            bannerAccent = Color.BLACK,
            bannerTitleText = Color.BLACK,
            bannerSubText = Color.parseColor("#1E293B"),
            bannerBorder = Color.BLACK,
            tableHeaderBg = Color.parseColor("#E5E7EB"), // Crisp light tone for B&W laser legibility without black-toner smear
            tableHeaderText = Color.BLACK,
            zebraBg = Color.parseColor("#F8FAFC"),
            lightBoxBg = Color.WHITE,
            border = Color.BLACK,
            textDark = Color.BLACK,
            textMuted = Color.parseColor("#1F2937"),
            primaryAccent = Color.BLACK,
            profitColor = Color.BLACK,
            lossColor = Color.BLACK
        )
    } else {
        Palette(
            monochrome = false,
            bannerBg = Color.parseColor("#0B4F4A"),
            bannerAccent = Color.parseColor("#D97706"),
            bannerTitleText = Color.WHITE,
            bannerSubText = Color.parseColor("#CCFBF1"),
            bannerBorder = null,
            tableHeaderBg = Color.parseColor("#0B4F4A"),
            tableHeaderText = Color.WHITE,
            zebraBg = Color.parseColor("#F8FAFC"),
            lightBoxBg = Color.parseColor("#F1F5F9"),
            border = Color.parseColor("#CBD5E1"),
            textDark = Color.parseColor("#0F172A"),
            textMuted = Color.parseColor("#475569"),
            primaryAccent = Color.parseColor("#0B4F4A"),
            profitColor = Color.parseColor("#047857"),
            lossColor = Color.parseColor("#B91C1C")
        )
    }

    private fun exportsDir(context: Context): File = File(context.cacheDir, "exports").apply { mkdirs() }

    private fun rightPaint(size: Float, color: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun leftPaint(size: Float, color: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun fillPaint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun strokePaint(color: Int, width: Float = 1f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
    }

    private fun wrapTextToWidth(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val clean = text.trim().replace("\r", "").replace("\n", " ")
        if (clean.isEmpty()) return emptyList()
        if (paint.measureText(clean) <= maxWidth || maxLines <= 1) return listOf(clean)
        val words = clean.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = ""
        for (i in words.indices) {
            val w = words[i]
            val cand = if (current.isEmpty()) w else "$current $w"
            if (paint.measureText(cand) <= maxWidth || current.isEmpty()) {
                current = cand
            } else {
                lines.add(current)
                current = w
                if (lines.size == maxLines - 1) {
                    val rest = words.subList(i, words.size).joinToString(" ")
                    lines.add(rest)
                    return lines
                }
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        return lines
    }

    private data class HeaderLine(
        val text: String,
        val paint: Paint,
        val lineHeight: Float
    )

    private fun buildFittedWrappedLines(
        text: String,
        initialSize: Float,
        minSize: Float,
        color: Int,
        bold: Boolean,
        alignRight: Boolean,
        maxWidth: Float,
        maxLines: Int
    ): List<HeaderLine> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        var sz = initialSize
        val p = if (alignRight) rightPaint(sz, color, bold) else leftPaint(sz, color, bold)
        var wrapped = wrapTextToWidth(clean, p, maxWidth, maxLines)
        while (sz > minSize && wrapped.any { p.measureText(it) > maxWidth }) {
            sz -= 0.5f
            p.textSize = sz
            wrapped = wrapTextToWidth(clean, p, maxWidth, maxLines)
        }
        val fm = p.fontMetrics
        val lh = ((fm.descent - fm.ascent) * 1.18f).coerceAtLeast(sz * 1.15f)
        return wrapped.map { HeaderLine(it, p, lh) }
    }

    private fun drawHeader(
        canvas: Canvas,
        settings: CompanySettingsEntity,
        pal: Palette,
        documentTitle: String,
        subtitle: String,
        isInvoice: Boolean = false,
        documentDateMillis: Long? = null,
        partyLine: String = ""
    ): Float {
        val margin = settings.invoiceMarginPt.coerceIn(16, 44).toFloat()
        val fs = settings.invoiceFontScale.coerceIn(0.8f, 1.35f)
        val subScale = settings.invoiceHeaderSubFontScale.coerceIn(0.85f, 2.00f)
        val qrSizePt = settings.invoiceQrSizePt.coerceIn(44, 96).toFloat()

        val qrList = mutableListOf<Pair<Bitmap, String>>()
        if (settings.showQrOnInvoices && settings.qrChannelUrl.isNotBlank()) {
            QrCodeGenerator.generateQrBitmap(settings.qrChannelUrl, 320)?.let {
                qrList.add(it to settings.qrChannelLabel.ifBlank { "قناة التلغرام" })
            }
        }
        // Second QR appears ONLY on Invoices (beside Telegram QR)
        if (isInvoice && settings.showSecondaryQrOnInvoices && settings.qrSecondaryUrl.isNotBlank()) {
            QrCodeGenerator.generateQrBitmap(settings.qrSecondaryUrl, 320)?.let {
                qrList.add(it to settings.qrSecondaryLabel.ifBlank { "QR الثاني" })
            }
        }

        val topOffset = if (pal.monochrome) 14f else 0f
        val innerRight = PAGE_WIDTH - margin - (if (pal.monochrome) 10f else 0f)
        val innerLeft = margin + (if (pal.monochrome) 10f else 0f)
        val qrGap = 8f
        val qrBlockW = if (qrList.isNotEmpty()) {
            qrList.size * qrSizePt + (qrList.size - 1) * qrGap + 8f
        } else 0f

        val titleX = innerLeft + qrBlockW
        val remainingSpan = (innerRight - titleX).coerceAtLeast(180f)
        val colGap = 12f
        val rightMaxW = ((remainingSpan - colGap) * 0.58f).coerceAtLeast(115f)
        val midMaxW = ((remainingSpan - colGap) * 0.42f).coerceAtLeast(84f)
        val subTextColor = if (pal.monochrome) Color.BLACK else pal.bannerSubText

        // 1) Measure Right Column: Shop Name + Enlarged Business Activity + Enlarged Wrapped Address + Phone
        val rightLines = mutableListOf<HeaderLine>()
        rightLines += buildFittedWrappedLines(
            text = settings.companyName,
            initialSize = 17.5f * fs,
            minSize = 11.5f,
            color = pal.bannerTitleText,
            bold = true,
            alignRight = true,
            maxWidth = rightMaxW,
            maxLines = 1
        )
        if (settings.businessActivity.isNotBlank()) {
            rightLines += buildFittedWrappedLines(
                text = settings.businessActivity,
                initialSize = 10.2f * fs * subScale,
                minSize = 8.5f,
                color = subTextColor,
                bold = true,
                alignRight = true,
                maxWidth = rightMaxW,
                maxLines = 2
            )
        }
        if (settings.address.isNotBlank()) {
            rightLines += buildFittedWrappedLines(
                text = settings.address,
                initialSize = 9.6f * fs * subScale,
                minSize = 8.0f,
                color = subTextColor,
                bold = false,
                alignRight = true,
                maxWidth = rightMaxW,
                maxLines = 2
            )
        }
        val phoneTaxParts = mutableListOf<String>()
        if (settings.phone.isNotBlank()) phoneTaxParts.add(settings.phone.trim())
        if (settings.invoiceShowTaxNumber && settings.taxNumber.isNotBlank()) {
            phoneTaxParts.add("ضريبي: ${settings.taxNumber.trim()}")
        }
        if (phoneTaxParts.isNotEmpty()) {
            rightLines += buildFittedWrappedLines(
                text = phoneTaxParts.joinToString(" | "),
                initialSize = 9.6f * fs * subScale,
                minSize = 8.0f,
                color = subTextColor,
                bold = pal.monochrome,
                alignRight = true,
                maxWidth = rightMaxW,
                maxLines = 1
            )
        }

        // 2) Measure Middle Column: Document Title + Number + ONE Single Date + Optional Customer Name
        val docTitleColor = if (pal.monochrome) Color.BLACK else Color.parseColor("#FDE68A")
        val midLines = mutableListOf<HeaderLine>()
        midLines += buildFittedWrappedLines(
            text = documentTitle,
            initialSize = 14.0f * fs,
            minSize = 9.5f,
            color = docTitleColor,
            bold = true,
            alignRight = false,
            maxWidth = midMaxW,
            maxLines = 1
        )
        if (subtitle.isNotBlank()) {
            midLines += buildFittedWrappedLines(
                text = subtitle,
                initialSize = 9.2f * fs,
                minSize = 7.5f,
                color = pal.bannerTitleText,
                bold = pal.monochrome,
                alignRight = false,
                maxWidth = midMaxW,
                maxLines = 1
            )
        }
        val singleDateMillis = documentDateMillis ?: System.currentTimeMillis()
        midLines += buildFittedWrappedLines(
            text = "التاريخ: ${Formatters.formatDate(singleDateMillis)}",
            initialSize = 9.2f * fs,
            minSize = 7.5f,
            color = subTextColor,
            bold = pal.monochrome,
            alignRight = false,
            maxWidth = midMaxW,
            maxLines = 1
        )
        if (partyLine.isNotBlank()) {
            midLines += buildFittedWrappedLines(
                text = partyLine,
                initialSize = 9.6f * fs,
                minSize = 7.5f,
                color = pal.bannerTitleText,
                bold = true,
                alignRight = false,
                maxWidth = midMaxW,
                maxLines = 1
            )
        }

        val lineGap = 2.5f
        fun columnHeight(lines: List<HeaderLine>): Float =
            if (lines.isEmpty()) 0f
            else lines.sumOf { it.lineHeight.toDouble() }.toFloat() + (lines.size - 1) * lineGap

        val rightH = columnHeight(rightLines)
        val midH = columnHeight(midLines)
        val qrColH = if (qrList.isNotEmpty()) qrSizePt + 32f else 0f
        val bannerH = maxOf(96f, qrColH, rightH + 24f, midH + 24f)

        if (pal.monochrome) {
            // Crisp toner-saving White Header with Bold Black Laser Border
            canvas.drawRect(margin, 14f, PAGE_WIDTH - margin, 14f + bannerH, fillPaint(Color.WHITE))
            canvas.drawRect(margin, 14f, PAGE_WIDTH - margin, 14f + bannerH, strokePaint(Color.BLACK, 1.8f))
            canvas.drawLine(margin, 14f + bannerH - 3f, PAGE_WIDTH - margin, 14f + bannerH - 3f, strokePaint(Color.BLACK, 2.2f))
        } else {
            canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), bannerH, fillPaint(pal.bannerBg))
            canvas.drawRect(0f, bannerH, PAGE_WIDTH.toFloat(), bannerH + 4f, fillPaint(pal.bannerAccent))
        }

        // Draw 1 or 2 QR Codes vertically centered on left side of header
        var curQrX = innerLeft
        if (qrList.isNotEmpty()) {
            val boxTop = topOffset + ((bannerH - (qrSizePt + 16f)) / 2f).coerceAtLeast(8f)
            val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = (qrSizePt * 0.115f).coerceIn(7.0f, 9.5f)
                color = if (pal.monochrome) Color.BLACK else Color.parseColor("#FDE68A")
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            qrList.forEach { (bmp, label) ->
                canvas.drawRoundRect(
                    RectF(curQrX, boxTop, curQrX + qrSizePt, boxTop + qrSizePt),
                    5f, 5f, fillPaint(Color.WHITE)
                )
                if (pal.monochrome) {
                    canvas.drawRoundRect(
                        RectF(curQrX, boxTop, curQrX + qrSizePt, boxTop + qrSizePt),
                        5f, 5f, strokePaint(Color.BLACK, 1f)
                    )
                }
                val pad = (qrSizePt * 0.055f).coerceIn(3f, 5f)
                val dst = RectF(curQrX + pad, boxTop + pad, curQrX + qrSizePt - pad, boxTop + qrSizePt - pad)
                canvas.drawBitmap(bmp, null, dst, null)
                canvas.drawText(label.take(15), curQrX + qrSizePt / 2f, boxTop + qrSizePt + 12f, lblPaint)
                bmp.recycle()
                curQrX += qrSizePt + qrGap
            }
        }

        // Draw Right Column vertically centered inside bannerH
        var rY = topOffset + ((bannerH - rightH) / 2f).coerceAtLeast(10f)
        rightLines.forEachIndexed { idx, hl ->
            val fm = hl.paint.fontMetrics
            val baseline = rY + (hl.lineHeight - (fm.ascent + fm.descent)) / 2f
            canvas.drawText(hl.text, innerRight, baseline, hl.paint)
            rY += hl.lineHeight + if (idx < rightLines.lastIndex) lineGap else 0f
        }

        // Draw Middle Column vertically centered inside bannerH
        var mY = topOffset + ((bannerH - midH) / 2f).coerceAtLeast(10f)
        midLines.forEachIndexed { idx, hl ->
            val fm = hl.paint.fontMetrics
            val baseline = mY + (hl.lineHeight - (fm.ascent + fm.descent)) / 2f
            canvas.drawText(hl.text, titleX, baseline, hl.paint)
            mY += hl.lineHeight + if (idx < midLines.lastIndex) lineGap else 0f
        }

        return topOffset + bannerH + 14f
    }

    private fun drawFooter(canvas: Canvas, settings: CompanySettingsEntity, pal: Palette, pageNum: Int) {
        val margin = settings.invoiceMarginPt.coerceIn(16, 44).toFloat()
        val y = PAGE_HEIGHT - 24f
        canvas.drawLine(margin, y - 14f, PAGE_WIDTH - margin, y - 14f, strokePaint(pal.border, if (pal.monochrome) 1.2f else 0.8f))
        canvas.drawText(settings.invoiceFooter, PAGE_WIDTH - margin, y, rightPaint(8.5f, pal.textMuted))
        canvas.drawText("صفحة $pageNum | نظام الميزان للمحاسبة", margin, y, leftPaint(8.5f, pal.textMuted))
    }

    fun exportInvoicePdf(
        context: Context,
        settings: CompanySettingsEntity,
        invoice: InvoiceEntity,
        items: List<InvoiceItemEntity>,
        monochrome: Boolean = false
    ): File {
        val pal = palette(monochrome)
        val margin = settings.invoiceMarginPt.coerceIn(16, 44).toFloat()
        val fs = settings.invoiceFontScale.coerceIn(0.8f, 1.35f)
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas

        val docTitle = if (invoice.type == InvoiceType.SALE) {
            settings.invoiceTitleSale.ifBlank { InvoiceType.labelAr(invoice.type) }
        } else {
            InvoiceType.labelAr(invoice.type)
        }
        val typeSubtitle = if (invoice.type == InvoiceType.SALE && settings.invoiceShowPriceTier) {
            "رقم الفاتورة: ${invoice.invoiceNumber} (${PriceTier.labelAr(invoice.priceTier)})"
        } else {
            "رقم الفاتورة: ${invoice.invoiceNumber}"
        }
        val partyLabel = if (invoice.type == InvoiceType.SALE) "العميل" else "المستورد / المورد"
        val partyLine = if (invoice.contactName.isNotBlank()) "$partyLabel: ${invoice.contactName}" else ""

        // Clean single-date header (no duplicate print date, and no separate Seller/Date/Currency/Status box!)
        var y = drawHeader(
            canvas = canvas,
            settings = settings,
            pal = pal,
            documentTitle = docTitle,
            subtitle = typeSubtitle,
            isInvoice = true,
            documentDateMillis = invoice.dateMillis,
            partyLine = partyLine
        )

        fun drawItemsHeader(c: Canvas, topY: Float): Float {
            c.drawRect(margin, topY, PAGE_WIDTH - margin, topY + 26f, fillPaint(pal.tableHeaderBg))
            if (monochrome) {
                c.drawRect(margin, topY, PAGE_WIDTH - margin, topY + 26f, strokePaint(Color.BLACK, 1.2f))
            }
            val hp = rightPaint(10f * fs, pal.tableHeaderText, true)
            c.drawText("#", PAGE_WIDTH - margin - 8f, topY + 17f, hp)
            c.drawText("الصنف / البيان", PAGE_WIDTH - margin - 34f, topY + 17f, hp)
            c.drawText("الكمية", 308f, topY + 17f, hp)
            c.drawText("سعر الوحدة", 198f, topY + 17f, hp)
            c.drawText("الإجمالي", margin + 96f, topY + 17f, hp)
            return topY + 26f
        }

        y = drawItemsHeader(canvas, y)
        val rowH = (24f * fs).coerceIn(22f, 32f)

        items.forEachIndexed { idx, item ->
            if (y > PAGE_HEIGHT - 175f) {
                drawFooter(canvas, settings, pal, pageNum)
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                y = drawHeader(
                    canvas = canvas,
                    settings = settings,
                    pal = pal,
                    documentTitle = docTitle,
                    subtitle = "رقم الفاتورة: ${invoice.invoiceNumber} (تابع)",
                    isInvoice = true,
                    documentDateMillis = invoice.dateMillis,
                    partyLine = partyLine
                )
                y = drawItemsHeader(canvas, y)
            }

            if (idx % 2 == 1 && !monochrome) {
                canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + rowH, fillPaint(pal.zebraBg))
            }
            canvas.drawLine(margin, y + rowH, PAGE_WIDTH - margin, y + rowH, strokePaint(pal.border, if (monochrome) 0.8f else 0.5f))

            val rp = rightPaint(9.5f * fs, pal.textDark)
            val textY = y + rowH * 0.68f
            canvas.drawText("${idx + 1}", PAGE_WIDTH - margin - 8f, textY, rp)
            val nameTrunc = if (item.productName.length > 30) item.productName.take(28) + ".." else item.productName
            canvas.drawText(nameTrunc, PAGE_WIDTH - margin - 34f, textY, rp)

            val qtyStr = when {
                item.quantityDisplay.isNotBlank() -> item.quantityDisplay
                settings.invoiceShowItemUnit -> "${Formatters.formatNumber(item.quantity)} ${item.unit}"
                else -> Formatters.formatNumber(item.quantity)
            }
            val qtyPaint = rightPaint(9.2f * fs, pal.textDark)
            while (qtyPaint.measureText(qtyStr) > 104f && qtyPaint.textSize > 6.8f) {
                qtyPaint.textSize -= 0.5f
            }
            canvas.drawText(qtyStr, 308f, textY, qtyPaint)
            canvas.drawText(Formatters.formatMoney(item.unitPrice, invoice.currency), 198f, textY, rp)
            canvas.drawText(Formatters.formatMoney(item.lineTotal, invoice.currency), margin + 96f, textY, rightPaint(9.5f * fs, pal.textDark, true))
            y += rowH
        }

        y += 16f
        if (y > PAGE_HEIGHT - 195f) {
            drawFooter(canvas, settings, pal, pageNum)
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            canvas = page.canvas
            y = 48f
        }

        // Totals Summary Box (Left aligned)
        val boxLeft = margin
        val boxRight = margin + 265f
        val boxHeight = if (settings.invoiceShowRemaining) 124f else 88f
        canvas.drawRect(boxLeft, y, boxRight, y + boxHeight, fillPaint(pal.lightBoxBg))
        canvas.drawRect(boxLeft, y, boxRight, y + boxHeight, strokePaint(pal.primaryAccent, 1.4f))

        fun drawSummaryLine(label: String, value: String, rowY: Float, color: Int = pal.textDark, bold: Boolean = false) {
            canvas.drawText(label, boxRight - 10f, rowY, rightPaint(9.8f * fs, pal.textMuted, bold))
            canvas.drawText(value, boxLeft + 10f, rowY, leftPaint(10.2f * fs, color, bold))
        }

        drawSummaryLine("المجموع الفرعي:", Formatters.formatMoney(invoice.subtotal, invoice.currency), y + 20f)
        drawSummaryLine("الخصم:", Formatters.formatMoney(invoice.discountAmount, invoice.currency), y + 38f)
        drawSummaryLine("الضريبة (${Formatters.formatNumber(invoice.taxRate)}%):", Formatters.formatMoney(invoice.taxAmount, invoice.currency), y + 56f)
        canvas.drawLine(boxLeft + 8f, y + 64f, boxRight - 8f, y + 64f, strokePaint(pal.border, 1f))
        drawSummaryLine("الصافي الإجمالي:", Formatters.formatMoney(invoice.totalAmount, invoice.currency), y + 81f, pal.primaryAccent, true)
        if (settings.invoiceShowRemaining) {
            drawSummaryLine("المدفوع:", Formatters.formatMoney(invoice.paidAmount, invoice.currency), y + 99f, pal.profitColor, true)
            drawSummaryLine("المتبقي:", Formatters.formatMoney(invoice.remainingAmount, invoice.currency), y + 117f, if (invoice.remainingAmount > 0.01) pal.lossColor else pal.profitColor, true)
        }

        val effectiveNotes = invoice.notes.trim().ifBlank { settings.invoiceDefaultNote.trim() }
        if (settings.invoiceShowNotes && effectiveNotes.isNotBlank()) {
            canvas.drawText("ملاحظات:", PAGE_WIDTH - margin, y + 18f, rightPaint(10f * fs, pal.primaryAccent, true))
            val notePaint = rightPaint(9.2f * fs, pal.textMuted)
            val maxNoteWidth = (PAGE_WIDTH - margin - (boxRight + 14f)).coerceAtLeast(140f)
            val words = effectiveNotes.replace("\r", "").replace("\n", " • ").split(" ")
            val wrappedLines = mutableListOf<String>()
            var currentLine = ""
            for (w in words) {
                val candidate = if (currentLine.isEmpty()) w else "$currentLine $w"
                if (notePaint.measureText(candidate) <= maxNoteWidth) {
                    currentLine = candidate
                } else {
                    if (currentLine.isNotEmpty()) wrappedLines.add(currentLine)
                    currentLine = w
                    if (wrappedLines.size >= 4) break
                }
            }
            if (currentLine.isNotEmpty() && wrappedLines.size < 4) wrappedLines.add(currentLine)
            wrappedLines.forEachIndexed { idx, lineText ->
                canvas.drawText(lineText, PAGE_WIDTH - margin, y + 36f + idx * (14f * fs), notePaint)
            }
        }

        // Optional Signature Row
        if (settings.invoiceShowSignatureLine) {
            val sigY = (y + boxHeight + 44f).coerceAtMost(PAGE_HEIGHT - 56f)
            canvas.drawLine(PAGE_WIDTH - margin - 160f, sigY, PAGE_WIDTH - margin, sigY, strokePaint(pal.border, 1f))
            canvas.drawText("توقيع البائع / المحاسب", PAGE_WIDTH - margin - 20f, sigY + 14f, rightPaint(9f, pal.textMuted))
            canvas.drawLine(margin, sigY, margin + 160f, sigY, strokePaint(pal.border, 1f))
            canvas.drawText("توقيع المستلم / العميل", margin + 20f, sigY + 14f, leftPaint(9f, pal.textMuted))
        }

        drawFooter(canvas, settings, pal, pageNum)
        doc.finishPage(page)

        val suffix = if (monochrome) "BW" else "Color"
        val outFile = File(exportsDir(context), "Invoice_${invoice.invoiceNumber}_${suffix}_${Formatters.fileTimestamp()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    /**
     * Renders a multi-page or single-page Color PDF into one crisp shareable PNG image
     * for instant sharing on WhatsApp / Telegram.
     */
    fun renderPdfToShareablePng(context: Context, pdfFile: File, targetWidthPx: Int = 1400): File {
        val bitmaps = mutableListOf<Bitmap>()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                for (i in 0 until renderer.pageCount) {
                    renderer.openPage(i).use { p ->
                        val scale = targetWidthPx.toFloat() / p.width.toFloat().coerceAtLeast(1f)
                        val h = (p.height * scale).toInt().coerceAtLeast(100)
                        val bmp = Bitmap.createBitmap(targetWidthPx, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmaps.add(bmp)
                    }
                }
            }
        }
        val finalBmp = if (bitmaps.size == 1) {
            bitmaps.first()
        } else {
            val totalH = bitmaps.sumOf { it.height }
            Bitmap.createBitmap(targetWidthPx, totalH.coerceAtLeast(100), Bitmap.Config.ARGB_8888).also { combined ->
                val c = Canvas(combined)
                c.drawColor(Color.WHITE)
                var curY = 0f
                bitmaps.forEach { b ->
                    c.drawBitmap(b, 0f, curY, null)
                    curY += b.height
                    b.recycle()
                }
            }
        }

        val outFile = File(exportsDir(context), "${pdfFile.nameWithoutExtension}.png")
        FileOutputStream(outFile).use { fos ->
            finalBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        finalBmp.recycle()
        return outFile
    }

    fun exportTrialBalancePdf(
        context: Context,
        settings: CompanySettingsEntity,
        report: TrialBalanceReport,
        monochrome: Boolean = false
    ): File {
        val pal = palette(monochrome)
        val margin = settings.invoiceMarginPt.coerceIn(16, 44).toFloat()
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas

        var y = drawHeader(canvas, settings, pal, "ميزان المراجعة", "Trial Balance (${settings.baseCurrency})")

        fun drawTblHeader(c: Canvas, topY: Float): Float {
            c.drawRect(margin, topY, PAGE_WIDTH - margin, topY + 26f, fillPaint(pal.tableHeaderBg))
            if (monochrome) c.drawRect(margin, topY, PAGE_WIDTH - margin, topY + 26f, strokePaint(Color.BLACK, 1.2f))
            val hp = rightPaint(9.5f, pal.tableHeaderText, true)
            c.drawText("الرمز", PAGE_WIDTH - margin - 6f, topY + 17f, hp)
            c.drawText("اسم الحساب", PAGE_WIDTH - margin - 48f, topY + 17f, hp)
            c.drawText("حركة مدين", 325f, topY + 17f, hp)
            c.drawText("حركة دائن", 240f, topY + 17f, hp)
            c.drawText("رصيد مدين", 160f, topY + 17f, hp)
            c.drawText("رصيد دائن", margin + 78f, topY + 17f, hp)
            return topY + 26f
        }

        y = drawTblHeader(canvas, y)
        report.rows.forEachIndexed { idx, row ->
            if (y > PAGE_HEIGHT - 95f) {
                drawFooter(canvas, settings, pal, pageNum)
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                y = drawHeader(canvas, settings, pal, "ميزان المراجعة (تابع)", "Trial Balance")
                y = drawTblHeader(canvas, y)
            }
            if (idx % 2 == 1 && !monochrome) canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 22f, fillPaint(pal.lightBoxBg))
            canvas.drawLine(margin, y + 22f, PAGE_WIDTH - margin, y + 22f, strokePaint(pal.border, 0.5f))
            val rp = rightPaint(8.8f, pal.textDark)
            canvas.drawText(row.account.code, PAGE_WIDTH - margin - 6f, y + 15f, rp)
            canvas.drawText(row.account.nameAr.take(26), PAGE_WIDTH - margin - 48f, y + 15f, rp)
            canvas.drawText(Formatters.formatNumber(row.debitTurnover), 325f, y + 15f, rp)
            canvas.drawText(Formatters.formatNumber(row.creditTurnover), 240f, y + 15f, rp)
            canvas.drawText(Formatters.formatNumber(row.debitBalance), 160f, y + 15f, rp)
            canvas.drawText(Formatters.formatNumber(row.creditBalance), margin + 78f, y + 15f, rp)
            y += 22f
        }

        canvas.drawRect(margin, y + 4f, PAGE_WIDTH - margin, y + 30f, fillPaint(pal.tableHeaderBg))
        val bp = rightPaint(9f, pal.tableHeaderText, true)
        canvas.drawText("الإجمالي", PAGE_WIDTH - margin - 48f, y + 20f, bp)
        canvas.drawText(Formatters.formatNumber(report.totalDebitTurnover), 325f, y + 20f, bp)
        canvas.drawText(Formatters.formatNumber(report.totalCreditTurnover), 240f, y + 20f, bp)
        canvas.drawText(Formatters.formatNumber(report.totalDebitBalance), 160f, y + 20f, bp)
        canvas.drawText(Formatters.formatNumber(report.totalCreditBalance), margin + 78f, y + 20f, bp)

        val statusTxt = if (report.isBalanced) "حالة الميزان: متوازن تماماً ✓" else "تحذير: الميزان غير متوازن"
        canvas.drawText(statusTxt, PAGE_WIDTH - margin, y + 52f, rightPaint(11f, if (report.isBalanced) pal.profitColor else pal.lossColor, true))

        drawFooter(canvas, settings, pal, pageNum)
        doc.finishPage(page)

        val outFile = File(exportsDir(context), "TrialBalance_${Formatters.fileTimestamp()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun exportIncomeStatementPdf(
        context: Context,
        settings: CompanySettingsEntity,
        report: IncomeStatementReport,
        periodLabel: String,
        monochrome: Boolean = false
    ): File {
        val pal = palette(monochrome)
        val margin = settings.invoiceMarginPt.coerceIn(16, 44).toFloat()
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val canvas = page.canvas

        var y = drawHeader(canvas, settings, pal, "قائمة الدخل (الأرباح والخسائر)", "الفترة: $periodLabel")

        fun drawSection(title: String, items: List<AccountBalance>, totalLabel: String, totalVal: Double, highlightColor: Int) {
            canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 24f, fillPaint(pal.tableHeaderBg))
            if (monochrome) canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 24f, strokePaint(Color.BLACK, 1.1f))
            canvas.drawText(title, PAGE_WIDTH - margin - 10f, y + 16f, rightPaint(10.5f, pal.tableHeaderText, true))
            y += 28f
            items.forEach { item ->
                if (y < PAGE_HEIGHT - 120f) {
                    canvas.drawText("${item.account.code} - ${item.account.nameAr}", PAGE_WIDTH - margin - 10f, y + 14f, rightPaint(9.5f, pal.textDark))
                    canvas.drawText(Formatters.formatMoney(item.balance, settings.baseCurrency), margin + 10f, y + 14f, leftPaint(9.5f, pal.textDark))
                    canvas.drawLine(margin, y + 20f, PAGE_WIDTH - margin, y + 20f, strokePaint(pal.border, 0.5f))
                    y += 22f
                }
            }
            canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 24f, fillPaint(pal.lightBoxBg))
            canvas.drawText(totalLabel, PAGE_WIDTH - margin - 10f, y + 16f, rightPaint(10f, highlightColor, true))
            canvas.drawText(Formatters.formatMoney(totalVal, settings.baseCurrency), margin + 10f, y + 16f, leftPaint(10f, highlightColor, true))
            y += 34f
        }

        drawSection("أولاً: الإيرادات", report.revenueItems, "إجمالي الإيرادات", report.totalRevenue, pal.profitColor)
        drawSection("ثانياً: تكلفة البضاعة المباعة", report.cogsItems, "إجمالي تكلفة المبيعات", report.totalCogs, pal.primaryAccent)

        canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 28f, fillPaint(pal.lightBoxBg))
        canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 28f, strokePaint(pal.border, 1f))
        canvas.drawText("مجمل الربح (Gross Profit)", PAGE_WIDTH - margin - 10f, y + 18f, rightPaint(11f, pal.primaryAccent, true))
        canvas.drawText(Formatters.formatMoney(report.grossProfit, settings.baseCurrency), margin + 10f, y + 18f, leftPaint(11f, pal.primaryAccent, true))
        y += 38f

        drawSection("ثالثاً: المصاريف التشغيلية", report.expenseItems, "إجمالي المصاريف التشغيلية", report.totalOperatingExpenses, pal.lossColor)

        val netColor = if (report.netProfit >= 0) pal.profitColor else pal.lossColor
        canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 40f, fillPaint(pal.lightBoxBg))
        canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 40f, strokePaint(netColor, 1.5f))
        canvas.drawText("صافي الربح / الخسارة (هامش ${Formatters.formatNumber(report.profitMarginPercent)}%)", PAGE_WIDTH - margin - 12f, y + 25f, rightPaint(12f, netColor, true))
        canvas.drawText(Formatters.formatMoney(report.netProfit, settings.baseCurrency), margin + 12f, y + 25f, leftPaint(12f, netColor, true))

        drawFooter(canvas, settings, pal, 1)
        doc.finishPage(page)

        val outFile = File(exportsDir(context), "IncomeStatement_${Formatters.fileTimestamp()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun exportBalanceSheetPdf(
        context: Context,
        settings: CompanySettingsEntity,
        report: BalanceSheetReport,
        monochrome: Boolean = false
    ): File {
        val pal = palette(monochrome)
        val margin = settings.invoiceMarginPt.coerceIn(16, 44).toFloat()
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val canvas = page.canvas

        var y = drawHeader(canvas, settings, pal, "الميزانية العمومية (المركز المالي)", "Balance Sheet (${settings.baseCurrency})")

        fun drawGroup(title: String, items: List<AccountBalance>, extraLabel: String?, extraVal: Double?, totalLabel: String, totalVal: Double) {
            canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 24f, fillPaint(pal.tableHeaderBg))
            if (monochrome) canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 24f, strokePaint(Color.BLACK, 1.1f))
            canvas.drawText(title, PAGE_WIDTH - margin - 10f, y + 16f, rightPaint(10.5f, pal.tableHeaderText, true))
            y += 28f
            items.forEach { item ->
                if (y < PAGE_HEIGHT - 120f) {
                    canvas.drawText("${item.account.code} - ${item.account.nameAr}", PAGE_WIDTH - margin - 10f, y + 14f, rightPaint(9.5f, pal.textDark))
                    canvas.drawText(Formatters.formatMoney(item.balance, settings.baseCurrency), margin + 10f, y + 14f, leftPaint(9.5f, pal.textDark))
                    y += 20f
                }
            }
            if (extraLabel != null && extraVal != null) {
                canvas.drawText(extraLabel, PAGE_WIDTH - margin - 10f, y + 14f, rightPaint(9.5f, pal.primaryAccent, true))
                canvas.drawText(Formatters.formatMoney(extraVal, settings.baseCurrency), margin + 10f, y + 14f, leftPaint(9.5f, pal.primaryAccent, true))
                y += 22f
            }
            canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 24f, fillPaint(pal.lightBoxBg))
            canvas.drawText(totalLabel, PAGE_WIDTH - margin - 10f, y + 16f, rightPaint(10f, pal.primaryAccent, true))
            canvas.drawText(Formatters.formatMoney(totalVal, settings.baseCurrency), margin + 10f, y + 16f, leftPaint(10f, pal.primaryAccent, true))
            y += 32f
        }

        drawGroup("الأصول (Assets)", report.assets, null, null, "إجمالي الأصول", report.totalAssets)
        drawGroup("الالتزامات / الخصوم (Liabilities)", report.liabilities, null, null, "إجمالي الالتزامات", report.totalLiabilities)
        drawGroup("حقوق الملكية (Equity)", report.equity, "صافي ربح / خسارة الفترة الحالية", report.currentNetIncome, "إجمالي حقوق الملكية", report.totalEquityWithNetIncome)

        val eqSum = AccountingCalculator.round2(report.totalLiabilities + report.totalEquityWithNetIncome)
        val statusText = if (report.isBalanced) {
            "معادلة الميزانية متوازنة ✓ (${Formatters.formatMoney(eqSum, settings.baseCurrency)})"
        } else {
            "معادلة الميزانية غير متوازنة"
        }
        canvas.drawText(statusText, PAGE_WIDTH - margin, y + 14f, rightPaint(10f, if (report.isBalanced) pal.profitColor else pal.lossColor, true))

        drawFooter(canvas, settings, pal, 1)
        doc.finishPage(page)

        val outFile = File(exportsDir(context), "BalanceSheet_${Formatters.fileTimestamp()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun exportContactStatementPdf(
        context: Context,
        settings: CompanySettingsEntity,
        contact: ContactEntity,
        rows: List<ContactStatementRow>,
        monochrome: Boolean = false
    ): File {
        val pal = palette(monochrome)
        val margin = settings.invoiceMarginPt.coerceIn(16, 44).toFloat()
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas

        var y = drawHeader(canvas, settings, pal, "كشف حساب ${ContactType.labelAr(contact.type)}", "${contact.name} | ${contact.phone}")

        fun drawHdr(c: Canvas, topY: Float): Float {
            c.drawRect(margin, topY, PAGE_WIDTH - margin, topY + 24f, fillPaint(pal.tableHeaderBg))
            if (monochrome) c.drawRect(margin, topY, PAGE_WIDTH - margin, topY + 24f, strokePaint(Color.BLACK, 1.1f))
            val hp = rightPaint(9f, pal.tableHeaderText, true)
            c.drawText("التاريخ", PAGE_WIDTH - margin - 6f, topY + 16f, hp)
            c.drawText("المرجع والبيان", PAGE_WIDTH - margin - 75f, topY + 16f, hp)
            c.drawText("مدين", 245f, topY + 16f, hp)
            c.drawText("دائن", 165f, topY + 16f, hp)
            c.drawText("الرصيد", margin + 75f, topY + 16f, hp)
            return topY + 24f
        }

        y = drawHdr(canvas, y)
        rows.forEachIndexed { idx, row ->
            if (y > PAGE_HEIGHT - 90f) {
                drawFooter(canvas, settings, pal, pageNum)
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                y = drawHeader(canvas, settings, pal, "كشف حساب (تابع)", contact.name)
                y = drawHdr(canvas, y)
            }
            if (idx % 2 == 1 && !monochrome) canvas.drawRect(margin, y, PAGE_WIDTH - margin, y + 22f, fillPaint(pal.lightBoxBg))
            canvas.drawLine(margin, y + 22f, PAGE_WIDTH - margin, y + 22f, strokePaint(pal.border, 0.5f))
            val rp = rightPaint(8.8f, pal.textDark)
            canvas.drawText(Formatters.formatDate(row.dateMillis), PAGE_WIDTH - margin - 6f, y + 15f, rp)
            val label = "${row.referenceNumber} - ${row.description}".take(34)
            canvas.drawText(label, PAGE_WIDTH - margin - 75f, y + 15f, rp)
            canvas.drawText(if (row.debit > 0) Formatters.formatNumber(row.debit) else "-", 245f, y + 15f, rp)
            canvas.drawText(if (row.credit > 0) Formatters.formatNumber(row.credit) else "-", 165f, y + 15f, rp)
            canvas.drawText(Formatters.formatNumber(row.runningBalance), margin + 75f, y + 15f, rightPaint(8.8f, pal.primaryAccent, true))
            y += 22f
        }

        val finalBal = rows.lastOrNull()?.runningBalance ?: contact.balanceBase
        canvas.drawRect(margin, y + 12f, PAGE_WIDTH - margin, y + 42f, fillPaint(pal.lightBoxBg))
        canvas.drawRect(margin, y + 12f, PAGE_WIDTH - margin, y + 42f, strokePaint(pal.border, 1.2f))
        canvas.drawText("الرصيد النهائي المستحق:", PAGE_WIDTH - margin - 12f, y + 31f, rightPaint(11f, pal.primaryAccent, true))
        canvas.drawText(Formatters.formatMoney(finalBal, settings.baseCurrency), margin + 12f, y + 31f, leftPaint(11f, if (finalBal > 0) pal.lossColor else pal.profitColor, true))

        drawFooter(canvas, settings, pal, pageNum)
        doc.finishPage(page)

        val safeName = contact.name.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(24)
        val outFile = File(exportsDir(context), "Statement_${safeName}_${Formatters.fileTimestamp()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }
}
