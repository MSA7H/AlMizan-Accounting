package com.almizan.accounting.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.ui.components.*
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.Formatters

@Composable
fun DashboardScreen(
    state: AppUiState,
    onCreateSaleInvoice: () -> Unit,
    onCreatePurchaseInvoice: () -> Unit,
    onOpenVouchers: () -> Unit,
    onOpenJournal: () -> Unit,
    onOpenInventory: () -> Unit,
    onOpenInstallments: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenImporters: () -> Unit,
    onOpenSettings: () -> Unit,
    onLoadDemoData: () -> Unit,
    onLockApp: () -> Unit,
    onSyncNow: () -> Unit = {}
) {
    val dash = state.dashboard
    val baseCur = state.settings.baseCurrency
    val secCur = state.settings.secondaryCurrency
    val rate = state.settings.exchangeRate
    var showInSecondary by remember { mutableStateOf(false) }

    fun displayMoney(baseAmount: Double): String {
        return if (showInSecondary) {
            val converted = AccountingCalculator.fromBaseCurrency(baseAmount, secCur, baseCur, rate)
            Formatters.formatMoney(converted, secCur)
        } else {
            Formatters.formatMoney(baseAmount, baseCur)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // Upgraded Executive Hero Header with Top Scannable Telegram Channel QR
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(EmeraldDeep, EmeraldPrimary, Color(0xFF0A3D39))),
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
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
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

                                // Live Multi-Admin Sync Pill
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
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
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
                                        modifier = Modifier.clickable(onClick = onOpenSettings)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Default.CloudSync, contentDescription = null, tint = Color(0xFFFDE68A), modifier = Modifier.size(14.dp))
                                            Text("ربط أجهزة", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                        }
                                    }
                                }

                                if (state.settings.pinEnabled) {
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = Color.White.copy(alpha = 0.16f),
                                        modifier = Modifier.clickable(onClick = onLockApp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(Icons.Default.Lock, contentDescription = "قفل", tint = Color.White, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }

                        // Top-Left Telegram Channel QR Code Tile (tap to expand or configure)
                        TopChannelQrBadge(
                            settings = state.settings,
                            onConfigureClick = onOpenSettings
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Total Cash & Bank Hero Balance Card
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White.copy(alpha = 0.13f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(15.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "إجمالي السيولة (الصناديق والبنك)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFCCFBF1)
                                )
                                Text(
                                    text = "1 $secCur = ${Formatters.formatNumber(rate)} $baseCur",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFDE68A),
                                    fontWeight = FontWeight.SemiBold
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
                                text = "المعادل: $altVal",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        // Welcome Demo Data Banner when empty
        if (state.journalEntries.isEmpty() && state.invoices.isEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = GoldSoft)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = GoldAccent)
                            Text(
                                text = "مرحباً بك في نظام الميزان المحاسبي!",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF78350F)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "شجرة الحسابات جاهزة فوراً. يمكنك إدخال بضاعتك ومستورديك مباشرة أو تحميل بيانات تجريبية متكاملة لاستكشاف النظام.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF92400E)
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onLoadDemoData,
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

        // Smart Alerts Banner (Low Stock & Overdue Installments)
        if (dash.lowStockCount > 0 || dash.overdueInstallmentsCount > 0) {
            item {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (dash.overdueInstallmentsCount > 0) {
                        AlertBannerRow(
                            icon = Icons.Default.Schedule,
                            title = "تنبيه أقساط متأخرة (${dash.overdueInstallmentsCount})",
                            subtitle = "إجمالي متأخر: ${displayMoney(dash.overdueAmount)} — اضغط للمتابعة",
                            color = LossRed,
                            bgColor = LossRedBg,
                            onClick = onOpenInstallments
                        )
                    }
                    if (dash.lowStockCount > 0) {
                        AlertBannerRow(
                            icon = Icons.Default.Warning,
                            title = "تنبيه انخفاض المخزون (${dash.lowStockCount} أصناف)",
                            subtitle = "أصناف وصلت للحد الأدنى — اضغط لمراجعة المخزون",
                            color = GoldAccent,
                            bgColor = GoldSoft,
                            onClick = onOpenInventory
                        )
                    }
                }
            }
        }

        // Quick Actions Strip (including POS Barcode Sale & Importers)
        item {
            Column(modifier = Modifier.padding(top = 12.dp)) {
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    SectionHeader(title = "إجراءات سريعة")
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        QuickActionButton(
                            title = "بيع بالباركود",
                            icon = Icons.Default.QrCodeScanner,
                            color = ProfitGreen,
                            onClick = onCreateSaleInvoice
                        )
                    }
                    item {
                        QuickActionButton(
                            title = "المستوردين",
                            icon = Icons.Default.LocalShipping,
                            color = Color(0xFF0284C7),
                            onClick = onOpenImporters
                        )
                    }
                    item {
                        QuickActionButton(
                            title = "فاتورة شراء",
                            icon = Icons.Default.ShoppingCart,
                            color = InfoBlue,
                            onClick = onCreatePurchaseInvoice
                        )
                    }
                    item {
                        QuickActionButton(
                            title = "سند قبض/صرف",
                            icon = Icons.Default.Payment,
                            color = EmeraldPrimary,
                            onClick = onOpenVouchers
                        )
                    }
                    if (UserRole.canAccessAccounting(state.activeUser?.role ?: UserRole.ADMIN)) {
                        item {
                            QuickActionButton(
                                title = "قيد يومي",
                                icon = Icons.Default.Book,
                                color = Color(0xFF7C3AED),
                                onClick = onOpenJournal
                            )
                        }
                    }
                    if (UserRole.canAccessReports(state.activeUser?.role ?: UserRole.ADMIN)) {
                        item {
                            QuickActionButton(
                                title = "التقارير المالية",
                                icon = Icons.Default.Assessment,
                                color = GoldAccent,
                                onClick = onOpenReports
                            )
                        }
                    }
                }
            }
        }

        // Executive KPIs Grid (2x3)
        item {
            val importersCount = state.contacts.count { it.type == ContactType.IMPORTER }
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader(title = "المؤشرات المالية")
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
                        subtitle = "${state.invoices.count { it.type == InvoiceType.SALE && it.status != InvoiceStatus.VOID }} فاتورة",
                        icon = Icons.AutoMirrored.Filled.ReceiptLong,
                        accentColor = EmeraldPrimary,
                        modifier = Modifier.weight(1f)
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
                        title = "قيمة المخزون",
                        value = displayMoney(dash.inventoryValue),
                        subtitle = "${state.products.size} منتج",
                        icon = Icons.Default.Inventory,
                        accentColor = GoldAccent,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenInventory
                    )
                    KpiCard(
                        title = "المصاريف التشغيلية",
                        value = displayMoney(dash.totalExpenses),
                        subtitle = if (state.trialBalance.isBalanced) "الميزان متوازن ✓" else "راجع الميزان",
                        icon = Icons.Default.AccountBalanceWallet,
                        accentColor = Color(0xFF7C3AED),
                        modifier = Modifier.weight(1f),
                        onClick = onOpenReports
                    )
                }
            }
        }

        // Revenue vs Expenses Monthly Chart
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("الإيرادات مقابل المصاريف (آخر 6 أشهر)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    RevenueExpenseBarChart(points = dash.monthlySeries, currency = baseCur)
                }
            }
        }

        // Expense Breakdown Donut Chart
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("توزيع المصاريف التشغيلية", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    ExpenseDonutChart(slices = dash.expenseBreakdown, currency = baseCur)
                }
            }
        }

        // Recent Invoices Preview
        if (state.invoices.isNotEmpty()) {
            item {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    SectionHeader(title = "آخر الفواتير")
                }
            }
            items(state.invoices.take(4)) { inv ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${inv.invoiceNumber} • ${inv.contactName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${InvoiceType.labelAr(inv.type)} • ${Formatters.formatDate(inv.dateMillis)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                Formatters.formatMoney(inv.totalAmount, inv.currency),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (inv.type == InvoiceType.SALE) ProfitGreen else InfoBlue
                            )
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
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionButton(
    title: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
        modifier = Modifier
            .width(106.dp)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(color.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = color, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = color.copy(alpha = 0.85f))
            }
        }
    }
}
