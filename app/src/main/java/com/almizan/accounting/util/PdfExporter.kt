package com.almizan.accounting.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.*
import java.io.File
import java.io.FileOutputStream

/**
 * Native Android RTL Arabic PDF generator for invoices, account statements, and financial reports.
 */
object PdfExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 32f

    private val primaryColor = Color.parseColor("#0B4F4A")
    private val accentColor = Color.parseColor("#D97706")
    private val lightBgColor = Color.parseColor("#F1F5F9")
    private val borderColor = Color.parseColor("#CBD5E1")
    private val textDark = Color.parseColor("#0F172A")
    private val textMuted = Color.parseColor("#475569")
    private val profitGreen = Color.parseColor("#047857")
    private val lossRed = Color.parseColor("#B91C1C")

    private fun exportsDir(context: Context): File {
        return File(context.cacheDir, "exports").apply { mkdirs() }
    }

    private fun rightPaint(size: Float, color: Int = textDark, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun leftPaint(size: Float, color: Int = textDark, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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

    private fun drawHeader(
        canvas: Canvas,
        settings: CompanySettingsEntity,
        documentTitle: String,
        subtitle: String
    ): Float {
        val qrBmp = if (settings.showQrOnInvoices && settings.qrChannelUrl.isNotBlank()) {
            QrCodeGenerator.generateQrBitmap(settings.qrChannelUrl, 160)
        } else null

        val bannerH = if (qrBmp != null) 106f else 92f
        // Top Emerald Banner
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), bannerH, fillPaint(primaryColor))
        canvas.drawRect(0f, bannerH, PAGE_WIDTH.toFloat(), bannerH + 4f, fillPaint(accentColor))

        // Company Info (Right side - RTL)
        canvas.drawText(settings.companyName, PAGE_WIDTH - MARGIN, 34f, rightPaint(17f, Color.WHITE, true))
        canvas.drawText(settings.businessActivity, PAGE_WIDTH - MARGIN, 54f, rightPaint(10f, Color.parseColor("#CCFBF1")))
        val contactLine = listOf(settings.address, settings.phone).filter { it.isNotBlank() }.joinToString(" | ")
        canvas.drawText(contactLine, PAGE_WIDTH - MARGIN, 74f, rightPaint(9.5f, Color.parseColor("#E2E8F0")))

        val titleX = if (qrBmp != null) MARGIN + 84f else MARGIN
        if (qrBmp != null) {
            // Crisp White QR Card at Top-Left of Header Banner
            val boxLeft = MARGIN
            val boxTop = 10f
            val boxSize = 72f
            canvas.drawRoundRect(
                android.graphics.RectF(boxLeft, boxTop, boxLeft + boxSize, boxTop + boxSize),
                6f,
                6f,
                fillPaint(Color.WHITE)
            )
            val dst = android.graphics.RectF(boxLeft + 4f, boxTop + 4f, boxLeft + boxSize - 4f, boxTop + boxSize - 4f)
            canvas.drawBitmap(qrBmp, null, dst, null)
            val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 7.8f
                color = Color.parseColor("#FDE68A")
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val qrLabel = settings.qrChannelLabel.ifBlank { "قناة التلغرام" }.take(16)
            canvas.drawText(qrLabel, boxLeft + boxSize / 2f, boxTop + boxSize + 13f, lblPaint)
            qrBmp.recycle()
        }

        // Document Title (Left side beside QR)
        canvas.drawText(documentTitle, titleX, 38f, leftPaint(14.5f, Color.parseColor("#FDE68A"), true))
        canvas.drawText(subtitle, titleX, 58f, leftPaint(9.5f, Color.WHITE))
        canvas.drawText("تاريخ الطباعة: ${Formatters.formatDate(System.currentTimeMillis())}", titleX, 76f, leftPaint(8.5f, Color.parseColor("#CBD5E1")))

        return bannerH + 22f
    }

    private fun drawFooter(canvas: Canvas, settings: CompanySettingsEntity, pageNum: Int) {
        val y = PAGE_HEIGHT - 26f
        canvas.drawLine(MARGIN, y - 14f, PAGE_WIDTH - MARGIN, y - 14f, strokePaint(borderColor))
        canvas.drawText(settings.invoiceFooter, PAGE_WIDTH - MARGIN, y, rightPaint(8.5f, textMuted))
        canvas.drawText("صفحة $pageNum | نظام الميزان للمحاسبة", MARGIN, y, leftPaint(8.5f, textMuted))
    }

    fun exportInvoicePdf(
        context: Context,
        settings: CompanySettingsEntity,
        invoice: InvoiceEntity,
        items: List<InvoiceItemEntity>
    ): File {
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas

        val typeSubtitle = if (invoice.type == InvoiceType.SALE) {
            "رقم الفاتورة: ${invoice.invoiceNumber} (${PriceTier.labelAr(invoice.priceTier)})"
        } else {
            "رقم الفاتورة: ${invoice.invoiceNumber}"
        }
        var y = drawHeader(
            canvas,
            settings,
            InvoiceType.labelAr(invoice.type),
            typeSubtitle
        )

        // Invoice Info Box
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 70f, fillPaint(lightBgColor))
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 70f, strokePaint(borderColor))

        val rightX = PAGE_WIDTH - MARGIN - 12f
        val leftX = MARGIN + 12f
        val partyLabel = if (invoice.type == InvoiceType.SALE) "العميل" else "المورد / المستورد"
        canvas.drawText("$partyLabel: ${invoice.contactName}", rightX, y + 22f, rightPaint(11f, textDark, true))
        canvas.drawText("تاريخ الفاتورة: ${Formatters.formatDate(invoice.dateMillis)}", rightX, y + 42f, rightPaint(10f, textMuted))
        if (invoice.dueDateMillis != null) {
            canvas.drawText("تاريخ الاستحقاق: ${Formatters.formatDate(invoice.dueDateMillis)}", rightX, y + 60f, rightPaint(10f, textMuted))
        }

        canvas.drawText("الحالة: ${InvoiceStatus.labelAr(invoice.status)}", leftX, y + 22f, leftPaint(11f, primaryColor, true))
        canvas.drawText("العملة: ${Formatters.currencyLabelAr(invoice.currency)}", leftX, y + 42f, leftPaint(10f, textMuted))
        if (!invoice.currency.equals(settings.baseCurrency, ignoreCase = true)) {
            canvas.drawText("سعر الصرف: ${Formatters.formatNumber(invoice.exchangeRate)}", leftX, y + 60f, leftPaint(9.5f, textMuted))
        }

        y += 88f

        // Table Header (RTL columns right-to-left: #, Product, Qty, Unit Price, Line Total)
        fun drawItemsHeader(c: Canvas, topY: Float): Float {
            c.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + 26f, fillPaint(primaryColor))
            val hp = rightPaint(10f, Color.WHITE, true)
            c.drawText("#", PAGE_WIDTH - MARGIN - 8f, topY + 17f, hp)
            c.drawText("الصنف / البيان", PAGE_WIDTH - MARGIN - 34f, topY + 17f, hp)
            c.drawText("الكمية", 275f, topY + 17f, hp)
            c.drawText("سعر الوحدة", 195f, topY + 17f, hp)
            c.drawText("الإجمالي", MARGIN + 95f, topY + 17f, hp)
            return topY + 26f
        }

        y = drawItemsHeader(canvas, y)

        items.forEachIndexed { idx, item ->
            if (y > PAGE_HEIGHT - 160f) {
                drawFooter(canvas, settings, pageNum)
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                y = drawHeader(canvas, settings, InvoiceType.labelAr(invoice.type), "رقم الفاتورة: ${invoice.invoiceNumber} (تابع)")
                y = drawItemsHeader(canvas, y)
            }

            if (idx % 2 == 1) {
                canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 24f, fillPaint(Color.parseColor("#F8FAFC")))
            }
            canvas.drawLine(MARGIN, y + 24f, PAGE_WIDTH - MARGIN, y + 24f, strokePaint(borderColor, 0.5f))

            val rp = rightPaint(9.5f, textDark)
            canvas.drawText("${idx + 1}", PAGE_WIDTH - MARGIN - 8f, y + 16f, rp)
            val nameTrunc = if (item.productName.length > 36) item.productName.take(34) + ".." else item.productName
            canvas.drawText(nameTrunc, PAGE_WIDTH - MARGIN - 34f, y + 16f, rp)
            canvas.drawText("${Formatters.formatNumber(item.quantity)} ${item.unit}", 275f, y + 16f, rp)
            canvas.drawText(Formatters.formatMoney(item.unitPrice, invoice.currency), 195f, y + 16f, rp)
            canvas.drawText(Formatters.formatMoney(item.lineTotal, invoice.currency), MARGIN + 95f, y + 16f, rightPaint(9.5f, textDark, true))
            y += 24f
        }

        y += 18f
        if (y > PAGE_HEIGHT - 170f) {
            drawFooter(canvas, settings, pageNum)
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            canvas = page.canvas
            y = 50f
        }

        // Totals Summary Card (Left aligned)
        val boxLeft = MARGIN
        val boxRight = MARGIN + 260f
        val boxHeight = 122f
        canvas.drawRect(boxLeft, y, boxRight, y + boxHeight, fillPaint(lightBgColor))
        canvas.drawRect(boxLeft, y, boxRight, y + boxHeight, strokePaint(primaryColor, 1.2f))

        fun drawSummaryLine(label: String, value: String, rowY: Float, color: Int = textDark, bold: Boolean = false) {
            canvas.drawText(label, boxRight - 10f, rowY, rightPaint(10f, textMuted, bold))
            canvas.drawText(value, boxLeft + 10f, rowY, leftPaint(10.5f, color, bold))
        }

        drawSummaryLine("المجموع الفرعي:", Formatters.formatMoney(invoice.subtotal, invoice.currency), y + 20f)
        drawSummaryLine("الخصم:", Formatters.formatMoney(invoice.discountAmount, invoice.currency), y + 38f)
        drawSummaryLine("الضريبة (${Formatters.formatNumber(invoice.taxRate)}%):", Formatters.formatMoney(invoice.taxAmount, invoice.currency), y + 56f)
        canvas.drawLine(boxLeft + 8f, y + 64f, boxRight - 8f, y + 64f, strokePaint(borderColor))
        drawSummaryLine("الصافي الإجمالي:", Formatters.formatMoney(invoice.totalAmount, invoice.currency), y + 81f, primaryColor, true)
        drawSummaryLine("المدفوع:", Formatters.formatMoney(invoice.paidAmount, invoice.currency), y + 99f, profitGreen, true)
        drawSummaryLine("المتبقي:", Formatters.formatMoney(invoice.remainingAmount, invoice.currency), y + 116f, if (invoice.remainingAmount > 0.01) lossRed else profitGreen, true)

        if (invoice.notes.isNotBlank()) {
            canvas.drawText("ملاحظات:", PAGE_WIDTH - MARGIN, y + 18f, rightPaint(10f, primaryColor, true))
            canvas.drawText(invoice.notes.take(65), PAGE_WIDTH - MARGIN, y + 36f, rightPaint(9.5f, textMuted))
        }

        drawFooter(canvas, settings, pageNum)
        doc.finishPage(page)

        val outFile = File(exportsDir(context), "Invoice_${invoice.invoiceNumber}_${Formatters.fileTimestamp()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun exportTrialBalancePdf(
        context: Context,
        settings: CompanySettingsEntity,
        report: TrialBalanceReport
    ): File {
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas

        var y = drawHeader(canvas, settings, "ميزان المراجعة", "Trial Balance (${settings.baseCurrency})")

        fun drawTblHeader(c: Canvas, topY: Float): Float {
            c.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + 26f, fillPaint(primaryColor))
            val hp = rightPaint(9.5f, Color.WHITE, true)
            c.drawText("الرمز", PAGE_WIDTH - MARGIN - 6f, topY + 17f, hp)
            c.drawText("اسم الحساب", PAGE_WIDTH - MARGIN - 48f, topY + 17f, hp)
            c.drawText("حركة مدين", 325f, topY + 17f, hp)
            c.drawText("حركة دائن", 240f, topY + 17f, hp)
            c.drawText("رصيد مدين", 160f, topY + 17f, hp)
            c.drawText("رصيد دائن", MARGIN + 78f, topY + 17f, hp)
            return topY + 26f
        }

        y = drawTblHeader(canvas, y)
        report.rows.forEachIndexed { idx, row ->
            if (y > PAGE_HEIGHT - 95f) {
                drawFooter(canvas, settings, pageNum)
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                y = drawHeader(canvas, settings, "ميزان المراجعة (تابع)", "Trial Balance")
                y = drawTblHeader(canvas, y)
            }
            if (idx % 2 == 1) canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 22f, fillPaint(lightBgColor))
            val rp = rightPaint(8.8f, textDark)
            canvas.drawText(row.account.code, PAGE_WIDTH - MARGIN - 6f, y + 15f, rp)
            canvas.drawText(row.account.nameAr.take(26), PAGE_WIDTH - MARGIN - 48f, y + 15f, rp)
            canvas.drawText(Formatters.formatNumber(row.debitTurnover), 325f, y + 15f, rp)
            canvas.drawText(Formatters.formatNumber(row.creditTurnover), 240f, y + 15f, rp)
            canvas.drawText(Formatters.formatNumber(row.debitBalance), 160f, y + 15f, rp)
            canvas.drawText(Formatters.formatNumber(row.creditBalance), MARGIN + 78f, y + 15f, rp)
            y += 22f
        }

        // Totals Row
        canvas.drawRect(MARGIN, y + 4f, PAGE_WIDTH - MARGIN, y + 30f, fillPaint(Color.parseColor("#E2E8F0")))
        val bp = rightPaint(9f, primaryColor, true)
        canvas.drawText("الإجمالي", PAGE_WIDTH - MARGIN - 48f, y + 20f, bp)
        canvas.drawText(Formatters.formatNumber(report.totalDebitTurnover), 325f, y + 20f, bp)
        canvas.drawText(Formatters.formatNumber(report.totalCreditTurnover), 240f, y + 20f, bp)
        canvas.drawText(Formatters.formatNumber(report.totalDebitBalance), 160f, y + 20f, bp)
        canvas.drawText(Formatters.formatNumber(report.totalCreditBalance), MARGIN + 78f, y + 20f, bp)

        val statusTxt = if (report.isBalanced) "حالة الميزان: متوازن تماماً ✓" else "تحذير: الميزان غير متوازن"
        canvas.drawText(statusTxt, PAGE_WIDTH - MARGIN, y + 52f, rightPaint(11f, if (report.isBalanced) profitGreen else lossRed, true))

        drawFooter(canvas, settings, pageNum)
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
        periodLabel: String
    ): File {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val canvas = page.canvas

        var y = drawHeader(canvas, settings, "قائمة الدخل (الأرباح والخسائر)", "الفترة: $periodLabel")

        fun drawSection(title: String, items: List<AccountBalance>, totalLabel: String, totalVal: Double, highlightColor: Int) {
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 24f, fillPaint(primaryColor))
            canvas.drawText(title, PAGE_WIDTH - MARGIN - 10f, y + 16f, rightPaint(10.5f, Color.WHITE, true))
            y += 28f
            items.forEach { item ->
                if (y < PAGE_HEIGHT - 120f) {
                    canvas.drawText("${item.account.code} - ${item.account.nameAr}", PAGE_WIDTH - MARGIN - 10f, y + 14f, rightPaint(9.5f, textDark))
                    canvas.drawText(Formatters.formatMoney(item.balance, settings.baseCurrency), MARGIN + 10f, y + 14f, leftPaint(9.5f, textDark))
                    canvas.drawLine(MARGIN, y + 20f, PAGE_WIDTH - MARGIN, y + 20f, strokePaint(borderColor, 0.5f))
                    y += 22f
                }
            }
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 24f, fillPaint(lightBgColor))
            canvas.drawText(totalLabel, PAGE_WIDTH - MARGIN - 10f, y + 16f, rightPaint(10f, highlightColor, true))
            canvas.drawText(Formatters.formatMoney(totalVal, settings.baseCurrency), MARGIN + 10f, y + 16f, leftPaint(10f, highlightColor, true))
            y += 34f
        }

        drawSection("أولاً: الإيرادات", report.revenueItems, "إجمالي الإيرادات", report.totalRevenue, profitGreen)
        drawSection("ثانياً: تكلفة البضاعة المباعة", report.cogsItems, "إجمالي تكلفة المبيعات", report.totalCogs, accentColor)

        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 28f, fillPaint(Color.parseColor("#ECFDF5")))
        canvas.drawText("مجمل الربح (Gross Profit)", PAGE_WIDTH - MARGIN - 10f, y + 18f, rightPaint(11f, primaryColor, true))
        canvas.drawText(Formatters.formatMoney(report.grossProfit, settings.baseCurrency), MARGIN + 10f, y + 18f, leftPaint(11f, primaryColor, true))
        y += 38f

        drawSection("ثالثاً: المصاريف التشغيلية", report.expenseItems, "إجمالي المصاريف التشغيلية", report.totalOperatingExpenses, lossRed)

        val netColor = if (report.netProfit >= 0) profitGreen else lossRed
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 40f, fillPaint(if (report.netProfit >= 0) Color.parseColor("#DCFCE7") else Color.parseColor("#FEE2E2")))
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 40f, strokePaint(netColor, 1.5f))
        canvas.drawText("صافي الربح / الخسارة (هامش ${Formatters.formatNumber(report.profitMarginPercent)}%)", PAGE_WIDTH - MARGIN - 12f, y + 25f, rightPaint(12f, netColor, true))
        canvas.drawText(Formatters.formatMoney(report.netProfit, settings.baseCurrency), MARGIN + 12f, y + 25f, leftPaint(12f, netColor, true))

        drawFooter(canvas, settings, 1)
        doc.finishPage(page)

        val outFile = File(exportsDir(context), "IncomeStatement_${Formatters.fileTimestamp()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun exportBalanceSheetPdf(
        context: Context,
        settings: CompanySettingsEntity,
        report: BalanceSheetReport
    ): File {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
        val canvas = page.canvas

        var y = drawHeader(canvas, settings, "الميزانية العمومية (قائمة المركز المالي)", "Balance Sheet (${settings.baseCurrency})")

        fun drawGroup(title: String, items: List<AccountBalance>, extraLabel: String?, extraVal: Double?, totalLabel: String, totalVal: Double) {
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 24f, fillPaint(primaryColor))
            canvas.drawText(title, PAGE_WIDTH - MARGIN - 10f, y + 16f, rightPaint(10.5f, Color.WHITE, true))
            y += 28f
            items.forEach { item ->
                if (y < PAGE_HEIGHT - 120f) {
                    canvas.drawText("${item.account.code} - ${item.account.nameAr}", PAGE_WIDTH - MARGIN - 10f, y + 14f, rightPaint(9.5f, textDark))
                    canvas.drawText(Formatters.formatMoney(item.balance, settings.baseCurrency), MARGIN + 10f, y + 14f, leftPaint(9.5f, textDark))
                    y += 20f
                }
            }
            if (extraLabel != null && extraVal != null) {
                canvas.drawText(extraLabel, PAGE_WIDTH - MARGIN - 10f, y + 14f, rightPaint(9.5f, primaryColor, true))
                canvas.drawText(Formatters.formatMoney(extraVal, settings.baseCurrency), MARGIN + 10f, y + 14f, leftPaint(9.5f, primaryColor, true))
                y += 22f
            }
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 24f, fillPaint(lightBgColor))
            canvas.drawText(totalLabel, PAGE_WIDTH - MARGIN - 10f, y + 16f, rightPaint(10f, primaryColor, true))
            canvas.drawText(Formatters.formatMoney(totalVal, settings.baseCurrency), MARGIN + 10f, y + 16f, leftPaint(10f, primaryColor, true))
            y += 32f
        }

        drawGroup("الأصول (Assets)", report.assets, null, null, "إجمالي الأصول", report.totalAssets)
        drawGroup("الالتزامات / الخصوم (Liabilities)", report.liabilities, null, null, "إجمالي الالتزامات", report.totalLiabilities)
        drawGroup("حقوق الملكية (Equity)", report.equity, "صافي ربح / خسارة الفترة الحالية", report.currentNetIncome, "إجمالي حقوق الملكية", report.totalEquityWithNetIncome)

        val eqSum = AccountingCalculator.round2(report.totalLiabilities + report.totalEquityWithNetIncome)
        val statusText = if (report.isBalanced) {
            "معادلة الميزانية متوازنة ✓ (الأصول = الالتزامات + حقوق الملكية = ${Formatters.formatMoney(eqSum, settings.baseCurrency)})"
        } else {
            "معادلة الميزانية غير متوازنة"
        }
        canvas.drawText(statusText, PAGE_WIDTH - MARGIN, y + 14f, rightPaint(10f, if (report.isBalanced) profitGreen else lossRed, true))

        drawFooter(canvas, settings, 1)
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
        rows: List<ContactStatementRow>
    ): File {
        val doc = PdfDocument()
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        var canvas = page.canvas

        var y = drawHeader(
            canvas,
            settings,
            "كشف حساب ${ContactType.labelAr(contact.type)}",
            "${contact.name} | ${contact.phone}"
        )

        fun drawHdr(c: Canvas, topY: Float): Float {
            c.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + 24f, fillPaint(primaryColor))
            val hp = rightPaint(9f, Color.WHITE, true)
            c.drawText("التاريخ", PAGE_WIDTH - MARGIN - 6f, topY + 16f, hp)
            c.drawText("المرجع والبيان", PAGE_WIDTH - MARGIN - 75f, topY + 16f, hp)
            c.drawText("مدين", 245f, topY + 16f, hp)
            c.drawText("دائن", 165f, topY + 16f, hp)
            c.drawText("الرصيد", MARGIN + 75f, topY + 16f, hp)
            return topY + 24f
        }

        y = drawHdr(canvas, y)
        rows.forEachIndexed { idx, row ->
            if (y > PAGE_HEIGHT - 90f) {
                drawFooter(canvas, settings, pageNum)
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                y = drawHeader(canvas, settings, "كشف حساب (تابع)", contact.name)
                y = drawHdr(canvas, y)
            }
            if (idx % 2 == 1) canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 22f, fillPaint(lightBgColor))
            val rp = rightPaint(8.8f, textDark)
            canvas.drawText(Formatters.formatDate(row.dateMillis), PAGE_WIDTH - MARGIN - 6f, y + 15f, rp)
            val label = "${row.referenceNumber} - ${row.description}".take(34)
            canvas.drawText(label, PAGE_WIDTH - MARGIN - 75f, y + 15f, rp)
            canvas.drawText(if (row.debit > 0) Formatters.formatNumber(row.debit) else "-", 245f, y + 15f, rp)
            canvas.drawText(if (row.credit > 0) Formatters.formatNumber(row.credit) else "-", 165f, y + 15f, rp)
            canvas.drawText(Formatters.formatNumber(row.runningBalance), MARGIN + 75f, y + 15f, rightPaint(8.8f, primaryColor, true))
            y += 22f
        }

        val finalBal = rows.lastOrNull()?.runningBalance ?: contact.balanceBase
        canvas.drawRect(MARGIN, y + 12f, PAGE_WIDTH - MARGIN, y + 42f, fillPaint(lightBgColor))
        canvas.drawText("الرصيد النهائي المستحق:", PAGE_WIDTH - MARGIN - 12f, y + 31f, rightPaint(11f, primaryColor, true))
        canvas.drawText(Formatters.formatMoney(finalBal, settings.baseCurrency), MARGIN + 12f, y + 31f, leftPaint(11f, if (finalBal > 0) lossRed else profitGreen, true))

        drawFooter(canvas, settings, pageNum)
        doc.finishPage(page)

        val safeName = contact.name.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(24)
        val outFile = File(exportsDir(context), "Statement_${safeName}_${Formatters.fileTimestamp()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }
}
