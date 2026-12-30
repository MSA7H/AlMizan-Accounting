package com.almizan.accounting.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.*
import com.almizan.accounting.util.SyncCodec
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class SyncUiStatus(
    val deviceId: String = "",
    val isSyncing: Boolean = false,
    val pendingCount: Int = 0,
    val lastSyncAtMillis: Long = 0L,
    val lastStatusText: String = "",
    val hasError: Boolean = false
)

data class AppUiState(
    val isReady: Boolean = false,
    val settings: CompanySettingsEntity = CompanySettingsEntity(),
    val users: List<UserEntity> = emptyList(),
    val activeUser: UserEntity? = null,
    val isUnlocked: Boolean = true,
    val syncStatus: SyncUiStatus = SyncUiStatus(),
    val accounts: List<AccountEntity> = emptyList(),
    val accountBalances: List<AccountBalance> = emptyList(),
    val journalEntries: List<JournalEntryEntity> = emptyList(),
    val journalLines: List<JournalLineEntity> = emptyList(),
    val contacts: List<ContactEntity> = emptyList(),
    val products: List<ProductEntity> = emptyList(),
    val invoices: List<InvoiceEntity> = emptyList(),
    val invoiceItems: List<InvoiceItemEntity> = emptyList(),
    val vouchers: List<VoucherEntity> = emptyList(),
    val installments: List<InstallmentEntity> = emptyList(),
    val stockMovements: List<StockMovementEntity> = emptyList(),
    val dashboard: DashboardSummary = DashboardSummary(),
    val trialBalance: TrialBalanceReport = TrialBalanceReport(emptyList(), 0.0, 0.0, 0.0, 0.0, true),
    val incomeStatement: IncomeStatementReport = IncomeStatementReport(null, null, emptyList(), emptyList(), emptyList(), 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
    val balanceSheet: BalanceSheetReport = BalanceSheetReport(null, emptyList(), emptyList(), emptyList(), 0.0, 0.0, 0.0, 0.0, true)
)

class AccountingViewModel(private val repo: AccountingRepository) : ViewModel() {

    private val _activeUser = MutableStateFlow<UserEntity?>(null)
    private val _isUnlocked = MutableStateFlow(true)
    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _message.asSharedFlow()

    private val _isInitialized = MutableStateFlow(false)
    private val _syncMeta = MutableStateFlow(
        SyncUiStatus(
            deviceId = repo.deviceStore?.deviceId ?: "LOCAL",
            lastSyncAtMillis = repo.deviceStore?.lastSyncAtMillis ?: 0L
        )
    )
    private val syncMutex = Mutex()

    init {
        viewModelScope.launch {
            repo.ensureInitialized()
            val settings = repo.getSettings()
            val users = repo.usersFlow.first()
            val savedUsername = repo.deviceStore?.activeUsername.orEmpty()
            val defaultAdmin = users.firstOrNull { it.username.equals(savedUsername, ignoreCase = true) && it.isActive }
                ?: users.firstOrNull { it.role == UserRole.ADMIN && it.isActive }
                ?: users.firstOrNull()
            _activeUser.value = defaultAdmin
            if (defaultAdmin != null) {
                repo.deviceStore?.activeUsername = defaultAdmin.username
            }
            _isUnlocked.value = !settings.pinEnabled
            _isInitialized.value = true

            // Real-time background sync loop (every 4 seconds when sync is enabled)
            while (isActive) {
                delay(4_000L)
                val cfg = repo.getSettings()
                if (cfg.syncEnabled) {
                    syncNow(silent = true)
                }
            }
        }
    }

    private data class CoreLedgerBundle(
        val accounts: List<AccountEntity>,
        val entries: List<JournalEntryEntity>,
        val lines: List<JournalLineEntity>,
        val settings: CompanySettingsEntity,
        val users: List<UserEntity>
    )

    private data class CommercialBundle(
        val contacts: List<ContactEntity>,
        val products: List<ProductEntity>,
        val invoices: List<InvoiceEntity>,
        val invoiceItems: List<InvoiceItemEntity>,
        val vouchers: List<VoucherEntity>
    )

    private data class ExtraBundle(
        val installments: List<InstallmentEntity>,
        val stockMovements: List<StockMovementEntity>,
        val activeUser: UserEntity?,
        val isUnlocked: Boolean,
        val ready: Boolean
    )

    private val ledgerBundleFlow = combine(
        repo.accountsFlow,
        repo.journalEntriesFlow,
        repo.journalLinesFlow,
        repo.settingsFlow,
        repo.usersFlow
    ) { accounts, entries, lines, settings, users ->
        CoreLedgerBundle(accounts, entries, lines, settings ?: CompanySettingsEntity(), users)
    }

    private val commercialBundleFlow = combine(
        repo.contactsFlow,
        repo.productsFlow,
        repo.invoicesFlow,
        repo.invoiceItemsFlow,
        repo.vouchersFlow
    ) { contacts, products, invoices, items, vouchers ->
        CommercialBundle(contacts, products, invoices, items, vouchers)
    }

    private val extraBundleFlow = combine(
        repo.installmentsFlow,
        repo.stockMovementsFlow,
        _activeUser,
        _isUnlocked,
        _isInitialized
    ) { installments, movements, activeUser, unlocked, ready ->
        ExtraBundle(installments, movements, activeUser, unlocked, ready)
    }

    private val syncStatusFlow = combine(
        _syncMeta,
        repo.pendingSyncCountFlow
    ) { meta, pending ->
        meta.copy(
            deviceId = repo.deviceStore?.deviceId ?: meta.deviceId,
            pendingCount = pending
        )
    }

    val uiState: StateFlow<AppUiState> = combine(
        ledgerBundleFlow,
        commercialBundleFlow,
        extraBundleFlow,
        syncStatusFlow
    ) { ledger, comm, extra, syncUi ->
        val balances = AccountingCalculator.computeAccountBalances(ledger.accounts, ledger.entries, ledger.lines)
        val trialBalance = AccountingCalculator.computeTrialBalance(ledger.accounts, ledger.entries, ledger.lines)
        val incomeStatement = AccountingCalculator.computeIncomeStatement(ledger.accounts, ledger.entries, ledger.lines)
        val balanceSheet = AccountingCalculator.computeBalanceSheet(ledger.accounts, ledger.entries, ledger.lines)

        val dashboard = buildDashboardSummary(
            balances = balances,
            products = comm.products,
            invoices = comm.invoices,
            installments = extra.installments,
            incomeStatement = incomeStatement,
            entries = ledger.entries,
            lines = ledger.lines,
            accounts = ledger.accounts
        )

        val preferredUsername = extra.activeUser?.username ?: repo.deviceStore?.activeUsername.orEmpty()
        val resolvedActiveUser = ledger.users.find { it.username.equals(preferredUsername, ignoreCase = true) }
            ?: extra.activeUser?.let { cur -> ledger.users.find { it.id == cur.id } }
            ?: ledger.users.firstOrNull { it.role == UserRole.ADMIN && it.isActive }
            ?: ledger.users.firstOrNull()

        AppUiState(
            isReady = extra.ready,
            settings = ledger.settings,
            users = ledger.users,
            activeUser = resolvedActiveUser,
            isUnlocked = extra.isUnlocked || !ledger.settings.pinEnabled,
            syncStatus = syncUi,
            accounts = ledger.accounts,
            accountBalances = balances,
            journalEntries = ledger.entries,
            journalLines = ledger.lines,
            contacts = comm.contacts,
            products = comm.products,
            invoices = comm.invoices,
            invoiceItems = comm.invoiceItems,
            vouchers = comm.vouchers,
            installments = extra.installments,
            stockMovements = extra.stockMovements,
            dashboard = dashboard,
            trialBalance = trialBalance,
            incomeStatement = incomeStatement,
            balanceSheet = balanceSheet
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppUiState()
    )

    private fun buildDashboardSummary(
        balances: List<AccountBalance>,
        products: List<ProductEntity>,
        invoices: List<InvoiceEntity>,
        installments: List<InstallmentEntity>,
        incomeStatement: IncomeStatementReport,
        entries: List<JournalEntryEntity>,
        lines: List<JournalLineEntity>,
        accounts: List<AccountEntity>
    ): DashboardSummary {
        val byCode = balances.associateBy { it.account.code }
        val cashAndBank = AccountingCalculator.round2(
            (byCode[SystemAccountCode.CASH_IQD]?.balance ?: 0.0) +
                (byCode[SystemAccountCode.CASH_USD]?.balance ?: 0.0) +
                (byCode[SystemAccountCode.BANK]?.balance ?: 0.0)
        )
        val receivables = byCode[SystemAccountCode.ACCOUNTS_RECEIVABLE]?.balance ?: 0.0
        val payables = byCode[SystemAccountCode.ACCOUNTS_PAYABLE]?.balance ?: 0.0
        val inventoryVal = byCode[SystemAccountCode.INVENTORY]?.balance ?: 0.0

        val activeInvoices = invoices.filter { it.status != InvoiceStatus.VOID }
        val totalSales = AccountingCalculator.round2(activeInvoices.filter { it.type == InvoiceType.SALE }.sumOf { it.totalBaseAmount })
        val totalPurchases = AccountingCalculator.round2(activeInvoices.filter { it.type == InvoiceType.PURCHASE }.sumOf { it.totalBaseAmount })
        val lowStock = products.count { it.isActive && it.stockQuantity <= it.minStockLevel }

        val now = System.currentTimeMillis()
        val overdue = installments.filter { it.status == InstallmentStatus.PENDING && it.dueDateMillis < now }
        val overdueSum = AccountingCalculator.round2(overdue.sumOf { it.baseAmount })

        // Build last 6 months series from journal entries
        val accountMap = accounts.associateBy { it.id }
        val entryMap = entries.associateBy { it.id }
        val monthFormat = SimpleDateFormat("MM/yy", Locale.US)
        val cal = Calendar.getInstance()
        val monthKeys = (5 downTo 0).map { offset ->
            val c = Calendar.getInstance().apply {
                timeInMillis = cal.timeInMillis
                add(Calendar.MONTH, -offset)
            }
            monthFormat.format(Date(c.timeInMillis))
        }
        val revByMonth = monthKeys.associateWith { 0.0 }.toMutableMap()
        val expByMonth = monthKeys.associateWith { 0.0 }.toMutableMap()

        for (line in lines) {
            val entry = entryMap[line.entryId] ?: continue
            val acc = accountMap[line.accountId] ?: continue
            val mKey = monthFormat.format(Date(entry.dateMillis))
            if (mKey !in revByMonth) continue
            when (acc.type) {
                AccountType.REVENUE -> revByMonth[mKey] = AccountingCalculator.round2((revByMonth[mKey] ?: 0.0) + (line.credit - line.debit))
                AccountType.EXPENSE -> expByMonth[mKey] = AccountingCalculator.round2((expByMonth[mKey] ?: 0.0) + (line.debit - line.credit))
            }
        }

        val monthlySeries = monthKeys.map { key ->
            MonthlyChartPoint(
                label = key,
                revenue = (revByMonth[key] ?: 0.0).coerceAtLeast(0.0),
                expenses = (expByMonth[key] ?: 0.0).coerceAtLeast(0.0)
            )
        }

        val expenseSlices = incomeStatement.expenseItems
            .sortedByDescending { it.balance }
            .take(5)
            .map { ExpenseSlice(it.account.nameAr, it.balance) }

        return DashboardSummary(
            cashAndBankBalance = cashAndBank,
            receivablesBalance = receivables,
            payablesBalance = payables,
            inventoryValue = inventoryVal,
            totalSales = totalSales,
            totalPurchases = totalPurchases,
            totalExpenses = incomeStatement.totalOperatingExpenses,
            netProfit = incomeStatement.netProfit,
            lowStockCount = lowStock,
            overdueInstallmentsCount = overdue.size,
            overdueAmount = overdueSum,
            monthlySeries = monthlySeries,
            expenseBreakdown = expenseSlices
        )
    }

    fun emitMessage(msg: String) {
        _message.tryEmit(msg)
    }

    fun currentActorName(): String = uiState.value.activeUser?.fullName ?: "المدير"

    // --- Authentication & Role Switching ---
    fun verifyPin(user: UserEntity, pin: String): Boolean {
        val ok = user.pinHash == AccountingCalculator.hashPin(pin)
        if (ok) {
            _activeUser.value = user
            repo.deviceStore?.activeUsername = user.username
            _isUnlocked.value = true
        }
        return ok
    }

    fun switchUser(user: UserEntity) {
        _activeUser.value = user
        repo.deviceStore?.activeUsername = user.username
        if (uiState.value.settings.pinEnabled) {
            _isUnlocked.value = false
        } else {
            emitMessage("الأدمن النشط على هذا الجهاز: ${user.fullName} (${UserRole.labelAr(user.role)}) ✓")
        }
    }

    fun lockApp() {
        if (uiState.value.settings.pinEnabled) {
            _isUnlocked.value = false
        }
    }

    // --- Multi-Admin Real-Time Sync ---
    private fun triggerImmediateSync() {
        if (!uiState.value.settings.syncEnabled) return
        viewModelScope.launch {
            syncNow(silent = true)
        }
    }

    fun syncNow(silent: Boolean = false) {
        viewModelScope.launch {
            if (!syncMutex.tryLock()) return@launch
            try {
                _syncMeta.update { it.copy(isSyncing = true) }
                repo.syncNow()
                    .onSuccess { res ->
                        _syncMeta.update {
                            it.copy(
                                isSyncing = false,
                                lastSyncAtMillis = System.currentTimeMillis(),
                                lastStatusText = res.message,
                                hasError = false
                            )
                        }
                        if (!silent) {
                            emitMessage(res.message)
                        } else if (res.appliedCount > 0) {
                            emitMessage("مزامنة فورية: وصلت ${res.appliedCount} حركة جديدة من الأجهزة الأخرى ✓")
                        }
                    }
                    .onFailure { err ->
                        val msg = err.message ?: "تعذر الاتصال بمركز المزامنة"
                        _syncMeta.update {
                            it.copy(
                                isSyncing = false,
                                lastStatusText = msg,
                                hasError = true
                            )
                        }
                        if (!silent) emitMessage(msg)
                    }
            } finally {
                syncMutex.unlock()
            }
        }
    }

    fun publishBaseSnapshotToCloud() {
        viewModelScope.launch {
            if (!syncMutex.tryLock()) {
                emitMessage("المزامنة قيد التنفيذ حالياً، انتظر لحظة...")
                return@launch
            }
            try {
                _syncMeta.update { it.copy(isSyncing = true, lastStatusText = "جاري رفع النسخة الأساسية...") }
                repo.publishBaseSnapshot(currentActorName())
                    .onSuccess { msg ->
                        _syncMeta.update {
                            it.copy(
                                isSyncing = false,
                                lastSyncAtMillis = System.currentTimeMillis(),
                                lastStatusText = msg,
                                hasError = false
                            )
                        }
                        emitMessage(msg)
                    }
                    .onFailure { err ->
                        val msg = err.message ?: "فشل رفع النسخة الأساسية"
                        _syncMeta.update { it.copy(isSyncing = false, lastStatusText = msg, hasError = true) }
                        emitMessage(msg)
                    }
            } finally {
                syncMutex.unlock()
            }
        }
    }

    fun pullBaseSnapshotFromCloud() {
        viewModelScope.launch {
            if (!syncMutex.tryLock()) {
                emitMessage("المزامنة قيد التنفيذ حالياً، انتظر لحظة...")
                return@launch
            }
            try {
                _syncMeta.update { it.copy(isSyncing = true, lastStatusText = "جاري سحب النسخة الأساسية وتوحيد المخزون...") }
                repo.pullAndApplyBaseSnapshot()
                    .onSuccess { msg ->
                        _syncMeta.update {
                            it.copy(
                                isSyncing = false,
                                lastSyncAtMillis = System.currentTimeMillis(),
                                lastStatusText = msg,
                                hasError = false
                            )
                        }
                        emitMessage(msg)
                    }
                    .onFailure { err ->
                        val msg = err.message ?: "فشل سحب النسخة الأساسية"
                        _syncMeta.update { it.copy(isSyncing = false, lastStatusText = msg, hasError = true) }
                        emitMessage(msg)
                    }
            } finally {
                syncMutex.unlock()
            }
        }
    }

    fun applyPairingQr(rawQr: String, autoPullSnapshot: Boolean = true, onDone: (Boolean) -> Unit = {}) {
        val cfg = SyncCodec.decodePairingQr(rawQr)
        if (cfg == null) {
            emitMessage("رمز QR غير صالح لربط أجهزة الميزان")
            onDone(false)
            return
        }
        viewModelScope.launch {
            val current = repo.getSettings()
            val updated = current.copy(
                syncEnabled = true,
                syncMode = cfg.mode,
                syncShopCode = cfg.shop,
                bridgeHost = cfg.host.ifBlank { current.bridgeHost },
                bridgePort = if (cfg.port in 1024..65535) cfg.port else current.bridgePort,
                bridgeToken = cfg.token.ifBlank { current.bridgeToken },
                syncCloudUrl = cfg.cloudUrl,
                syncApiKey = cfg.apiKey,
                defaultA4Printer = cfg.a4Printer.ifBlank { current.defaultA4Printer },
                defaultTsplPrinter = cfg.tsplPrinter.ifBlank { current.defaultTsplPrinter }
            )
            // Save locally without broadcasting a SETTINGS_UPDATE back to Device 1
            repo.saveSettings(updated, actorName = currentActorName(), fromSync = true)
            repo.deviceStore?.resetSyncCursors()
            emitMessage("تم ربط الجهاز بنجاح مع المحل (${cfg.shop}) ✓")
            onDone(true)
            if (autoPullSnapshot) {
                pullBaseSnapshotFromCloud()
            } else {
                syncNow(silent = false)
            }
        }
    }

    // --- Settings ---
    fun saveSettings(settings: CompanySettingsEntity) {
        viewModelScope.launch {
            val prev = repo.getSettings()
            val targetChanged = prev.syncMode != settings.syncMode ||
                prev.syncShopCode != settings.syncShopCode ||
                prev.syncCloudUrl != settings.syncCloudUrl
            repo.saveSettings(settings, actorName = currentActorName())
            if (targetChanged) {
                repo.deviceStore?.resetSyncCursors()
            }
            emitMessage("تم حفظ الإعدادات بنجاح ✓")
            if (settings.syncEnabled) {
                triggerImmediateSync()
            }
        }
    }

    // --- Accounts ---
    fun addAccount(code: String, nameAr: String, nameEn: String, type: String, currency: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            repo.addAccount(code, nameAr, nameEn, type, currency, actorName = currentActorName())
                .onSuccess {
                    emitMessage("تم إضافة الحساب ($code) بنجاح")
                    triggerImmediateSync()
                    onSuccess()
                }
                .onFailure { emitMessage(it.message ?: "تعذر إضافة الحساب") }
        }
    }

    fun deleteCustomAccount(accountId: Long) {
        viewModelScope.launch {
            repo.deleteCustomAccount(accountId, actorName = currentActorName())
                .onSuccess {
                    emitMessage("تم حذف الحساب")
                    triggerImmediateSync()
                }
                .onFailure { emitMessage(it.message ?: "تعذر حذف الحساب") }
        }
    }

    // --- Contacts ---
    fun saveContact(contact: ContactEntity, onSuccess: (ContactEntity) -> Unit = {}) {
        viewModelScope.launch {
            repo.saveContact(contact, actorName = currentActorName())
                .onSuccess { id ->
                    val saved = if (contact.id == 0L) contact.copy(id = id) else contact
                    emitMessage("تم حفظ بيانات ${saved.name}")
                    triggerImmediateSync()
                    onSuccess(saved)
                }
                .onFailure { emitMessage(it.message ?: "تعذر حفظ الجهة") }
        }
    }

    fun deleteContact(contactId: Long) {
        viewModelScope.launch {
            repo.deleteContact(contactId, actorName = currentActorName())
                .onSuccess {
                    emitMessage("تم حذف الجهة")
                    triggerImmediateSync()
                }
                .onFailure { emitMessage(it.message ?: "تعذر الحذف") }
        }
    }

    // --- Products ---
    fun saveProduct(product: ProductEntity, onSuccess: (ProductEntity) -> Unit = {}) {
        viewModelScope.launch {
            repo.saveProduct(product, actorName = currentActorName())
                .onSuccess { id ->
                    val saved = if (product.id == 0L) product.copy(id = id) else product
                    emitMessage("تم حفظ الصنف: ${saved.name}")
                    triggerImmediateSync()
                    onSuccess(saved)
                }
                .onFailure { emitMessage(it.message ?: "تعذر حفظ الصنف") }
        }
    }

    fun adjustStock(productId: Long, delta: Double, notes: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            repo.adjustStock(productId, delta, notes, currentActorName())
                .onSuccess {
                    emitMessage("تم تحديث رصيد المخزون وتسجيل القيد")
                    triggerImmediateSync()
                    onSuccess()
                }
                .onFailure { emitMessage(it.message ?: "تعذر تعديل المخزون") }
        }
    }

    // --- Invoices ---
    fun createInvoice(
        type: String,
        contactId: Long?,
        contactName: String,
        dateMillis: Long,
        dueDateMillis: Long?,
        currency: String,
        exchangeRate: Double,
        items: List<InvoiceDraftItem>,
        discountAmount: Double,
        taxRatePercent: Double,
        paidAmount: Double,
        paymentAccountId: Long,
        notes: String,
        installmentCount: Int,
        installmentIntervalDays: Int,
        priceTier: String = PriceTier.RETAIL,
        onSuccess: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            repo.createInvoice(
                type = type,
                contactId = contactId,
                contactName = contactName,
                dateMillis = dateMillis,
                dueDateMillis = dueDateMillis,
                currency = currency,
                exchangeRate = exchangeRate,
                items = items,
                discountAmount = discountAmount,
                taxRatePercent = taxRatePercent,
                paidAmount = paidAmount,
                paymentAccountId = paymentAccountId,
                notes = notes,
                installmentCount = installmentCount,
                installmentIntervalDays = installmentIntervalDays,
                createdBy = currentActorName(),
                priceTier = priceTier
            ).onSuccess { id ->
                emitMessage("تم ترحيل ${InvoiceType.labelAr(type)} باسم (${currentActorName()}) وتحديث المخزون ✓")
                triggerImmediateSync()
                onSuccess(id)
            }.onFailure {
                emitMessage(it.message ?: "تعذر حفظ الفاتورة")
            }
        }
    }

    fun voidInvoice(invoiceId: Long, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            repo.voidInvoice(invoiceId, currentActorName())
                .onSuccess {
                    emitMessage("تم إلغاء الفاتورة وعكس القيد المحاسبي والمخزون")
                    triggerImmediateSync()
                    onSuccess()
                }
                .onFailure { emitMessage(it.message ?: "تعذر إلغاء الفاتورة") }
        }
    }

    fun updateInvoiceNotes(invoiceId: Long, notes: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            repo.updateInvoiceNotes(invoiceId, notes, currentActorName())
                .onSuccess {
                    emitMessage("تم تحديث ملاحظة الفاتورة بنجاح ✓")
                    triggerImmediateSync()
                    onSuccess()
                }
                .onFailure { emitMessage(it.message ?: "تعذر تعديل الملاحظة") }
        }
    }

    fun addProductCategory(category: String, onSuccess: (String) -> Unit = {}) {
        viewModelScope.launch {
            repo.addProductCategory(category, currentActorName())
                .onSuccess { added ->
                    emitMessage("تمت إضافة التصنيف «$added» بنجاح ✓")
                    triggerImmediateSync()
                    onSuccess(added)
                }
                .onFailure { emitMessage(it.message ?: "تعذر إضافة التصنيف") }
        }
    }

    fun deleteProductCategory(category: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            repo.deleteProductCategory(category, currentActorName())
                .onSuccess {
                    emitMessage("تم حذف التصنيف «$category» ونقل أصنافه إلى «عام» ✓")
                    triggerImmediateSync()
                    onSuccess()
                }
                .onFailure { emitMessage(it.message ?: "تعذر حذف التصنيف") }
        }
    }

    fun createQuickExpenseAccount(nameAr: String, onSuccess: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val baseCur = uiState.value.settings.baseCurrency
            repo.createQuickExpenseAccount(nameAr, baseCur, currentActorName())
                .onSuccess { accId ->
                    emitMessage("تمت إضافة بند المصروف «$nameAr» بنجاح ✓")
                    triggerImmediateSync()
                    onSuccess(accId)
                }
                .onFailure { emitMessage(it.message ?: "تعذر إضافة بند المصروف") }
        }
    }

    // --- Vouchers ---
    fun createVoucher(
        type: String,
        dateMillis: Long,
        contactId: Long?,
        contactName: String,
        invoiceId: Long?,
        installmentId: Long?,
        cashAccountId: Long,
        counterAccountId: Long,
        amount: Double,
        currency: String,
        exchangeRate: Double,
        description: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repo.createVoucher(
                type = type,
                dateMillis = dateMillis,
                contactId = contactId,
                contactName = contactName,
                invoiceId = invoiceId,
                installmentId = installmentId,
                cashAccountId = cashAccountId,
                counterAccountId = counterAccountId,
                amount = amount,
                currency = currency,
                exchangeRate = exchangeRate,
                description = description,
                createdBy = currentActorName()
            ).onSuccess {
                emitMessage("تم حفظ ${VoucherType.labelAr(type)} وترحيل القيد ✓")
                triggerImmediateSync()
                onSuccess()
            }.onFailure { emitMessage(it.message ?: "تعذر حفظ السند") }
        }
    }

    fun payInstallment(installmentId: Long, cashAccountId: Long, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            repo.payInstallment(installmentId, cashAccountId, currentActorName())
                .onSuccess {
                    emitMessage("تم تسديد القسط وترحيل السند المحاسبي ✓")
                    triggerImmediateSync()
                    onSuccess()
                }
                .onFailure { emitMessage(it.message ?: "تعذر تسديد القسط") }
        }
    }

    // --- Manual Journal ---
    fun postManualJournal(
        dateMillis: Long,
        description: String,
        currency: String,
        exchangeRate: Double,
        lines: List<JournalLineDraft>,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repo.postManualJournalEntry(dateMillis, description, currency, exchangeRate, lines, currentActorName())
                .onSuccess {
                    emitMessage("تم ترحيل القيد اليومي المتوازن ✓")
                    triggerImmediateSync()
                    onSuccess()
                }
                .onFailure { emitMessage(it.message ?: "تعذر ترحيل القيد") }
        }
    }

    // --- Users ---
    fun saveUser(id: Long, fullName: String, username: String, rawPin: String?, role: String, isActive: Boolean, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            repo.saveUser(id, fullName, username, rawPin, role, isActive, actorName = currentActorName())
                .onSuccess {
                    emitMessage("تم حفظ بيانات المستخدم ($fullName) ✓")
                    triggerImmediateSync()
                    onSuccess()
                }
                .onFailure { emitMessage(it.message ?: "تعذر حفظ المستخدم") }
        }
    }

    fun deleteUser(userId: Long) {
        viewModelScope.launch {
            repo.deleteUser(userId, actorName = currentActorName())
                .onSuccess {
                    emitMessage("تم حذف المستخدم")
                    triggerImmediateSync()
                }
                .onFailure { emitMessage(it.message ?: "تعذر حذف المستخدم") }
        }
    }

    // --- Backup, Restore, Demo & Reset ---
    fun exportBackupJson(onReady: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { repo.exportBackupJson() }
                .onSuccess { onReady(it) }
                .onFailure { emitMessage("تعذر إنشاء النسخة الاحتياطية: ${it.message}") }
        }
    }

    fun restoreBackupJson(json: String) {
        viewModelScope.launch {
            repo.restoreBackupJson(json)
                .onSuccess { emitMessage("تم استعادة النسخة الاحتياطية بنجاح ✓") }
                .onFailure { emitMessage("فشلت الاستعادة: ${it.message}") }
        }
    }

    fun loadDemoData() {
        viewModelScope.launch {
            repo.loadDemoData()
                .onSuccess { emitMessage("تم تحميل البيانات التجريبية المتكاملة بنجاح ✓") }
                .onFailure { emitMessage("خطأ في تحميل البيانات التجريبية: ${it.message}") }
        }
    }

    fun resetAllData() {
        viewModelScope.launch {
            repo.resetAllTransactionsAndData()
                .onSuccess { emitMessage("تم تصفير العمليات والبيانات مع الإبقاء على شجرة الحسابات") }
                .onFailure { emitMessage("تعذر التصفير: ${it.message}") }
        }
    }

    fun computeFilteredIncomeStatement(fromMillis: Long?, toMillis: Long?): IncomeStatementReport {
        val s = uiState.value
        return AccountingCalculator.computeIncomeStatement(s.accounts, s.journalEntries, s.journalLines, fromMillis, toMillis)
    }

    fun computeAccountLedger(account: AccountEntity): List<LedgerRow> {
        val s = uiState.value
        return AccountingCalculator.computeAccountLedger(account, s.journalEntries, s.journalLines)
    }

    fun computeContactStatement(contact: ContactEntity): List<ContactStatementRow> {
        val s = uiState.value
        return AccountingCalculator.computeContactStatement(contact, s.invoices, s.vouchers)
    }

    fun saveDefaultLabelSize(widthMm: Int, heightMm: Int, gapMm: Int, algorithm: String? = null) {
        viewModelScope.launch {
            val current = uiState.value.settings
            val nextAlgo = algorithm?.let { LabelPrintAlgorithm.normalize(it) } ?: current.labelPrintAlgorithm
            val updated = current.copy(
                labelWidthMm = widthMm.coerceIn(20, 110),
                labelHeightMm = heightMm.coerceIn(15, 100),
                labelGapMm = gapMm.coerceIn(1, 10),
                labelPrintAlgorithm = nextAlgo
            )
            repo.saveSettings(updated, actorName = currentActorName())
            emitMessage("تم حفظ إعدادات الملصق (${updated.labelWidthMm}×${updated.labelHeightMm} مم • ${LabelPrintAlgorithm.shortBadgeAr(nextAlgo)}) ✓")
            triggerImmediateSync()
        }
    }

    fun printPdfA4ViaBridge(pdfFile: java.io.File, title: String, copies: Int? = null) {
        val cfg = uiState.value.settings
        if (cfg.bridgeHost.isBlank()) {
            emitMessage("اضبط عنوان جسر ويندوز 7 أولاً من الإعدادات ← جسر الطباعة")
            return
        }
        val finalCopies = (copies ?: cfg.invoiceCopiesDefault).coerceIn(1, 20)
        val dpi = cfg.bridgePrintDpi.coerceIn(150, 600)
        viewModelScope.launch {
            val modeLabel = if (cfg.bridgeMonochromeOnly) "أبيض وأسود" else "ملوّن"
            emitMessage("جاري إرسال الفاتورة ($modeLabel • ${dpi} DPI PDF) عبر جسر ويندوز 7...")
            com.almizan.accounting.util.PrintBridgeClient.printA4PdfViaBridge(
                host = cfg.bridgeHost,
                port = cfg.bridgePort,
                token = cfg.bridgeToken,
                printerName = cfg.defaultA4Printer,
                documentTitle = title,
                pdfFile = pdfFile,
                copies = finalCopies,
                dpi = dpi,
                monochrome = cfg.bridgeMonochromeOnly,
                archivePdf = cfg.bridgeArchivePdf
            ).onSuccess { msg ->
                emitMessage(msg)
            }.onFailure { err ->
                emitMessage(err.message ?: "فشلت طباعة A4 عبر جسر ويندوز 7")
            }
        }
    }

    class Factory(private val repo: AccountingRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AccountingViewModel(repo) as T
        }
    }
}
