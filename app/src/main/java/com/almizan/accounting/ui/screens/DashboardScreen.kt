package com.almizan.accounting.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.ContactType
import com.almizan.accounting.data.local.entity.InvoiceStatus
import com.almizan.accounting.data.local.entity.InvoiceType
import com.almizan.accounting.data.local.entity.UserRole
import com.almizan.accounting.data.local.entity.VoucherType
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.ui.components.*
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.Formatters
import java.util.Calendar

@Composable
fun DashboardScreen(
    state: AppUiState,
    onCreateSaleInvoice: () -> Unit,
    onCreatePurchaseInvoice: () -> Unit,
    onOpenInvoicesList: () -> Unit = {},
    onOpenInvoiceDetail: (Long) -> Unit = {},
    onOpenExpenses: () -> Unit = {},
    onOpenVouchers: () -> Unit,
    onOpenJournal: () -> Unit,
    onOpenInventory: () -> Unit,
    onOpenInstallments: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenImporters: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSyncSettings: () -> Unit = onOpenSettings,
    onLoadDemoData: () -> Unit,
    onLockApp: () -> Unit,
    onSyncNow: () -> Unit = {}
) {
    val dash = state.dashboard
    val baseCur = state.settings.baseCurrency
    val secCur = state.settings.secondaryCurrency
    val rate = state.settings.exchangeRate
    var showInSecondary by remember { mutableStateOf(false) }
    var activeChartTab by remember { mutableStateOf(0) } // 0 = Monthly Revenue/Expense, 1 = Expense Breakdown

    fun displayMoney(baseAmount: Double): String {
        return if (showInSecondary) {
            val converted = AccountingCalculator.fromBaseCurrency(baseAmount, secCur, baseCur, rate)
            Formatters.formatMoney(converted, secCur)
        } else {
            Formatters.formatMoney(baseAmount, baseCur)
        }
    }

    // Live Today's Pulse (مبيعات وتحصيلات وفواتير اليوم)
    val todayStats = remember(state.invoices, state.vouchers) {
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val todaySales = state.invoices.filter {
            it.type == InvoiceType.SALE && it.status != InvoiceStatus.VOID && it.dateMillis >= startOfDay
        }
        val salesSumBase = todaySales.sumOf { it.totalBaseAmount }
        val cashFromSalesBase = todaySales.sumOf { it.paidBaseAmount }
        val receiptsBase = state.vouchers
            .filter { it.type == VoucherType.RECEIPT && it.dateMillis >= startOfDay }
            .sumOf { it.baseAmount }
        Triple(salesSumBase, cashFromSalesBase + receiptsBase, todaySales.size)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // 1. Executive Hero Header
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(EmeraldDeep, EmeraldPrimary, Color(0xFF073632))),
                        shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = state.settings.companyName,
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${state.activeUser?.fullName ?: "المدير"} • ${UserRole.labelAr(state.activeUser?.role ?: UserRole.ADMIN)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFCCFBF1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = Color.White.copy(alpha = 0.16f),
                                    modifier = Modifier.clickable { showInSecondary = !showInSecondary }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Default.SwapHoriz, contentDescription = null, tint = Color(0xFFFDE68A), modifier = Modifier.size(15.dp))
                                        Text(
                                            text = if (showInSecondary) secCur else baseCur,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                val syncSt = state.syncStatus
                                if (state.settings.syncEnabled) {
                                    val pillBg = when {
                                        syncSt.hasError -> LossRed.copy(alpha = 0.85f)
                                        syncSt.pendingCount > 0 -> GoldAccent.copy(alpha = 0.9f)
                                        else -> Color(0xFF10B981).copy(alpha = 0.35f)
                                    }
                                    val pillText = when {
                                        syncSt.isSyncing -> "مزامنة..."
                                        syncSt.hasError -> "إعادة المزامنة"
                                        syncSt.pendingCount > 0 -> "معلّق (${syncSt.pendingCount})"
                                        else -> "متزامن ✓"
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = pillBg,
                                        modifier = Modifier.clickable { onSyncNow() }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                if (syncSt.hasError) Icons.Default.SyncProblem else Icons.Default.Sync,
                                                contentDescription = "مزامنة",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = pillText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                } else {
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = Color.White.copy(alpha = 0.14f),
                                        modifier = Modifier.clickable(onClick = onOpenSyncSettings)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Default.CloudSync, contentDescription = null, tint = Color(0xFFFDE68A), modifier = Modifier.size(14.dp))
                                            Text("ربط أجهزة", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                        }
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = Color.White.copy(alpha = 0.15f),
                                    modifier = Modifier.clickable(onClick = onOpenSettings)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Settings, contentDescription = "الإعدادات", tint = Color.White, modifier = Modifier.size(14.dp))
                                    }
                                }

                                if (state.settings.pinEnabled) {
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = Color.White.copy(alpha = 0.15f),
                                        modifier = Modifier.clickable(onClick = onLockApp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Lock, contentDescription = "قفل", tint = Color.White, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }

                        TopChannelQrBadge(
                            settings = state.settings,
                            onConfigureClick = onOpenSettings
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Total Liquidity Glass Card
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White.copy(alpha = 0.13f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(15.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "إجمالي السيولة المتاحة (الصناديق والبنك)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFCCFBF1)
                                )
                                Text(
                                    text = "1 $secCur = ${Formatters.formatNumber(rate)} $baseCur",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFDE68A),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = displayMoney(dash.cashAndBankBalance),
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold
                            )
                            val altVal = if (!showInSecondary) {
                                Formatters.formatMoney(AccountingCalculator.fromBaseCurrency(dash.cashAndBankBalance, secCur, baseCur, rate), secCur)
                            } else {
                                Formatters.formatMoney(dash.cashAndBankBalance, baseCur)
                            }
                            Text(
                                text = "المعادل بالعملة الأخرى: $altVal",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        // 2. High-Speed Primary POS & Daily Operations Dock
        item {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryOperationHeroTile(
                        title = "فاتورة بيع جديدة",
                        subtitle = "بحث فوري + مسح باركود",
                        icon = Icons.Default.AddShoppingCart,
                        containerColor = EmeraldDeep,
                        contentColor = Color.White,
                        modifier = Modifier.weight(1.15f),
                        onClick = onCreateSaleInvoice
                    )
                    PrimaryOperationHeroTile(
                        title = "سند قبض / صرف",
                        subtitle = "تحصيل وتسديد ذمم",
                        icon = Icons.Default.Payments,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        accentIconColor = GoldAccent,
                        bordered = true,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenVouchers
                    )
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        QuickChipAction("المصاريف والالتزامات", Icons.AutoMirrored.Filled.ReceiptLong, LossRed, onOpenExpenses)
                    }
                    item {
                        QuickChipAction("فاتورة شراء", Icons.Default.ShoppingCart, InfoBlue, onCreatePurchaseInvoice)
                    }
                    item {
                        QuickChipAction("المستوردين", Icons.Default.LocalShipping, Color(0xFF0284C7), onOpenImporters)
                    }
                    item {
                        QuickChipAction("العملاء", Icons.Default.People, EmeraldPrimary, onOpenContacts)
                    }
                    item {
                        QuickChipAction("المخزون", Icons.Default.Inventory2, GoldAccent, onOpenInventory)
                    }
                    if (UserRole.canAccessAccounting(state.activeUser?.role ?: UserRole.ADMIN)) {
                        item {
                            QuickChipAction("قيد يومي", Icons.Default.Book, VioletAccent, onOpenJournal)
                        }
                    }
                    if (UserRole.canAccessReports(state.activeUser?.role ?: UserRole.ADMIN)) {
                        item {
                            QuickChipAction("التقارير المالية", Icons.Default.Assessment, ProfitGreen, onOpenReports)
                        }
                    }
                }
            }
        }

        // 3. Today's Pulse Strip (نبض عمليات اليوم)
        item {
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                SectionHeader(title = "نبض عمليات اليوم")
                Spacer(Modifier.height(4.dp))
                MetricSummaryStrip(
                    cells = listOf(
                        SummaryMetricCell("مبيعات اليوم", displayMoney(todayStats.first), ProfitGreen),
                        SummaryMetricCell("مقبوضات اليوم", displayMoney(todayStats.second), EmeraldPrimary),
                        SummaryMetricCell("فواتير اليوم", "${todayStats.third} فاتورة", InfoBlue)
                    )
                )
            }
        }

        // Welcome Demo Data Banner when empty
        if (state.journalEntries.isEmpty() && state.invoices.isEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = GoldSoft),
                    border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = GoldAccent)
                            Text(
                                text = "مرحباً بك في نظام الميزان المحاسبي v1.6.1",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF78350F)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "شجرة الحسابات جاهزة للعمل فوراً. يمكنك إدخال منتجاتك ومستورديك أو تحميل بيانات تجريبية متكاملة لاستكشاف كافة الميزات.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF92400E)
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onLoadDemoData,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = GoldAccent)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("تحميل بيانات تجريبية متكاملة")
                        }
                    }
                }
            }
        }

        // 4. Smart Actionable Alerts Banner
        if (dash.lowStockCount > 0 || dash.overdueInstallmentsCount > 0) {
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (dash.overdueInstallmentsCount > 0) {
                        AlertBannerRow(
                            icon = Icons.Default.Schedule,
                            title = "تنبيه أقساط مستحقة متأخرة (${dash.overdueInstallmentsCount})",
                            subtitle = "إجمالي المتأخر: ${displayMoney(dash.overdueAmount)} — اضغط للمتابعة والتحصيل",
                            color = LossRed,
                            bgColor = LossRedBg,
                            onClick = onOpenInstallments
                        )
                    }
                    if (dash.lowStockCount > 0) {
                        AlertBannerRow(
                            icon = Icons.Default.Warning,
                            title = "تنبيه انخفاض المخزون (${dash.lowStockCount} أصناف)",
                            subtitle = "أصناف وصلت للحد الأدنى — اضغط لمراجعة المخزون والطلب",
                            color = GoldAccent,
                            bgColor = GoldSoft,
                            onClick = onOpenInventory
                        )
                    }
                }
            }
        }

        // 5. Financial KPIs Grid (2x3)
        item {
            val importersCount = state.contacts.count { it.type == ContactType.IMPORTER }
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SectionHeader(
                    title = "المؤشرات المالية التراكمية",
                    actionLabel = if (UserRole.canAccessReports(state.activeUser?.role ?: UserRole.ADMIN)) "التقارير" else null,
                    onAction = if (UserRole.canAccessReports(state.activeUser?.role ?: UserRole.ADMIN)) onOpenReports else null
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiCard(
                        title = "صافي الربح",
                        value = displayMoney(dash.netProfit),
                        subtitle = "هامش ${Formatters.formatNumber(state.incomeStatement.profitMarginPercent)}%",
                        icon = if (dash.netProfit >= 0) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                        accentColor = if (dash.netProfit >= 0) ProfitGreen else LossRed,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenReports
                    )
                    KpiCard(
                        title = "إجمالي المبيعات",
                        value = displayMoney(dash.totalSales),
                        subtitle = "${state.invoices.count { it.type == InvoiceType.SALE && it.status != InvoiceStatus.VOID }} فاتورة بيع",
                        icon = Icons.AutoMirrored.Filled.ReceiptLong,
                        accentColor = EmeraldPrimary,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenInvoicesList
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiCard(
                        title = "ذمم العملاء (لنا)",
                        value = displayMoney(dash.receivablesBalance),
                        subtitle = "مستحق التحصيل",
                        icon = Icons.Default.People,
                        accentColor = InfoBlue,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenContacts
                    )
                    KpiCard(
                        title = "ذمم المستوردين/الموردين",
                        value = displayMoney(dash.payablesBalance),
                        subtitle = "$importersCount مستورد مسجل",
                        icon = Icons.Default.LocalShipping,
                        accentColor = LossRed,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenImporters
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiCard(
                        title = "قيمة المخزون (التكلفة)",
                        value = displayMoney(dash.inventoryValue),
                        subtitle = "${state.products.size} صنف بالمخزن",
                        icon = Icons.Default.Inventory2,
                        accentColor = GoldAccent,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenInventory
                    )
                    KpiCard(
                        title = "المصاريف والالتزامات",
                        value = displayMoney(dash.totalExpenses),
                        subtitle = "تُخصم من الأرباح • اضغط للإدارة",
                        icon = Icons.Default.AccountBalanceWallet,
                        accentColor = VioletAccent,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenExpenses
                    )
                }
            }
        }

        // 6. Unified Tabbed Financial Analytics Card (Clean & Space-Efficient!)
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("التحليل البياني المالي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = activeChartTab == 0,
                                onClick = { activeChartTab = 0 },
                                label = { Text("6 أشهر") }
                            )
                            FilterChip(
                                selected = activeChartTab == 1,
                                onClick = { activeChartTab = 1 },
                                label = { Text("المصاريف") }
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (activeChartTab == 0) {
                        RevenueExpenseBarChart(points = dash.monthlySeries, currency = baseCur)
                    } else {
                        ExpenseDonutChart(slices = dash.expenseBreakdown, currency = baseCur)
                    }
                }
            }
        }

        // 7. Clickable Recent Invoices Preview
        if (state.invoices.isNotEmpty()) {
            item {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    SectionHeader(
                        title = "آخر الفواتير المسجلة",
                        actionLabel = "عرض الكل (${state.invoices.size})",
                        onAction = onOpenInvoicesList
                    )
                }
            }
            items(state.invoices.take(5), key = { it.id }) { inv ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .clickable { onOpenInvoiceDetail(inv.id) },
                    shape = RoundedCornerShape(15.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${inv.invoiceNumber} • ${inv.contactName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "${InvoiceType.labelAr(inv.type)} • البائع: ${inv.createdBy.ifBlank { "المدير" }} • ${Formatters.formatDate(inv.dateMillis)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                Formatters.formatMoney(inv.totalAmount, inv.currency),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (inv.type == InvoiceType.SALE) ProfitGreen else InfoBlue
                            )
                            Spacer(Modifier.height(2.dp))
                            StatusBadge(
                                text = InvoiceStatus.labelAr(inv.status),
                                color = when (inv.status) {
                                    InvoiceStatus.PAID -> ProfitGreen
                                    InvoiceStatus.PARTIAL -> GoldAccent
                                    InvoiceStatus.VOID -> Color.Gray
                                    else -> LossRed
                                }
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrimaryOperationHeroTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    accentIconColor: Color = Color(0xFFFDE68A),
    bordered: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = if (bordered) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (bordered) accentIconColor.copy(alpha = 0.14f)
                        else Color.White.copy(alpha = 0.16f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accentIconColor, modifier = Modifier.size(21.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (bordered) MaterialTheme.colorScheme.onSurfaceVariant else contentColor.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun QuickChipAction(
    title: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(color.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AlertBannerRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    color: Color,
    bgColor: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(15.dp),
        color = bgColor,
        border = BorderStroke(1.dp, color.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = color, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = color.copy(alpha = 0.88f))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, tint = color)
        }
    }
}
