package com.almizan.accounting.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.AccountType
import com.almizan.accounting.data.local.entity.InvoiceStatus
import com.almizan.accounting.data.local.entity.InvoiceType
import com.almizan.accounting.domain.AccountBalance
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.ui.components.EmptyStateCard
import com.almizan.accounting.ui.components.StatusBadge
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AccountingViewModel
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.CsvExporter
import com.almizan.accounting.util.Formatters
import com.almizan.accounting.util.PdfExporter
import com.almizan.accounting.util.ShareHelper
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    state: AppUiState,
    viewModel: AccountingViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(0) } // 0 = Income Statement, 1 = Balance Sheet, 2 = Trial Balance, 3 = Analytics
    var periodKey by remember { mutableStateOf("ALL") } // ALL, MONTH, WEEK, YEAR
    val baseCur = state.settings.baseCurrency

    val periodBounds: Pair<Long?, String> = remember(periodKey) {
        val cal = Calendar.getInstance()
        when (periodKey) {
            "WEEK" -> {
                cal.add(Calendar.DAY_OF_YEAR, -7)
                cal.timeInMillis to "آخر 7 أيام"
            }
            "MONTH" -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.timeInMillis to "هذا الشهر"
            }
            "YEAR" -> {
                cal.set(Calendar.DAY_OF_YEAR, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.timeInMillis to "هذه السنة"
            }
            else -> null to "كامل الفترة"
        }
    }

    val incomeReport = remember(state.journalEntries, state.journalLines, state.accounts, periodBounds) {
        viewModel.computeFilteredIncomeStatement(periodBounds.first, null)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("التقارير والقوائم المالية", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                actions = {
                    if (selectedTab in 0..2) {
                        IconButton(onClick = {
                            runCatching {
                                val mono = state.settings.bridgeMonochromeOnly
                                val (file, title) = when (selectedTab) {
                                    0 -> PdfExporter.exportIncomeStatementPdf(context, state.settings, incomeReport, periodBounds.second, monochrome = mono) to "قائمة الدخل (${periodBounds.second})"
                                    1 -> PdfExporter.exportBalanceSheetPdf(context, state.settings, state.balanceSheet, monochrome = mono) to "الميزانية العمومية"
                                    else -> PdfExporter.exportTrialBalancePdf(context, state.settings, state.trialBalance, monochrome = mono) to "ميزان المراجعة"
                                }
                                viewModel.printPdfA4ViaBridge(file, title)
                            }.onFailure { viewModel.emitMessage("تعذر تجهيز التقرير للطباعة: ${it.message}") }
                        }) {
                            Icon(Icons.Default.Print, contentDescription = "طباعة A4 عبر الجسر")
                        }
                        IconButton(onClick = {
                            runCatching {
                                val file = when (selectedTab) {
                                    0 -> PdfExporter.exportIncomeStatementPdf(context, state.settings, incomeReport, periodBounds.second, monochrome = false)
                                    1 -> PdfExporter.exportBalanceSheetPdf(context, state.settings, state.balanceSheet, monochrome = false)
                                    else -> PdfExporter.exportTrialBalancePdf(context, state.settings, state.trialBalance, monochrome = false)
                                }
                                ShareHelper.shareFile(context, file, "application/pdf", "مشاركة التقرير المالي PDF")
                            }.onFailure { viewModel.emitMessage("تعذر تصدير PDF: ${it.message}") }
                        }) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "تصدير PDF")
                        }
                        IconButton(onClick = {
                            runCatching {
                                val file = when (selectedTab) {
                                    0 -> CsvExporter.exportIncomeStatementCsv(context, incomeReport)
                                    1 -> CsvExporter.exportBalanceSheetCsv(context, state.balanceSheet)
                                    else -> CsvExporter.exportTrialBalanceCsv(context, state.trialBalance)
                                }
                                ShareHelper.shareFile(context, file, "text/csv", "مشاركة التقرير CSV")
                            }.onFailure { viewModel.emitMessage("تعذر تصدير CSV: ${it.message}") }
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "تصدير CSV")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 8.dp) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("قائمة الدخل") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("الميزانية العمومية") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("ميزان المراجعة") })
                Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("تحليل المبيعات") })
            }

            when (selectedTab) {
                0 -> {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("ALL" to "الكل", "YEAR" to "السنة", "MONTH" to "الشهر", "WEEK" to "أسبوع").forEach { (k, lbl) ->
                                    FilterChip(selected = periodKey == k, onClick = { periodKey = k }, label = { Text(lbl) })
                                }
                            }
                        }
                        item {
                            val profitColor = if (incomeReport.netProfit >= 0) ProfitGreen else LossRed
                            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = if (incomeReport.netProfit >= 0) ProfitGreenBg else LossRedBg)) {
                                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                                    Text("صافي الربح / الخسارة (${periodBounds.second})", style = MaterialTheme.typography.labelMedium, color = profitColor)
                                    Text(Formatters.formatMoney(incomeReport.netProfit, baseCur), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = profitColor)
                                    Text("مجمل الربح: ${Formatters.formatMoney(incomeReport.grossProfit, baseCur)} • هامش الربح: ${Formatters.formatNumber(incomeReport.profitMarginPercent)}%", style = MaterialTheme.typography.bodySmall, color = profitColor)
                                }
                            }
                        }
                        item {
                            FinancialSectionCard("أولاً: الإيرادات", incomeReport.revenueItems, "إجمالي الإيرادات", incomeReport.totalRevenue, baseCur, ProfitGreen)
                        }
                        item {
                            FinancialSectionCard("ثانياً: تكلفة البضاعة المباعة (COGS)", incomeReport.cogsItems, "إجمالي التكلفة", incomeReport.totalCogs, baseCur, GoldAccent)
                        }
                        item {
                            FinancialSectionCard("ثالثاً: المصاريف التشغيلية", incomeReport.expenseItems, "إجمالي المصاريف", incomeReport.totalOperatingExpenses, baseCur, LossRed)
                        }
                    }
                }

                1 -> {
                    val bs = state.balanceSheet
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            val eqRight = AccountingCalculator.round2(bs.totalLiabilities + bs.totalEquityWithNetIncome)
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = if (bs.isBalanced) ProfitGreenBg else LossRedBg)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("معادلة المركز المالي", fontWeight = FontWeight.Bold, color = if (bs.isBalanced) ProfitGreen else LossRed)
                                        StatusBadge(if (bs.isBalanced) "متوازنة ✓" else "غير متوازنة", if (bs.isBalanced) ProfitGreen else LossRed)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text("الأصول: ${Formatters.formatMoney(bs.totalAssets, baseCur)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    Text("الالتزامات + حقوق الملكية: ${Formatters.formatMoney(eqRight, baseCur)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        item { FinancialSectionCard("الأصول (Assets)", bs.assets, "إجمالي الأصول", bs.totalAssets, baseCur, EmeraldPrimary) }
                        item { FinancialSectionCard("الالتزامات / الخصوم (Liabilities)", bs.liabilities, "إجمالي الالتزامات", bs.totalLiabilities, baseCur, LossRed) }
                        item {
                            val equityWithIncome = bs.equity + listOf(
                                AccountBalance(
                                    account = com.almizan.accounting.data.local.entity.AccountEntity(code = "3999", nameAr = "صافي ربح / خسارة الفترة الحالية", type = AccountType.EQUITY),
                                    totalDebit = 0.0,
                                    totalCredit = bs.currentNetIncome,
                                    balance = bs.currentNetIncome
                                )
                            )
                            FinancialSectionCard("حقوق الملكية (Equity)", equityWithIncome, "إجمالي حقوق الملكية", bs.totalEquityWithNetIncome, baseCur, InfoBlue)
                        }
                    }
                }

                2 -> {
                    val tb = state.trialBalance
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = if (tb.isBalanced) ProfitGreenBg else LossRedBg)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("حالة ميزان المراجعة", fontWeight = FontWeight.Bold, color = if (tb.isBalanced) ProfitGreen else LossRed)
                                        StatusBadge(if (tb.isBalanced) "متوازن تماماً ✓" else "يوجد فرق", if (tb.isBalanced) ProfitGreen else LossRed)
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text("مجموع الحركات: مدين ${Formatters.formatMoney(tb.totalDebitTurnover, baseCur)} = دائن ${Formatters.formatMoney(tb.totalCreditTurnover, baseCur)}", style = MaterialTheme.typography.bodySmall)
                                    Text("مجموع الأرصدة: مدين ${Formatters.formatMoney(tb.totalDebitBalance, baseCur)} = دائن ${Formatters.formatMoney(tb.totalCreditBalance, baseCur)}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (tb.rows.isEmpty()) {
                            item {
                                EmptyStateCard(Icons.Default.Assessment, "ميزان المراجعة فارغ", "ابدأ بتسجيل فواتير أو قيود يومية لعرض الأرصدة هنا.")
                            }
                        }
                        items(tb.rows) { row ->
                            Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text("${row.account.code} - ${row.account.nameAr}", fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(4.dp))
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("حركة مدين: ${Formatters.formatNumber(row.debitTurnover)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("حركة دائن: ${Formatters.formatNumber(row.creditTurnover)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("رصيد مدين: ${Formatters.formatMoney(row.debitBalance, baseCur)}", style = MaterialTheme.typography.labelSmall, color = ProfitGreen, fontWeight = FontWeight.SemiBold)
                                        Text("رصيد دائن: ${Formatters.formatMoney(row.creditBalance, baseCur)}", style = MaterialTheme.typography.labelSmall, color = InfoBlue, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }

                3 -> {
                    val activeSaleIds = remember(state.invoices) {
                        state.invoices.filter { it.type == InvoiceType.SALE && it.status != InvoiceStatus.VOID }.map { it.id }.toSet()
                    }
                    val topProducts = remember(state.invoiceItems, activeSaleIds) {
                        state.invoiceItems
                            .filter { it.invoiceId in activeSaleIds }
                            .groupBy { it.productName }
                            .map { (name, items) ->
                                Triple(name, items.sumOf { it.quantity }, items.sumOf { it.lineTotal })
                            }
                            .sortedByDescending { it.third }
                            .take(10)
                    }
                    val topCustomers = remember(state.invoices) {
                        state.invoices
                            .filter { it.type == InvoiceType.SALE && it.status != InvoiceStatus.VOID }
                            .groupBy { it.contactName }
                            .map { (name, list) -> name to list.sumOf { it.totalBaseAmount } }
                            .sortedByDescending { it.second }
                            .take(10)
                    }

                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("الأصناف الأكثر مبيعاً", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                                    Spacer(Modifier.height(8.dp))
                                    if (topProducts.isEmpty()) {
                                        Text("لا توجد مبيعات مسجلة بعد", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else {
                                        topProducts.forEachIndexed { i, (name, qty, total) ->
                                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("${i + 1}. $name (${Formatters.formatNumber(qty)})", modifier = Modifier.weight(1f))
                                                Text(Formatters.formatNumber(total), fontWeight = FontWeight.Bold, color = ProfitGreen)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("أفضل العملاء حسب حجم المشتريات", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = InfoBlue)
                                    Spacer(Modifier.height(8.dp))
                                    if (topCustomers.isEmpty()) {
                                        Text("لا توجد بيانات عملاء بعد", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else {
                                        topCustomers.forEachIndexed { i, (name, totalBase) ->
                                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("${i + 1}. $name", modifier = Modifier.weight(1f))
                                                Text(Formatters.formatMoney(totalBase, baseCur), fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FinancialSectionCard(
    title: String,
    items: List<AccountBalance>,
    totalLabel: String,
    totalValue: Double,
    currency: String,
    accentColor: Color
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = accentColor)
            Spacer(Modifier.height(8.dp))
            if (items.isEmpty()) {
                Text("لا توجد حركات", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                items.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${item.account.code} - ${item.account.nameAr}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(Formatters.formatMoney(item.balance, currency), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(totalLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accentColor)
                Text(Formatters.formatMoney(totalValue, currency), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accentColor)
            }
        }
    }
}
