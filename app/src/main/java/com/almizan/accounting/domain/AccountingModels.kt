package com.almizan.accounting.domain

import com.almizan.accounting.data.local.entity.*

data class AccountBalance(
    val account: AccountEntity,
    val totalDebit: Double,
    val totalCredit: Double,
    val balance: Double // Positive in normal direction
)

data class TrialBalanceRow(
    val account: AccountEntity,
    val debitTurnover: Double,
    val creditTurnover: Double,
    val debitBalance: Double,
    val creditBalance: Double
)

data class TrialBalanceReport(
    val rows: List<TrialBalanceRow>,
    val totalDebitTurnover: Double,
    val totalCreditTurnover: Double,
    val totalDebitBalance: Double,
    val totalCreditBalance: Double,
    val isBalanced: Boolean
)

data class IncomeStatementReport(
    val fromMillis: Long?,
    val toMillis: Long?,
    val revenueItems: List<AccountBalance>,
    val cogsItems: List<AccountBalance>,
    val expenseItems: List<AccountBalance>,
    val totalRevenue: Double,
    val totalCogs: Double,
    val grossProfit: Double,
    val totalOperatingExpenses: Double,
    val netProfit: Double,
    val profitMarginPercent: Double
)

data class BalanceSheetReport(
    val asOfMillis: Long?,
    val assets: List<AccountBalance>,
    val liabilities: List<AccountBalance>,
    val equity: List<AccountBalance>,
    val currentNetIncome: Double,
    val totalAssets: Double,
    val totalLiabilities: Double,
    val totalEquityWithNetIncome: Double,
    val isBalanced: Boolean
)

data class LedgerRow(
    val entryId: Long,
    val entryNumber: String,
    val dateMillis: Long,
    val description: String,
    val memo: String,
    val debit: Double,
    val credit: Double,
    val runningBalance: Double
)

data class ContactStatementRow(
    val dateMillis: Long,
    val referenceNumber: String,
    val typeLabel: String,
    val description: String,
    val debit: Double,   // Increases debt owed
    val credit: Double,  // Decreases debt owed
    val runningBalance: Double
)

data class MonthlyChartPoint(
    val label: String,
    val revenue: Double,
    val expenses: Double
)

data class ExpenseSlice(
    val name: String,
    val amount: Double
)

data class InvoiceDraftItem(
    val productId: Long? = null,
    val productName: String,
    val unit: String = "قطعة",
    val quantity: Double,
    val unitPrice: Double,          // In invoice currency (per base unit)
    val costPriceBase: Double,      // Product purchase cost in base currency
    val quantityDisplay: String = "" // نص الكمية المختلطة (مثال: 1 درزن و 4 قطعة)
)

data class InvoiceCalculation(
    val subtotal: Double,
    val discountAmount: Double,
    val taxableAmount: Double,
    val taxAmount: Double,
    val totalAmount: Double,
    val paidAmount: Double,
    val remainingAmount: Double,
    val totalBaseAmount: Double,
    val paidBaseAmount: Double,
    val remainingBaseAmount: Double,
    val status: String
)

data class JournalLineDraft(
    val accountId: Long,
    val debit: Double = 0.0,
    val credit: Double = 0.0,
    val foreignAmount: Double = 0.0,
    val currency: String = "IQD",
    val memo: String = "",
    val contactId: Long? = null
)

data class DashboardSummary(
    val cashAndBankBalance: Double = 0.0,
    val receivablesBalance: Double = 0.0,
    val payablesBalance: Double = 0.0,
    val inventoryValue: Double = 0.0,
    val totalSales: Double = 0.0,
    val totalPurchases: Double = 0.0,
    val totalExpenses: Double = 0.0,
    val netProfit: Double = 0.0,
    val lowStockCount: Int = 0,
    val overdueInstallmentsCount: Int = 0,
    val overdueAmount: Double = 0.0,
    val monthlySeries: List<MonthlyChartPoint> = emptyList(),
    val expenseBreakdown: List<ExpenseSlice> = emptyList()
)
