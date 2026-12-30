package com.almizan.accounting.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.domain.JournalLineDraft
import com.almizan.accounting.ui.components.*
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AccountingViewModel
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.Formatters
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountingScreen(
    state: AppUiState,
    viewModel: AccountingViewModel,
    initialTab: Int = 0,
    initialAdvancedSubTab: Int = 0
) {
    val canFullAccounting = UserRole.canAccessAccounting(state.activeUser?.role ?: UserRole.ADMIN)
    var selectedTab by remember(initialTab, canFullAccounting) {
        mutableStateOf(if (canFullAccounting) initialTab.coerceIn(0, 2) else initialTab.coerceIn(0, 1))
    }
    var advancedSubTab by remember(initialAdvancedSubTab) {
        mutableStateOf(initialAdvancedSubTab.coerceIn(0, 1))
    }

    // Dialog states
    var showExpenseDialog by remember { mutableStateOf(false) }
    var preselectedExpenseAccountId by remember { mutableStateOf<Long?>(null) }
    var showAddExpenseCategoryDialog by remember { mutableStateOf(false) }
    var showSettleObligationDialog by remember { mutableStateOf(false) }
    var showCreateVoucher by remember { mutableStateOf(false) }
    var voucherInitialType by remember { mutableStateOf(VoucherType.RECEIPT) }
    var showCreateJournal by remember { mutableStateOf(false) }
    var showAddAccount by remember { mutableStateOf(false) }
    var ledgerAccount by remember { mutableStateOf<AccountEntity?>(null) }

    ledgerAccount?.let { acc ->
        BackHandler { ledgerAccount = null }
        AccountLedgerScreen(
            account = acc,
            state = state,
            viewModel = viewModel,
            onBack = { ledgerAccount = null }
        )
        return
    }

    val accruedAcc = remember(state.accounts) {
        state.accounts.find { it.code == SystemAccountCode.ACCRUED_EXPENSES }
    }
    val expenseVouchersCount = remember(state.vouchers, accruedAcc?.id) {
        state.vouchers.count { v ->
            v.type == VoucherType.EXPENSE ||
                (v.type == VoucherType.PAYMENT && accruedAcc != null && v.counterAccountId == accruedAcc.id)
        }
    }
    val cashVouchersCount = remember(state.vouchers, accruedAcc?.id) {
        state.vouchers.count { v ->
            v.type != VoucherType.EXPENSE &&
                !(v.type == VoucherType.PAYMENT && accruedAcc != null && v.counterAccountId == accruedAcc.id)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("المالية والمصاريف والصندوق", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White
                )
            )
        },
        floatingActionButton = {
            when (selectedTab) {
                0 -> ExtendedFloatingActionButton(
                    onClick = {
                        preselectedExpenseAccountId = null
                        showExpenseDialog = true
                    },
                    containerColor = LossRed,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("مصروف / التزام") }
                )
                1 -> ExtendedFloatingActionButton(
                    onClick = {
                        voucherInitialType = VoucherType.RECEIPT
                        showCreateVoucher = true
                    },
                    containerColor = EmeraldDeep,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("سند قبض / صرف") }
                )
                2 -> if (canFullAccounting) {
                    if (advancedSubTab == 0) {
                        ExtendedFloatingActionButton(
                            onClick = { showAddAccount = true },
                            containerColor = EmeraldDeep,
                            contentColor = Color.White,
                            icon = { Icon(Icons.Default.Add, contentDescription = null) },
                            text = { Text("حساب جديد") }
                        )
                    } else {
                        ExtendedFloatingActionButton(
                            onClick = { showCreateJournal = true },
                            containerColor = EmeraldDeep,
                            contentColor = Color.White,
                            icon = { Icon(Icons.Default.Add, contentDescription = null) },
                            text = { Text("قيد يومي") }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("المصاريف والالتزامات ($expenseVouchersCount)", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("الصندوق والقبض ($cashVouchersCount)", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                if (canFullAccounting) {
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("المحاسبة المتقدمة", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }

            when (selectedTab) {
                0 -> ExpensesAndObligationsTab(
                    state = state,
                    accruedAcc = accruedAcc,
                    onQuickAddExpense = { accountId ->
                        preselectedExpenseAccountId = accountId
                        showExpenseDialog = true
                    },
                    onAddExpenseCategory = { showAddExpenseCategoryDialog = true },
                    onSettleObligation = { showSettleObligationDialog = true }
                )
                1 -> CashAndVouchersTab(
                    state = state,
                    accruedAccId = accruedAcc?.id,
                    onCreateVoucherOfType = { vType ->
                        voucherInitialType = vType
                        showCreateVoucher = true
                    }
                )
                2 -> AdvancedAccountingTab(
                    state = state,
                    subTab = advancedSubTab,
                    onSelectSubTab = { advancedSubTab = it },
                    onSelectAccount = { ledgerAccount = it },
                    onDeleteCustom = { viewModel.deleteCustomAccount(it) },
                    onCreateJournal = { showCreateJournal = true }
                )
            }
        }
    }

    if (showExpenseDialog) {
        QuickExpenseObligationDialog(
            state = state,
            viewModel = viewModel,
            initialExpenseAccountId = preselectedExpenseAccountId,
            onDismiss = { showExpenseDialog = false }
        )
    }

    if (showAddExpenseCategoryDialog) {
        QuickAddExpenseCategoryDialog(
            onDismiss = { showAddExpenseCategoryDialog = false },
            onSave = { name ->
                viewModel.createQuickExpenseAccount(name) { createdId ->
                    showAddExpenseCategoryDialog = false
                    preselectedExpenseAccountId = createdId
                    showExpenseDialog = true
                }
            }
        )
    }

    if (showSettleObligationDialog && accruedAcc != null) {
        val accruedBalance = state.accountBalances.find { it.account.id == accruedAcc.id }?.balance ?: 0.0
        SettleObligationDialog(
            state = state,
            accruedAccount = accruedAcc,
            accruedBalanceBase = accruedBalance,
            viewModel = viewModel,
            onDismiss = { showSettleObligationDialog = false }
        )
    }

    if (showCreateVoucher) {
        CreateVoucherDialog(
            state = state,
            viewModel = viewModel,
            initialType = voucherInitialType,
            onDismiss = { showCreateVoucher = false }
        )
    }

    if (showCreateJournal) {
        CreateManualJournalDialog(
            state = state,
            viewModel = viewModel,
            onDismiss = { showCreateJournal = false }
        )
    }

    if (showAddAccount) {
        AddAccountDialog(
            baseCurrency = state.settings.baseCurrency,
            onDismiss = { showAddAccount = false },
            onSave = { code, nameAr, nameEn, type, cur ->
                viewModel.addAccount(code, nameAr, nameEn, type, cur) { showAddAccount = false }
            }
        )
    }
}

// =================================================================================================
// TAB 0: SIMPLIFIED EXPENSES & OBLIGATIONS (DEDUCTS AUTOMATICALLY FROM PROFITS!)
// =================================================================================================

@Composable
private fun ExpensesAndObligationsTab(
    state: AppUiState,
    accruedAcc: AccountEntity?,
    onQuickAddExpense: (Long?) -> Unit,
    onAddExpenseCategory: () -> Unit,
    onSettleObligation: () -> Unit
) {
    val baseCur = state.settings.baseCurrency
    val income = state.incomeStatement
    val accMap = remember(state.accounts) { state.accounts.associateBy { it.id } }
    val operatingExpenseAccounts = remember(state.accounts) {
        state.accounts.filter {
            it.type == AccountType.EXPENSE &&
                it.code != SystemAccountCode.COGS &&
                it.code != SystemAccountCode.SALES_DISCOUNT
        }
    }
    val accruedBalance = remember(state.accountBalances, accruedAcc?.id) {
        if (accruedAcc == null) 0.0
        else state.accountBalances.find { it.account.id == accruedAcc.id }?.balance ?: 0.0
    }

    // 0 = الكل | 1 = مدفوع نقداً/بنك | 2 = التزام مستحق | 3 = تسديد التزامات
    var filterMode by remember { mutableStateOf(0) }

    val allExpenseAndObligationVouchers = remember(state.vouchers, accruedAcc?.id) {
        state.vouchers.filter { v ->
            v.type == VoucherType.EXPENSE ||
                (v.type == VoucherType.PAYMENT && accruedAcc != null && v.counterAccountId == accruedAcc.id)
        }
    }

    val filteredVouchers = remember(allExpenseAndObligationVouchers, filterMode, accruedAcc?.id) {
        when (filterMode) {
            1 -> allExpenseAndObligationVouchers.filter {
                it.type == VoucherType.EXPENSE && (accruedAcc == null || it.cashAccountId != accruedAcc.id)
            }
            2 -> allExpenseAndObligationVouchers.filter {
                it.type == VoucherType.EXPENSE && accruedAcc != null && it.cashAccountId == accruedAcc.id
            }
            3 -> allExpenseAndObligationVouchers.filter {
                it.type == VoucherType.PAYMENT && accruedAcc != null && it.counterAccountId == accruedAcc.id
            }
            else -> allExpenseAndObligationVouchers
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Profit Deduction Summary Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(listOf(EmeraldDeep, Color(0xFF0A4741))),
                            shape = RoundedCornerShape(20.dp)
                        )
                        .padding(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Calculate, contentDescription = null, tint = Color(0xFFFDE68A), modifier = Modifier.size(20.dp))
                                Text(
                                    "ملخص الأرباح بعد خصم المصاريف",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                            StatusBadge(
                                text = "هامش ${Formatters.formatNumber(income.profitMarginPercent)}%",
                                color = Color(0xFFFDE68A)
                            )
                        }

                        ProfitEquationLine(
                            label = "إجمالي ربح المبيعات (قبل المصاريف)",
                            value = Formatters.formatMoney(income.grossProfit, baseCur),
                            valueColor = Color(0xFF86EFAC)
                        )
                        ProfitEquationLine(
                            label = "− المصاريف والالتزامات المخصومة",
                            value = "− ${Formatters.formatMoney(income.totalOperatingExpenses, baseCur)}",
                            valueColor = Color(0xFFFCA5A5)
                        )
                        HorizontalDivider(color = Color.White.copy(alpha = 0.22f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "= صافي الربح الحقيقي",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                            Text(
                                Formatters.formatMoney(income.netProfit, baseCur),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (income.netProfit >= 0) Color(0xFF4ADE80) else Color(0xFFF87171)
                            )
                        }
                        Text(
                            "كل مصروف أو التزام تسجّله هنا يُخصم تلقائياً من صافي الربح مع الحفاظ على توازن الحسابات.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFCCFBF1)
                        )
                    }
                }
            }
        }

        // 2. Unpaid Accrued Obligations Banner (Only shown when accrued balance > 0)
        if (accruedBalance > 0.01 && accruedAcc != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = GoldSoft),
                    border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Schedule, contentDescription = null, tint = Color(0xFFB45309), modifier = Modifier.size(18.dp))
                                Text(
                                    "التزامات مستحقة لم تُدفع بعد",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF78350F)
                                )
                            }
                            Text(
                                "الإجمالي المتبقي للتسديد: ${Formatters.formatMoney(accruedBalance, baseCur)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF92400E)
                            )
                            Text(
                                "تم خصمها من الأرباح مسبقاً — وعند دفعها تُخصم من الصندوق فقط دون تكرار الخصم.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF92400E)
                            )
                        }
                        Button(
                            onClick = onSettleObligation,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB45309)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text("تسديد", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 3. 1-Tap Quick Expense / Obligation Shortcuts
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "تسجيل سريع لمصروف أو التزام (بضغطة واحدة):",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(operatingExpenseAccounts, key = { it.id }) { expAcc ->
                        val icon = expenseIconForCode(expAcc.code)
                        Surface(
                            shape = RoundedCornerShape(13.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .clip(RoundedCornerShape(13.dp))
                                .clickable { onQuickAddExpense(expAcc.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(icon, contentDescription = null, tint = LossRed, modifier = Modifier.size(16.dp))
                                Text(
                                    expAcc.nameAr,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    item {
                        Surface(
                            shape = RoundedCornerShape(13.dp),
                            color = EmeraldPrimary.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(13.dp))
                                .clickable(onClick = onAddExpenseCategory)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Default.AddCircleOutline, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(16.dp))
                                Text(
                                    "+ بند جديد",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Filter Pills
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val filters = listOf(
                    0 to "الكل (${allExpenseAndObligationVouchers.size})",
                    1 to "مدفوع الآن",
                    2 to "التزام مستحق",
                    3 to "تسديد التزامات"
                )
                items(filters) { (id, lbl) ->
                    FilterChip(
                        selected = filterMode == id,
                        onClick = { filterMode = id },
                        label = { Text(lbl) }
                    )
                }
            }
        }

        // 5. Recorded Expenses & Obligations Feed
        if (filteredVouchers.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.ReceiptLong,
                    title = "لا توجد مصاريف أو التزامات مسجلة هنا",
                    subtitle = "سجّل الإيجار، الرواتب، الكهرباء/المولدة، النقل، أو أي التزام شهري ليُخصم فوراً من صافي الأرباح.",
                    actionLabel = "إضافة مصروف / التزام",
                    onAction = { onQuickAddExpense(null) }
                )
            }
        } else {
            items(filteredVouchers, key = { it.id }) { v ->
                val isSettlement = v.type == VoucherType.PAYMENT && accruedAcc != null && v.counterAccountId == accruedAcc.id
                val isAccruedObligation = v.type == VoucherType.EXPENSE && accruedAcc != null && v.cashAccountId == accruedAcc.id
                val expenseAcc = accMap[v.counterAccountId]
                val sourceAcc = accMap[v.cashAccountId]

                val badgeText = when {
                    isSettlement -> "تسديد التزام"
                    isAccruedObligation -> "التزام مستحق (مخصوم من الربح)"
                    else -> "مصروف مدفوع"
                }
                val badgeColor = when {
                    isSettlement -> ProfitGreen
                    isAccruedObligation -> GoldAccent
                    else -> LossRed
                }
                val titleText = if (isSettlement) {
                    "تسديد التزامات مستحقة"
                } else {
                    expenseAcc?.nameAr ?: "مصروف تشغيلي"
                }

                Card(
                    shape = RoundedCornerShape(15.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(titleText, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(3.dp))
                                StatusBadge(text = badgeText, color = badgeColor)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${if (isSettlement) "" else "− "}${Formatters.formatMoney(v.amount, v.currency)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = badgeColor
                                )
                                Text(
                                    v.voucherNumber,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (v.description.isNotBlank()) {
                            Text(v.description, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = when {
                                    isSettlement -> "الدفع من: ${sourceAcc?.nameAr ?: "الصندوق"}"
                                    isAccruedObligation -> "مُسجّل كالتزام مستحق (${sourceAcc?.nameAr ?: "2103"})"
                                    else -> "مدفوع من: ${sourceAcc?.nameAr ?: "الصندوق"}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "${v.createdBy.ifBlank { "المدير" }} • ${Formatters.formatDate(v.dateMillis)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(78.dp)) }
    }
}

@Composable
private fun ProfitEquationLine(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Color(0xFFCCFBF1))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

private fun expenseIconForCode(code: String): ImageVector = when (code) {
    SystemAccountCode.RENT_EXPENSE -> Icons.Default.HomeWork
    SystemAccountCode.SALARIES_EXPENSE -> Icons.Default.Groups
    SystemAccountCode.UTILITIES_EXPENSE -> Icons.Default.Bolt
    SystemAccountCode.TRANSPORT_EXPENSE -> Icons.Default.LocalShipping
    SystemAccountCode.MAINTENANCE_EXPENSE -> Icons.Default.Build
    SystemAccountCode.MARKETING_EXPENSE -> Icons.Default.Campaign
    else -> Icons.Default.Payments
}

// =================================================================================================
// TAB 1: SIMPLIFIED CASH, RECEIPTS, PAYMENTS & TRANSFERS
// =================================================================================================

@Composable
private fun CashAndVouchersTab(
    state: AppUiState,
    accruedAccId: Long?,
    onCreateVoucherOfType: (String) -> Unit
) {
    val baseCur = state.settings.baseCurrency
    val accMap = remember(state.accounts) { state.accounts.associateBy { it.id } }

    val cashIqdBal = remember(state.accountBalances) {
        state.accountBalances.find { it.account.code == SystemAccountCode.CASH_IQD }?.balance ?: 0.0
    }
    val cashUsdBal = remember(state.accountBalances) {
        state.accountBalances.find { it.account.code == SystemAccountCode.CASH_USD }?.balance ?: 0.0
    }
    val bankBal = remember(state.accountBalances) {
        state.accountBalances.find { it.account.code == SystemAccountCode.BANK }?.balance ?: 0.0
    }

    val cashVouchers = remember(state.vouchers, accruedAccId) {
        state.vouchers.filter { v ->
            v.type != VoucherType.EXPENSE &&
                !(v.type == VoucherType.PAYMENT && accruedAccId != null && v.counterAccountId == accruedAccId)
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live Cash & Bank Strip
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "أرصدة الصناديق والبنك الحالية (معادل $baseCur)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                MetricSummaryStrip(
                    cells = listOf(
                        SummaryMetricCell("صندوق النقد", Formatters.formatCompactMoney(cashIqdBal, baseCur), EmeraldPrimary),
                        SummaryMetricCell("صندوق الدولار", Formatters.formatCompactMoney(cashUsdBal, baseCur), InfoBlue),
                        SummaryMetricCell("البنك / التحويل", Formatters.formatCompactMoney(bankBal, baseCur), GoldAccent)
                    )
                )
            }
        }

        // 3 Simple Action Tiles
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SimpleCashActionTile(
                    title = "قبض من عميل",
                    icon = Icons.Default.ArrowDownward,
                    color = ProfitGreen,
                    modifier = Modifier.weight(1f),
                    onClick = { onCreateVoucherOfType(VoucherType.RECEIPT) }
                )
                SimpleCashActionTile(
                    title = "دفع لمورد",
                    icon = Icons.Default.ArrowUpward,
                    color = InfoBlue,
                    modifier = Modifier.weight(1f),
                    onClick = { onCreateVoucherOfType(VoucherType.PAYMENT) }
                )
                SimpleCashActionTile(
                    title = "تحويل صندوق",
                    icon = Icons.Default.SwapHoriz,
                    color = GoldAccent,
                    modifier = Modifier.weight(1f),
                    onClick = { onCreateVoucherOfType(VoucherType.TRANSFER) }
                )
            }
        }

        if (cashVouchers.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.AccountBalanceWallet,
                    title = "لا توجد سندات قبض أو دفع بعد",
                    subtitle = "استخدم الأزرار أعلاه لاستلام دفعة من عميل، دفع لمورد/مستورد، أو التحويل بين الصناديق والبنك.",
                    actionLabel = "استلام من عميل",
                    onAction = { onCreateVoucherOfType(VoucherType.RECEIPT) }
                )
            }
        } else {
            items(cashVouchers, key = { it.id }) { v ->
                val badgeColor = when (v.type) {
                    VoucherType.RECEIPT -> ProfitGreen
                    VoucherType.PAYMENT -> InfoBlue
                    else -> GoldAccent
                }
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(v.voucherNumber, fontWeight = FontWeight.Bold)
                                StatusBadge(text = VoucherType.labelAr(v.type), color = badgeColor)
                            }
                            Text(
                                Formatters.formatMoney(v.amount, v.currency),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        if (v.contactName.isNotBlank()) {
                            Text(
                                text = "${if (v.type == VoucherType.RECEIPT) "العميل" else "المورد/المستورد"}: ${v.contactName}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (v.description.isNotBlank()) {
                            Text(v.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${accMap[v.cashAccountId]?.nameAr ?: ""} ↔ ${accMap[v.counterAccountId]?.nameAr ?: ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                Formatters.formatDate(v.dateMillis),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(78.dp)) }
    }
}

@Composable
private fun SimpleCashActionTile(
    title: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = color.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.28f)),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// =================================================================================================
// TAB 2: ADVANCED DOUBLE-ENTRY ACCOUNTING (CHART OF ACCOUNTS + JOURNAL ENTRIES)
// =================================================================================================

@Composable
private fun AdvancedAccountingTab(
    state: AppUiState,
    subTab: Int,
    onSelectSubTab: (Int) -> Unit,
    onSelectAccount: (AccountEntity) -> Unit,
    onDeleteCustom: (Long) -> Unit,
    onCreateJournal: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = subTab == 0,
                        onClick = { onSelectSubTab(0) },
                        label = { Text("شجرة الحسابات (${state.accounts.size})") },
                        leadingIcon = { Icon(Icons.Default.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = subTab == 1,
                        onClick = { onSelectSubTab(1) },
                        label = { Text("القيود اليومية (${state.journalEntries.size})") },
                        leadingIcon = { Icon(Icons.Default.Book, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    "للمحاسبين والمراجعة المتقدمة: جميع القيود المزدوجة تُرحّل تلقائياً من الفواتير والمصاريف والسندات.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (subTab == 0) {
            ChartOfAccountsTabContent(
                state = state,
                onSelectAccount = onSelectAccount,
                onDeleteCustom = onDeleteCustom
            )
        } else {
            JournalEntriesTabContent(
                state = state,
                onCreateJournal = onCreateJournal
            )
        }
    }
}

@Composable
private fun JournalEntriesTabContent(state: AppUiState, onCreateJournal: () -> Unit) {
    val accMap = remember(state.accounts) { state.accounts.associateBy { it.id } }
    val linesByEntry = remember(state.journalLines) { state.journalLines.groupBy { it.entryId } }
    val baseCur = state.settings.baseCurrency

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state.journalEntries.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Book,
                    title = "دفتر اليومية فارغ",
                    subtitle = "يتم تسجيل القيود المزدوجة تلقائياً مع كل فاتورة ومصروف وسند، ويمكنك إضافة قيود يدوية مركّبة.",
                    actionLabel = "إضافة قيد يومي",
                    onAction = onCreateJournal
                )
            }
        }
        items(state.journalEntries, key = { it.id }) { entry ->
            val entryLines = linesByEntry[entry.id].orEmpty()
            val totalDr = entryLines.sumOf { it.debit }
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.entryNumber, fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                            if (entry.isReversed) StatusBadge("معكوس", Color.Gray)
                        }
                        Text(Formatters.formatDate(entry.dateMillis), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(entry.description, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    entryLines.forEach { line ->
                        val acc = accMap[line.accountId]
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "${acc?.code ?: ""} ${acc?.nameAr ?: ""}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            if (line.debit > 0.0) {
                                Text(
                                    "مدين: ${Formatters.formatMoney(line.debit, baseCur)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ProfitGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                Text(
                                    "دائن: ${Formatters.formatMoney(line.credit, baseCur)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InfoBlue,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "الإجمالي المتوازن: ${Formatters.formatMoney(totalDr, baseCur)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun ChartOfAccountsTabContent(
    state: AppUiState,
    onSelectAccount: (AccountEntity) -> Unit,
    onDeleteCustom: (Long) -> Unit
) {
    val baseCur = state.settings.baseCurrency
    val grouped = remember(state.accountBalances) {
        listOf(AccountType.ASSET, AccountType.LIABILITY, AccountType.EQUITY, AccountType.REVENUE, AccountType.EXPENSE)
            .map { type -> type to state.accountBalances.filter { it.account.type == type } }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        grouped.forEach { (type, list) ->
            item {
                val typeTotal = list.sumOf { it.balance }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmeraldDeep.copy(alpha = 0.1f),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(AccountType.labelAr(type), fontWeight = FontWeight.Bold, color = EmeraldDeep)
                        Text(Formatters.formatMoney(typeTotal, baseCur), fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                    }
                }
            }
            items(list, key = { it.account.id }) { ab ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectAccount(ab.account) },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(ab.account.code, style = MaterialTheme.typography.labelLarge, color = EmeraldPrimary, fontWeight = FontWeight.Bold)
                                Text(ab.account.nameAr, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            }
                            Text(
                                "اضغط لعرض دفتر الأستاذ",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                Formatters.formatMoney(ab.balance, baseCur),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (ab.balance >= 0) MaterialTheme.colorScheme.onSurface else LossRed
                            )
                            if (!ab.account.isSystem) {
                                IconButton(onClick = { onDeleteCustom(ab.account.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "حذف", tint = LossRed, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountLedgerScreen(
    account: AccountEntity,
    state: AppUiState,
    viewModel: AccountingViewModel,
    onBack: () -> Unit
) {
    val rows = remember(account.id, state.journalEntries, state.journalLines) {
        viewModel.computeAccountLedger(account)
    }
    val baseCur = state.settings.baseCurrency
    val finalBal = rows.lastOrNull()?.runningBalance ?: 0.0

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("دفتر الأستاذ: ${account.code} - ${account.nameAr}", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.background)) {
            Surface(color = EmeraldLight, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text(AccountType.labelAr(account.type), style = MaterialTheme.typography.labelMedium, color = EmeraldDeep)
                        Text("عدد الحركات: ${rows.size}", style = MaterialTheme.typography.bodySmall, color = EmeraldDeep)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("الرصيد الحالي", style = MaterialTheme.typography.labelSmall, color = EmeraldDeep)
                        Text(Formatters.formatMoney(finalBal, baseCur), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = EmeraldDeep)
                    }
                }
            }
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (rows.isEmpty()) {
                    item {
                        EmptyStateCard(Icons.Default.Book, "لا توجد حركات على هذا الحساب", "ستظهر هنا كافة القيود المرحلة لهذا الحساب مع الرصيد التراكمي.")
                    }
                }
                items(rows) { row ->
                    Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${row.entryNumber} • ${Formatters.formatDate(row.dateMillis)}", style = MaterialTheme.typography.labelSmall, color = EmeraldPrimary, fontWeight = FontWeight.Bold)
                                Text("الرصيد: ${Formatters.formatMoney(row.runningBalance, baseCur)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(row.memo, style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                if (row.debit > 0) Text("مدين: ${Formatters.formatMoney(row.debit, baseCur)}", style = MaterialTheme.typography.labelSmall, color = ProfitGreen)
                                if (row.credit > 0) Text("دائن: ${Formatters.formatMoney(row.credit, baseCur)}", style = MaterialTheme.typography.labelSmall, color = InfoBlue)
                            }
                        }
                    }
                }
            }
        }
    }
}

// =================================================================================================
// DIALOGS: QUICK EXPENSE/OBLIGATION, ADD EXPENSE CATEGORY, SETTLE OBLIGATION, VOUCHER, JOURNAL
// =================================================================================================

@Composable
private fun QuickExpenseObligationDialog(
    state: AppUiState,
    viewModel: AccountingViewModel,
    initialExpenseAccountId: Long?,
    onDismiss: () -> Unit
) {
    val expenseAccounts = remember(state.accounts) {
        state.accounts.filter {
            it.type == AccountType.EXPENSE &&
                it.code != SystemAccountCode.COGS &&
                it.code != SystemAccountCode.SALES_DISCOUNT
        }
    }
    val cashAccounts = remember(state.accounts) {
        state.accounts.filter {
            it.code in listOf(SystemAccountCode.CASH_IQD, SystemAccountCode.CASH_USD, SystemAccountCode.BANK)
        }
    }
    val accruedAccount = remember(state.accounts) {
        state.accounts.find { it.code == SystemAccountCode.ACCRUED_EXPENSES }
    }

    var selectedExpenseId by remember(initialExpenseAccountId, expenseAccounts) {
        mutableStateOf(initialExpenseAccountId ?: expenseAccounts.firstOrNull()?.id)
    }
    val selectedExpense = expenseAccounts.find { it.id == selectedExpenseId } ?: expenseAccounts.firstOrNull()

    var isAccruedObligation by remember { mutableStateOf(false) } // false = مدفوع الآن, true = التزام مستحق
    var selectedCashAcc by remember { mutableStateOf(cashAccounts.firstOrNull()) }
    var currency by remember { mutableStateOf(state.settings.baseCurrency) }
    var amountText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var showInlineAddCategory by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تسجيل مصروف أو التزام", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "يُخصم هذا المبلغ فوراً من صافي الأرباح ويُزامَن مع بقية الأجهزة تلقائياً.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (expenseAccounts.isNotEmpty()) {
                    DropdownPickerField(
                        label = "نوع المصروف / الالتزام *",
                        selectedText = selectedExpense?.nameAr ?: "اختر البند...",
                        options = expenseAccounts,
                        itemLabel = { it.nameAr },
                        onSelect = { selectedExpenseId = it.id }
                    )
                }

                TextButton(
                    onClick = { showInlineAddCategory = true },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إضافة بند مصروف جديد (مثل: مولدة، إنترنت...)", style = MaterialTheme.typography.labelMedium)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("المبلغ *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    DropdownPickerField(
                        label = "العملة",
                        selectedText = currency,
                        options = listOf(state.settings.baseCurrency, state.settings.secondaryCurrency).distinct(),
                        itemLabel = { it },
                        onSelect = { currency = it },
                        modifier = Modifier.weight(1f)
                    )
                }

                Text("طريقة الدفع / الالتزام:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !isAccruedObligation,
                        onClick = { isAccruedObligation = false },
                        label = { Text("مدفوع الآن") },
                        modifier = Modifier.weight(1f)
                    )
                    if (accruedAccount != null) {
                        FilterChip(
                            selected = isAccruedObligation,
                            onClick = { isAccruedObligation = true },
                            label = { Text("التزام مستحق لاحقاً") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (!isAccruedObligation && cashAccounts.isNotEmpty()) {
                    DropdownPickerField(
                        label = "الدفع من صندوق / بنك",
                        selectedText = selectedCashAcc?.nameAr ?: "",
                        options = cashAccounts,
                        itemLabel = { it.nameAr },
                        onSelect = { selectedCashAcc = it }
                    )
                } else if (isAccruedObligation) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = GoldSoft,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "سيُخصم من صافي الربح الآن دون إنقاص الصندوق، ويظهر ضمن «الالتزامات المستحقة» لتسديده لاحقاً بضغطة زر.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF92400E),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("وصف / ملاحظة (اختياري)") },
                    placeholder = { Text("مثال: إيجار شهر 12 / راتب موظف / صيانة...") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = LossRed),
                onClick = {
                    val amt = amountText.toDoubleOrNull()?.takeIf { it > 0 } ?: return@Button
                    val expAcc = selectedExpense ?: return@Button
                    val sourceAcc = if (isAccruedObligation) accruedAccount else selectedCashAcc
                    if (sourceAcc == null) return@Button
                    val desc = note.trim().ifBlank {
                        if (isAccruedObligation) "التزام مستحق: ${expAcc.nameAr}" else expAcc.nameAr
                    }
                    viewModel.createVoucher(
                        type = VoucherType.EXPENSE,
                        dateMillis = System.currentTimeMillis(),
                        contactId = null,
                        contactName = "",
                        invoiceId = null,
                        installmentId = null,
                        cashAccountId = sourceAcc.id,
                        counterAccountId = expAcc.id,
                        amount = amt,
                        currency = currency,
                        exchangeRate = state.settings.exchangeRate,
                        description = desc,
                        onSuccess = onDismiss
                    )
                }
            ) { Text("حفظ وخصم من الأرباح") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )

    if (showInlineAddCategory) {
        QuickAddExpenseCategoryDialog(
            onDismiss = { showInlineAddCategory = false },
            onSave = { name ->
                viewModel.createQuickExpenseAccount(name) { createdId ->
                    selectedExpenseId = createdId
                    showInlineAddCategory = false
                }
            }
        )
    }
}

@Composable
private fun QuickAddExpenseCategoryDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة بند مصروف / التزام جديد", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "أدخل اسم البند فقط وسيقوم النظام بإنشاء حسابه وتفعيله في التقارير تلقائياً.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم البند (مثال: مولدة كهرباء، إنترنت، ضيافة...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = { onSave(name.trim()) }
            ) { Text("إضافة البند") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun SettleObligationDialog(
    state: AppUiState,
    accruedAccount: AccountEntity,
    accruedBalanceBase: Double,
    viewModel: AccountingViewModel,
    onDismiss: () -> Unit
) {
    val cashAccounts = remember(state.accounts) {
        state.accounts.filter {
            it.code in listOf(SystemAccountCode.CASH_IQD, SystemAccountCode.CASH_USD, SystemAccountCode.BANK)
        }
    }
    var selectedCash by remember { mutableStateOf(cashAccounts.firstOrNull()) }
    var amountText by remember { mutableStateOf(Formatters.formatNumber(accruedBalanceBase).replace(",", "")) }
    var currency by remember { mutableStateOf(state.settings.baseCurrency) }
    var note by remember { mutableStateOf("تسديد التزامات مستحقة") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تسديد التزام مستحق", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "إجمالي الالتزامات المستحقة حالياً: ${Formatters.formatMoney(accruedBalanceBase, state.settings.baseCurrency)}. لن يتكرر خصم هذا المبلغ من الأرباح، بل سيُخصم من الصندوق فقط.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (cashAccounts.isNotEmpty()) {
                    DropdownPickerField(
                        label = "الدفع من صندوق / بنك",
                        selectedText = selectedCash?.nameAr ?: "",
                        options = cashAccounts,
                        itemLabel = { it.nameAr },
                        onSelect = { selectedCash = it }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("المبلغ المدفوع *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    DropdownPickerField(
                        label = "العملة",
                        selectedText = currency,
                        options = listOf(state.settings.baseCurrency, state.settings.secondaryCurrency).distinct(),
                        itemLabel = { it },
                        onSelect = { currency = it },
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("ملاحظة التسديد") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep),
                onClick = {
                    val amt = amountText.toDoubleOrNull()?.takeIf { it > 0 } ?: return@Button
                    val cashAcc = selectedCash ?: return@Button
                    viewModel.createVoucher(
                        type = VoucherType.PAYMENT,
                        dateMillis = System.currentTimeMillis(),
                        contactId = null,
                        contactName = "",
                        invoiceId = null,
                        installmentId = null,
                        cashAccountId = cashAcc.id,
                        counterAccountId = accruedAccount.id,
                        amount = amt,
                        currency = currency,
                        exchangeRate = state.settings.exchangeRate,
                        description = note.trim().ifBlank { "تسديد التزامات مستحقة" },
                        onSuccess = onDismiss
                    )
                }
            ) { Text("تأكيد التسديد") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun CreateVoucherDialog(
    state: AppUiState,
    viewModel: AccountingViewModel,
    initialType: String = VoucherType.RECEIPT,
    onDismiss: () -> Unit
) {
    val cashAccounts = remember(state.accounts) {
        state.accounts.filter { it.code in listOf(SystemAccountCode.CASH_IQD, SystemAccountCode.CASH_USD, SystemAccountCode.BANK) }
    }
    val expenseAccounts = remember(state.accounts) {
        state.accounts.filter { it.type == AccountType.EXPENSE && it.code != SystemAccountCode.COGS }
    }

    var type by remember(initialType) { mutableStateOf(initialType) }
    var selectedContact by remember { mutableStateOf<ContactEntity?>(null) }
    var cashAcc by remember { mutableStateOf(cashAccounts.firstOrNull()) }
    var counterAcc by remember { mutableStateOf<AccountEntity?>(expenseAccounts.firstOrNull()) }
    var transferTargetAcc by remember { mutableStateOf(cashAccounts.lastOrNull()) }
    var currency by remember { mutableStateOf(state.settings.baseCurrency) }
    var amountText by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }

    val matchingContacts = remember(state.contacts, type) {
        when (type) {
            VoucherType.RECEIPT -> state.contacts.filter { it.type == ContactType.CUSTOMER }
            VoucherType.PAYMENT -> state.contacts.filter { ContactType.isVendor(it.type) }
            else -> emptyList()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("سند مالي (قبض / صرف / تحويل)", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        VoucherType.RECEIPT to "قبض",
                        VoucherType.PAYMENT to "صرف",
                        VoucherType.EXPENSE to "مصروف",
                        VoucherType.TRANSFER to "تحويل"
                    ).forEach { (vType, lbl) ->
                        FilterChip(
                            selected = type == vType,
                            onClick = {
                                type = vType
                                selectedContact = null
                            },
                            label = { Text(lbl) }
                        )
                    }
                }

                if (type == VoucherType.RECEIPT || type == VoucherType.PAYMENT) {
                    DropdownPickerField(
                        label = if (type == VoucherType.RECEIPT) "العميل" else "المورد / المستورد",
                        selectedText = selectedContact?.name ?: "اختر جهة...",
                        options = matchingContacts,
                        itemLabel = { "${it.name} (رصيد: ${Formatters.formatCompactMoney(it.balanceBase, state.settings.baseCurrency)})" },
                        onSelect = { selectedContact = it }
                    )
                }

                if (type == VoucherType.EXPENSE && expenseAccounts.isNotEmpty()) {
                    DropdownPickerField(
                        label = "بند المصروف",
                        selectedText = counterAcc?.nameAr ?: "",
                        options = expenseAccounts,
                        itemLabel = { it.nameAr },
                        onSelect = { counterAcc = it }
                    )
                }

                if (cashAccounts.isNotEmpty()) {
                    DropdownPickerField(
                        label = if (type == VoucherType.TRANSFER) "من صندوق / بنك" else "الصندوق / البنك",
                        selectedText = cashAcc?.nameAr ?: "",
                        options = cashAccounts,
                        itemLabel = { it.nameAr },
                        onSelect = { cashAcc = it }
                    )
                }

                if (type == VoucherType.TRANSFER && cashAccounts.isNotEmpty()) {
                    DropdownPickerField(
                        label = "إلى صندوق / بنك",
                        selectedText = transferTargetAcc?.nameAr ?: "",
                        options = cashAccounts,
                        itemLabel = { it.nameAr },
                        onSelect = { transferTargetAcc = it }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it },
                        label = { Text("المبلغ *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                    DropdownPickerField(
                        label = "العملة",
                        selectedText = currency,
                        options = listOf(state.settings.baseCurrency, state.settings.secondaryCurrency).distinct(),
                        itemLabel = { it },
                        onSelect = { currency = it },
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("البيان / الوصف") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val amt = amountText.toDoubleOrNull()?.takeIf { it > 0 } ?: return@Button
                val fromCash = cashAcc ?: return@Button
                val resolvedCounter = when (type) {
                    VoucherType.RECEIPT -> state.accounts.find { it.code == SystemAccountCode.ACCOUNTS_RECEIVABLE }
                    VoucherType.PAYMENT -> state.accounts.find { it.code == SystemAccountCode.ACCOUNTS_PAYABLE }
                    VoucherType.EXPENSE -> counterAcc
                    VoucherType.TRANSFER -> transferTargetAcc
                    else -> null
                } ?: return@Button
                if (type == VoucherType.TRANSFER && fromCash.id == resolvedCounter.id) {
                    viewModel.emitMessage("اختر حسابين مختلفين للتحويل")
                    return@Button
                }
                viewModel.createVoucher(
                    type = type,
                    dateMillis = System.currentTimeMillis(),
                    contactId = selectedContact?.id,
                    contactName = selectedContact?.name ?: "",
                    invoiceId = null,
                    installmentId = null,
                    cashAccountId = fromCash.id,
                    counterAccountId = resolvedCounter.id,
                    amount = amt,
                    currency = currency,
                    exchangeRate = state.settings.exchangeRate,
                    description = description,
                    onSuccess = onDismiss
                )
            }) { Text("ترحيل السند") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun CreateManualJournalDialog(
    state: AppUiState,
    viewModel: AccountingViewModel,
    onDismiss: () -> Unit
) {
    data class EditableLine(
        val account: AccountEntity,
        val debitText: String = "",
        val creditText: String = "",
        val memo: String = ""
    )

    var description by remember { mutableStateOf("") }
    val defaultAcc1 = state.accounts.firstOrNull()
    val defaultAcc2 = state.accounts.getOrNull(1) ?: defaultAcc1
    val lines = remember {
        mutableStateListOf<EditableLine>().apply {
            if (defaultAcc1 != null) add(EditableLine(defaultAcc1))
            if (defaultAcc2 != null) add(EditableLine(defaultAcc2))
        }
    }

    val totalDebit = AccountingCalculator.round2(lines.sumOf { it.debitText.toDoubleOrNull() ?: 0.0 })
    val totalCredit = AccountingCalculator.round2(lines.sumOf { it.creditText.toDoubleOrNull() ?: 0.0 })
    val diff = AccountingCalculator.round2(abs(totalDebit - totalCredit))
    val balanced = totalDebit > 0.0 && diff < 0.01

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("قيد يومي يدوي (قيد مزدوج)", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("وصف القيد *") },
                    modifier = Modifier.fillMaxWidth()
                )

                lines.forEachIndexed { idx, line ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Text("الطرف #${idx + 1}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                if (lines.size > 2) {
                                    IconButton(onClick = { lines.removeAt(idx) }, modifier = Modifier.size(24.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = null, tint = LossRed, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            DropdownPickerField(
                                label = "الحساب",
                                selectedText = "${line.account.code} - ${line.account.nameAr}",
                                options = state.accounts,
                                itemLabel = { "${it.code} - ${it.nameAr}" },
                                onSelect = { lines[idx] = line.copy(account = it) }
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = line.debitText,
                                    onValueChange = { lines[idx] = line.copy(debitText = it, creditText = if (it.isNotBlank()) "" else line.creditText) },
                                    label = { Text("مدين") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = line.creditText,
                                    onValueChange = { lines[idx] = line.copy(creditText = it, debitText = if (it.isNotBlank()) "" else line.debitText) },
                                    label = { Text("دائن") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                TextButton(
                    onClick = { if (defaultAcc1 != null) lines.add(EditableLine(defaultAcc1)) }
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إضافة طرف آخر للقيد المركب")
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (balanced) ProfitGreenBg else LossRedBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            "المدين: ${Formatters.formatMoney(totalDebit, state.settings.baseCurrency)} | الدائن: ${Formatters.formatMoney(totalCredit, state.settings.baseCurrency)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (balanced) ProfitGreen else LossRed
                        )
                        Text(
                            if (balanced) "القيد متوازن وجاهز للترحيل ✓" else "الفرق: ${Formatters.formatMoney(diff, state.settings.baseCurrency)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (balanced) ProfitGreen else LossRed
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = balanced && description.isNotBlank(),
                onClick = {
                    val drafts = lines.mapNotNull { l ->
                        val dr = l.debitText.toDoubleOrNull() ?: 0.0
                        val cr = l.creditText.toDoubleOrNull() ?: 0.0
                        if (dr <= 0.0 && cr <= 0.0) null
                        else JournalLineDraft(
                            accountId = l.account.id,
                            debit = dr,
                            credit = cr,
                            foreignAmount = if (dr > 0) dr else cr,
                            currency = state.settings.baseCurrency,
                            memo = l.memo.ifBlank { description }
                        )
                    }
                    viewModel.postManualJournal(
                        dateMillis = System.currentTimeMillis(),
                        description = description,
                        currency = state.settings.baseCurrency,
                        exchangeRate = state.settings.exchangeRate,
                        lines = drafts,
                        onSuccess = onDismiss
                    )
                }
            ) { Text("ترحيل القيد") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun AddAccountDialog(
    baseCurrency: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String) -> Unit
) {
    var code by remember { mutableStateOf("") }
    var nameAr by remember { mutableStateOf("") }
    var nameEn by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(AccountType.EXPENSE) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة حساب جديد للشجرة", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("رمز الحساب * (مثال: 5210)") }, singleLine = true)
                OutlinedTextField(value = nameAr, onValueChange = { nameAr = it }, label = { Text("اسم الحساب بالعربي *") }, singleLine = true)
                OutlinedTextField(value = nameEn, onValueChange = { nameEn = it }, label = { Text("الاسم بالإنجليزي (اختياري)") }, singleLine = true)
                DropdownPickerField(
                    label = "تصنيف الحساب",
                    selectedText = AccountType.labelAr(type),
                    options = listOf(AccountType.ASSET, AccountType.LIABILITY, AccountType.EQUITY, AccountType.REVENUE, AccountType.EXPENSE),
                    itemLabel = { AccountType.labelAr(it) },
                    onSelect = { type = it }
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(code, nameAr, nameEn, type, baseCurrency) }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
