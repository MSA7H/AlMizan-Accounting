package com.almizan.accounting.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.domain.JournalLineDraft
import com.almizan.accounting.ui.components.DropdownPickerField
import com.almizan.accounting.ui.components.EmptyStateCard
import com.almizan.accounting.ui.components.StatusBadge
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
    initialTab: Int = 0
) {
    val canFullAccounting = UserRole.canAccessAccounting(state.activeUser?.role ?: UserRole.ADMIN)
    var selectedTab by remember(initialTab, canFullAccounting) {
        mutableStateOf(if (canFullAccounting) initialTab.coerceIn(0, 2) else 0)
    }
    var showCreateVoucher by remember { mutableStateOf(false) }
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("المحاسبة والسندات والقيود", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White
                )
            )
        },
        floatingActionButton = {
            when (selectedTab) {
                0 -> ExtendedFloatingActionButton(
                    onClick = { showCreateVoucher = true },
                    containerColor = EmeraldDeep,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("سند جديد") }
                )
                1 -> if (canFullAccounting) {
                    ExtendedFloatingActionButton(
                        onClick = { showCreateJournal = true },
                        containerColor = EmeraldDeep,
                        contentColor = Color.White,
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        text = { Text("قيد يومي") }
                    )
                }
                2 -> if (canFullAccounting) {
                    ExtendedFloatingActionButton(
                        onClick = { showAddAccount = true },
                        containerColor = EmeraldDeep,
                        contentColor = Color.White,
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        text = { Text("حساب جديد") }
                    )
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
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("السندات (${state.vouchers.size})") })
                if (canFullAccounting) {
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("القيود (${state.journalEntries.size})") })
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("شجرة الحسابات") })
                }
            }

            when (selectedTab) {
                0 -> VouchersTabContent(state = state, onCreateVoucher = { showCreateVoucher = true })
                1 -> JournalEntriesTabContent(state = state, onCreateJournal = { showCreateJournal = true })
                2 -> ChartOfAccountsTabContent(
                    state = state,
                    onSelectAccount = { ledgerAccount = it },
                    onDeleteCustom = { viewModel.deleteCustomAccount(it) }
                )
            }
        }
    }

    if (showCreateVoucher) {
        CreateVoucherDialog(
            state = state,
            viewModel = viewModel,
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

@Composable
private fun VouchersTabContent(state: AppUiState, onCreateVoucher: () -> Unit) {
    val accMap = remember(state.accounts) { state.accounts.associateBy { it.id } }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state.vouchers.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Payment,
                    title = "لا توجد سندات بعد",
                    subtitle = "سجّل سندات القبض، سندات الصرف، المصاريف اليومية، والتحويلات بين الصناديق والبنك.",
                    actionLabel = "إضافة سند جديد",
                    onAction = onCreateVoucher
                )
            }
        }
        items(state.vouchers, key = { it.id }) { v ->
            val badgeColor = when (v.type) {
                VoucherType.RECEIPT -> ProfitGreen
                VoucherType.PAYMENT -> InfoBlue
                VoucherType.EXPENSE -> LossRed
                else -> GoldAccent
            }
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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
                    Text(v.description, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${accMap[v.cashAccountId]?.nameAr ?: ""} ↔ ${accMap[v.counterAccountId]?.nameAr ?: ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(Formatters.formatDate(v.dateMillis), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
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
                    subtitle = "يتم تسجيل القيود المزدوجة تلقائياً مع كل فاتورة وسند، ويمكنك إضافة قيود يدوية مركّبة.",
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

@Composable
private fun CreateVoucherDialog(
    state: AppUiState,
    viewModel: AccountingViewModel,
    onDismiss: () -> Unit
) {
    val cashAccounts = remember(state.accounts) {
        state.accounts.filter { it.code in listOf(SystemAccountCode.CASH_IQD, SystemAccountCode.CASH_USD, SystemAccountCode.BANK) }
    }
    val expenseAccounts = remember(state.accounts) {
        state.accounts.filter { it.type == AccountType.EXPENSE && it.code != SystemAccountCode.COGS }
    }

    var type by remember { mutableStateOf(VoucherType.RECEIPT) }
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
        title = { Text("إنشاء سند مالي", fontWeight = FontWeight.Bold) },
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
                        label = if (type == VoucherType.RECEIPT) "العميل" else "المورد",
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
                        itemLabel = { "${it.code} - ${it.nameAr}" },
                        onSelect = { counterAcc = it }
                    )
                }

                if (cashAccounts.isNotEmpty()) {
                    DropdownPickerField(
                        label = if (type == VoucherType.TRANSFER) "من صندوق / بنك" else "الصندوق / البنك",
                        selectedText = cashAcc?.nameAr ?: "",
                        options = cashAccounts,
                        itemLabel = { "${it.code} - ${it.nameAr}" },
                        onSelect = { cashAcc = it }
                    )
                }

                if (type == VoucherType.TRANSFER && cashAccounts.isNotEmpty()) {
                    DropdownPickerField(
                        label = "إلى صندوق / بنك",
                        selectedText = transferTargetAcc?.nameAr ?: "",
                        options = cashAccounts,
                        itemLabel = { "${it.code} - ${it.nameAr}" },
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
