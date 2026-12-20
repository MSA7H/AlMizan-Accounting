package com.almizan.accounting.util

import android.content.Context
import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.*
import java.io.File

/**
 * UTF-8 with BOM CSV exporter so Excel opens Arabic columns cleanly without encoding issues.
 */
object CsvExporter {

    private const val UTF8_BOM = "\uFEFF"

    private fun exportsDir(context: Context): File = File(context.cacheDir, "exports").apply { mkdirs() }

    private fun esc(value: String): String {
        val cleaned = value.replace("\"", "\"\"")
        return "\"$cleaned\""
    }

    private fun writeCsv(context: Context, fileName: String, header: List<String>, rows: List<List<String>>): File {
        val sb = StringBuilder(UTF8_BOM)
        sb.appendLine(header.joinToString(",") { esc(it) })
        rows.forEach { r -> sb.appendLine(r.joinToString(",") { esc(it) }) }
        val file = File(exportsDir(context), fileName)
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }

    fun exportTrialBalanceCsv(context: Context, report: TrialBalanceReport): File {
        val header = listOf("رمز الحساب", "اسم الحساب", "النوع", "حركة مدين", "حركة دائن", "رصيد مدين", "رصيد دائن")
        val rows = report.rows.map { r ->
            listOf(
                r.account.code,
                r.account.nameAr,
                AccountType.labelAr(r.account.type),
                r.debitTurnover.toString(),
                r.creditTurnover.toString(),
                r.debitBalance.toString(),
                r.creditBalance.toString()
            )
        } + listOf(
            listOf(
                "",
                "الإجمالي",
                "",
                report.totalDebitTurnover.toString(),
                report.totalCreditTurnover.toString(),
                report.totalDebitBalance.toString(),
                report.totalCreditBalance.toString()
            )
        )
        return writeCsv(context, "TrialBalance_${Formatters.fileTimestamp()}.csv", header, rows)
    }

    fun exportIncomeStatementCsv(context: Context, report: IncomeStatementReport): File {
        val header = listOf("القسم", "رمز الحساب", "اسم الحساب", "المبلغ")
        val rows = mutableListOf<List<String>>()
        report.revenueItems.forEach { rows.add(listOf("الإيرادات", it.account.code, it.account.nameAr, it.balance.toString())) }
        rows.add(listOf("ملخص", "", "إجمالي الإيرادات", report.totalRevenue.toString()))
        report.cogsItems.forEach { rows.add(listOf("تكلفة المبيعات", it.account.code, it.account.nameAr, it.balance.toString())) }
        rows.add(listOf("ملخص", "", "مجمل الربح", report.grossProfit.toString()))
        report.expenseItems.forEach { rows.add(listOf("مصاريف تشغيلية", it.account.code, it.account.nameAr, it.balance.toString())) }
        rows.add(listOf("ملخص", "", "إجمالي المصاريف التشغيلية", report.totalOperatingExpenses.toString()))
        rows.add(listOf("ملخص", "", "صافي الربح / الخسارة", report.netProfit.toString()))
        return writeCsv(context, "IncomeStatement_${Formatters.fileTimestamp()}.csv", header, rows)
    }

    fun exportBalanceSheetCsv(context: Context, report: BalanceSheetReport): File {
        val header = listOf("القسم", "رمز الحساب", "اسم الحساب", "الرصيد")
        val rows = mutableListOf<List<String>>()
        report.assets.forEach { rows.add(listOf("الأصول", it.account.code, it.account.nameAr, it.balance.toString())) }
        rows.add(listOf("ملخص", "", "إجمالي الأصول", report.totalAssets.toString()))
        report.liabilities.forEach { rows.add(listOf("الالتزامات", it.account.code, it.account.nameAr, it.balance.toString())) }
        rows.add(listOf("ملخص", "", "إجمالي الالتزامات", report.totalLiabilities.toString()))
        report.equity.forEach { rows.add(listOf("حقوق الملكية", it.account.code, it.account.nameAr, it.balance.toString())) }
        rows.add(listOf("حقوق الملكية", "", "صافي ربح الفترة الحالية", report.currentNetIncome.toString()))
        rows.add(listOf("ملخص", "", "إجمالي حقوق الملكية", report.totalEquityWithNetIncome.toString()))
        return writeCsv(context, "BalanceSheet_${Formatters.fileTimestamp()}.csv", header, rows)
    }

    fun exportInvoicesCsv(context: Context, invoices: List<InvoiceEntity>): File {
        val header = listOf("رقم الفاتورة", "النوع", "الجهة", "التاريخ", "العملة", "الإجمالي", "المدفوع", "المتبقي", "الحالة")
        val rows = invoices.map { inv ->
            listOf(
                inv.invoiceNumber,
                InvoiceType.labelAr(inv.type),
                inv.contactName,
                Formatters.formatDate(inv.dateMillis),
                inv.currency,
                inv.totalAmount.toString(),
                inv.paidAmount.toString(),
                inv.remainingAmount.toString(),
                InvoiceStatus.labelAr(inv.status)
            )
        }
        return writeCsv(context, "Invoices_${Formatters.fileTimestamp()}.csv", header, rows)
    }

    fun exportContactStatementCsv(context: Context, contact: ContactEntity, rows: List<ContactStatementRow>): File {
        val header = listOf("التاريخ", "المرجع", "النوع", "البيان", "مدين", "دائن", "الرصيد")
        val data = rows.map { r ->
            listOf(
                Formatters.formatDate(r.dateMillis),
                r.referenceNumber,
                r.typeLabel,
                r.description,
                r.debit.toString(),
                r.credit.toString(),
                r.runningBalance.toString()
            )
        }
        return writeCsv(context, "Statement_${contact.id}_${Formatters.fileTimestamp()}.csv", header, data)
    }
}
