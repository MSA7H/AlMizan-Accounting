package com.almizan.accounting.domain

import androidx.room.withTransaction
import com.almizan.accounting.data.local.AppDatabase
import com.almizan.accounting.data.local.DatabaseSeeder
import com.almizan.accounting.data.local.entity.*
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import kotlinx.coroutines.flow.Flow
import kotlin.math.abs
import kotlin.math.max

data class BackupPayload(
    val version: Int = 1,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val settings: CompanySettingsEntity,
    val accounts: List<AccountEntity>,
    val users: List<UserEntity>,
    val contacts: List<ContactEntity>,
    val products: List<ProductEntity>,
    val journalEntries: List<JournalEntryEntity>,
    val journalLines: List<JournalLineEntity>,
    val invoices: List<InvoiceEntity>,
    val invoiceItems: List<InvoiceItemEntity>,
    val vouchers: List<VoucherEntity>,
    val installments: List<InstallmentEntity>,
    val stockMovements: List<StockMovementEntity>
)

class AccountingRepository(private val db: AppDatabase) {

    private val accountDao = db.accountDao()
    private val journalDao = db.journalDao()
    private val contactDao = db.contactDao()
    private val productDao = db.productDao()
    private val invoiceDao = db.invoiceDao()
    private val voucherDao = db.voucherDao()
    private val installmentDao = db.installmentDao()
    private val stockMovementDao = db.stockMovementDao()
    private val settingsDao = db.settingsDao()

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    // Reactive streams
    val accountsFlow: Flow<List<AccountEntity>> = accountDao.observeAll()
    val journalEntriesFlow: Flow<List<JournalEntryEntity>> = journalDao.observeAllEntries()
    val journalLinesFlow: Flow<List<JournalLineEntity>> = journalDao.observeAllLines()
    val contactsFlow: Flow<List<ContactEntity>> = contactDao.observeAll()
    val productsFlow: Flow<List<ProductEntity>> = productDao.observeAll()
    val invoicesFlow: Flow<List<InvoiceEntity>> = invoiceDao.observeAll()
    val invoiceItemsFlow: Flow<List<InvoiceItemEntity>> = invoiceDao.observeAllItems()
    val vouchersFlow: Flow<List<VoucherEntity>> = voucherDao.observeAll()
    val installmentsFlow: Flow<List<InstallmentEntity>> = installmentDao.observeAll()
    val stockMovementsFlow: Flow<List<StockMovementEntity>> = stockMovementDao.observeAll()
    val settingsFlow: Flow<CompanySettingsEntity?> = settingsDao.observeSettings()
    val usersFlow: Flow<List<UserEntity>> = settingsDao.observeUsers()

    suspend fun ensureInitialized() {
        db.withTransaction {
            if (settingsDao.getSettings() == null) {
                settingsDao.upsert(CompanySettingsEntity())
            }
            if (accountDao.getAll().isEmpty()) {
                accountDao.insertAll(DatabaseSeeder.defaultChartOfAccounts())
            }
            if (settingsDao.getAllUsers().isEmpty()) {
                settingsDao.insertAllUsers(DatabaseSeeder.defaultUsers())
            }
        }
    }

    suspend fun getSettings(): CompanySettingsEntity {
        return settingsDao.getSettings() ?: CompanySettingsEntity().also { settingsDao.upsert(it) }
    }

    suspend fun saveSettings(settings: CompanySettingsEntity) {
        settingsDao.upsert(settings.copy(id = 1))
    }

    // --- Accounts ---
    suspend fun addAccount(
        code: String,
        nameAr: String,
        nameEn: String,
        type: String,
        currency: String
    ): Result<Long> = runCatching {
        require(code.isNotBlank()) { "رمز الحساب مطلوب" }
        require(nameAr.isNotBlank()) { "اسم الحساب مطلوب" }
        require(accountDao.getByCode(code.trim()) == null) { "رمز الحساب مستخدم مسبقاً" }
        accountDao.insert(
            AccountEntity(
                code = code.trim(),
                nameAr = nameAr.trim(),
                nameEn = nameEn.trim(),
                type = type,
                currency = currency,
                isSystem = false
            )
        )
    }

    suspend fun deleteCustomAccount(accountId: Long): Result<Unit> = runCatching {
        val hasLines = journalDao.getAllLines().any { it.accountId == accountId }
        require(!hasLines) { "لا يمكن حذف حساب يحتوي على قيود محاسبية" }
        accountDao.deleteCustomById(accountId)
    }

    // --- Contacts ---
    suspend fun saveContact(contact: ContactEntity): Result<Long> = runCatching {
        require(contact.name.isNotBlank()) { "الاسم مطلوب" }
        if (contact.id == 0L) {
            contactDao.insert(contact)
        } else {
            contactDao.update(contact)
            contact.id
        }
    }

    suspend fun deleteContact(contactId: Long): Result<Unit> = runCatching {
        val contact = contactDao.getById(contactId) ?: return@runCatching
        require(abs(contact.balanceBase) < 0.01) { "لا يمكن حذف جهة لديها رصيد غير صفري" }
        contactDao.deleteById(contactId)
    }

    // --- Products & Inventory ---
    suspend fun saveProduct(product: ProductEntity): Result<Long> = runCatching {
        require(product.name.isNotBlank()) { "اسم المنتج مطلوب" }
        if (product.id == 0L) {
            val id = productDao.insert(product)
            if (product.stockQuantity > 0.0 && product.purchasePrice > 0.0) {
                // Record opening stock movement and balanced opening capital entry
                val value = AccountingCalculator.round2(product.stockQuantity * product.purchasePrice)
                val invAcc = requireAccount(SystemAccountCode.INVENTORY)
                val capAcc = requireAccount(SystemAccountCode.OWNERS_CAPITAL)
                val settings = getSettings()
                postJournalInternal(
                    dateMillis = System.currentTimeMillis(),
                    description = "رصيد افتتاحي للمخزون - ${product.name}",
                    referenceType = "OPENING",
                    referenceId = id,
                    currency = settings.baseCurrency,
                    exchangeRate = settings.exchangeRate,
                    createdBy = "النظام",
                    lines = listOf(
                        JournalLineDraft(accountId = invAcc.id, debit = value, foreignAmount = value, currency = settings.baseCurrency, memo = "مخزون افتتاحي ${product.name}"),
                        JournalLineDraft(accountId = capAcc.id, credit = value, foreignAmount = value, currency = settings.baseCurrency, memo = "رأس مال افتتاحي")
                    )
                )
                stockMovementDao.insert(
                    StockMovementEntity(
                        productId = id,
                        productName = product.name,
                        dateMillis = System.currentTimeMillis(),
                        type = StockMovementType.ADJUSTMENT_IN,
                        quantityDelta = product.stockQuantity,
                        unitCostBase = product.purchasePrice,
                        referenceNumber = "OPEN-$id",
                        notes = "رصيد افتتاحي"
                    )
                )
            }
            id
        } else {
            productDao.update(product)
            product.id
        }
    }

    suspend fun adjustStock(
        productId: Long,
        quantityDelta: Double,
        notes: String,
        createdBy: String
    ): Result<Unit> = runCatching {
        require(abs(quantityDelta) > 0.0001) { "أدخل كمية التسوية" }
        db.withTransaction {
            val product = productDao.getById(productId) ?: error("المنتج غير موجود")
            val newQty = AccountingCalculator.round2(product.stockQuantity + quantityDelta)
            require(newQty >= 0.0) { "الكمية بعد التسوية لا يمكن أن تكون سالبة" }
            productDao.update(product.copy(stockQuantity = newQty))

            val settings = getSettings()
            val movementType = if (quantityDelta > 0) StockMovementType.ADJUSTMENT_IN else StockMovementType.ADJUSTMENT_OUT
            stockMovementDao.insert(
                StockMovementEntity(
                    productId = product.id,
                    productName = product.name,
                    dateMillis = System.currentTimeMillis(),
                    type = movementType,
                    quantityDelta = quantityDelta,
                    unitCostBase = product.purchasePrice,
                    referenceNumber = "ADJ-${System.currentTimeMillis() % 10000}",
                    notes = notes.ifBlank { "تسوية جرد مخزني" }
                )
            )

            val valueBase = AccountingCalculator.round2(abs(quantityDelta) * product.purchasePrice)
            if (valueBase > 0.01) {
                val invAcc = requireAccount(SystemAccountCode.INVENTORY)
                val otherRevAcc = requireAccount(SystemAccountCode.OTHER_REVENUE)
                val genExpAcc = requireAccount(SystemAccountCode.GENERAL_EXPENSE)
                val lines = if (quantityDelta > 0) {
                    listOf(
                        JournalLineDraft(accountId = invAcc.id, debit = valueBase, foreignAmount = valueBase, currency = settings.baseCurrency, memo = "زيادة جرد ${product.name}"),
                        JournalLineDraft(accountId = otherRevAcc.id, credit = valueBase, foreignAmount = valueBase, currency = settings.baseCurrency, memo = "فروقات جرد بالزيادة")
                    )
                } else {
                    listOf(
                        JournalLineDraft(accountId = genExpAcc.id, debit = valueBase, foreignAmount = valueBase, currency = settings.baseCurrency, memo = "عجز/تلف مخزني ${product.name}"),
                        JournalLineDraft(accountId = invAcc.id, credit = valueBase, foreignAmount = valueBase, currency = settings.baseCurrency, memo = "تخفيض مخزون ${product.name}")
                    )
                }
                postJournalInternal(
                    dateMillis = System.currentTimeMillis(),
                    description = "تسوية مخزنية: ${product.name} (${if (quantityDelta > 0) "+" else ""}$quantityDelta)",
                    referenceType = "ADJUSTMENT",
                    referenceId = product.id,
                    currency = settings.baseCurrency,
                    exchangeRate = settings.exchangeRate,
                    createdBy = createdBy,
                    lines = lines
                )
            }
        }
    }

    // --- Manual Double-Entry Journal ---
    suspend fun postManualJournalEntry(
        dateMillis: Long,
        description: String,
        currency: String,
        exchangeRate: Double,
        lines: List<JournalLineDraft>,
        createdBy: String
    ): Result<Long> = runCatching {
        require(description.isNotBlank()) { "وصف القيد مطلوب" }
        require(AccountingCalculator.isBalanced(lines)) { "القيد غير متوازن: يجب أن يساوي إجمالي المدين إجمالي الدائن" }
        db.withTransaction {
            postJournalInternal(
                dateMillis = dateMillis,
                description = description.trim(),
                referenceType = "MANUAL",
                referenceId = null,
                currency = currency,
                exchangeRate = exchangeRate,
                createdBy = createdBy,
                lines = lines
            )
        }
    }

    // --- Invoices (Sales & Purchases) ---
    suspend fun createInvoice(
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
        installmentCount: Int = 0,
        installmentIntervalDays: Int = 30,
        createdBy: String = "المدير",
        priceTier: String = PriceTier.RETAIL
    ): Result<Long> = runCatching {
        require(items.isNotEmpty()) { "أضف منتجاً واحداً على الأقل للفاتورة" }
        db.withTransaction {
            val settings = getSettings()
            val calc = AccountingCalculator.calculateInvoiceTotals(
                items = items,
                discountAmount = discountAmount,
                taxRatePercent = taxRatePercent,
                paidAmount = paidAmount,
                currency = currency,
                baseCurrency = settings.baseCurrency,
                exchangeRate = exchangeRate
            )

            if (calc.remainingAmount > 0.01 && contactId == null) {
                error("يرجى اختيار عميل أو مورد للفواتير الآجلة أو المدفوعة جزئياً")
            }

            val seq = invoiceDao.countByType(type) + 1
            val prefix = if (type == InvoiceType.SALE) "INV" else "PUR"
            val invoiceNumber = "$prefix-${seq.toString().padStart(4, '0')}"

            val arAcc = requireAccount(SystemAccountCode.ACCOUNTS_RECEIVABLE)
            val apAcc = requireAccount(SystemAccountCode.ACCOUNTS_PAYABLE)
            val invAcc = requireAccount(SystemAccountCode.INVENTORY)
            val salesRevAcc = requireAccount(SystemAccountCode.SALES_REVENUE)
            val salesDiscAcc = requireAccount(SystemAccountCode.SALES_DISCOUNT)
            val purDiscAcc = requireAccount(SystemAccountCode.PURCHASE_DISCOUNT)
            val taxAcc = requireAccount(SystemAccountCode.TAX_PAYABLE)
            val cogsAcc = requireAccount(SystemAccountCode.COGS)

            // Resolve latest cost price for items
            val resolvedItems = items.map { draft ->
                val prod = draft.productId?.let { productDao.getById(it) }
                val costBase = if (type == InvoiceType.PURCHASE) {
                    AccountingCalculator.toBaseCurrency(draft.unitPrice, currency, settings.baseCurrency, exchangeRate)
                } else {
                    prod?.purchasePrice ?: draft.costPriceBase
                }
                draft.copy(costPriceBase = costBase)
            }

            val journalLines = if (type == InvoiceType.SALE) {
                AccountingCalculator.buildSalesInvoiceLines(
                    calc = calc,
                    items = resolvedItems,
                    currency = currency,
                    baseCurrency = settings.baseCurrency,
                    exchangeRate = exchangeRate,
                    contactId = contactId,
                    paymentAccountId = paymentAccountId,
                    arAccountId = arAcc.id,
                    salesRevenueAccountId = salesRevAcc.id,
                    salesDiscountAccountId = salesDiscAcc.id,
                    taxPayableAccountId = taxAcc.id,
                    cogsAccountId = cogsAcc.id,
                    inventoryAccountId = invAcc.id,
                    memo = "$invoiceNumber ($contactName)"
                )
            } else {
                AccountingCalculator.buildPurchaseInvoiceLines(
                    calc = calc,
                    currency = currency,
                    baseCurrency = settings.baseCurrency,
                    exchangeRate = exchangeRate,
                    contactId = contactId,
                    paymentAccountId = paymentAccountId,
                    apAccountId = apAcc.id,
                    inventoryAccountId = invAcc.id,
                    purchaseDiscountAccountId = purDiscAcc.id,
                    memo = "$invoiceNumber ($contactName)"
                )
            }

            require(AccountingCalculator.isBalanced(journalLines)) { "خطأ داخلي: القيد المحاسبي للفاتورة غير متوازن" }

            val invoiceId = invoiceDao.insertInvoice(
                InvoiceEntity(
                    invoiceNumber = invoiceNumber,
                    type = type,
                    contactId = contactId,
                    contactName = contactName.ifBlank { if (type == InvoiceType.SALE) "عميل نقدي" else "مورد نقدي" },
                    dateMillis = dateMillis,
                    dueDateMillis = dueDateMillis,
                    currency = currency,
                    exchangeRate = exchangeRate,
                    subtotal = calc.subtotal,
                    discountAmount = calc.discountAmount,
                    taxRate = taxRatePercent,
                    taxAmount = calc.taxAmount,
                    totalAmount = calc.totalAmount,
                    paidAmount = calc.paidAmount,
                    remainingAmount = calc.remainingAmount,
                    totalBaseAmount = calc.totalBaseAmount,
                    paidBaseAmount = calc.paidBaseAmount,
                    remainingBaseAmount = calc.remainingBaseAmount,
                    status = calc.status,
                    paymentAccountId = paymentAccountId,
                    notes = notes.trim(),
                    createdBy = createdBy,
                    priceTier = priceTier
                )
            )

            invoiceDao.insertItems(
                resolvedItems.map { item ->
                    InvoiceItemEntity(
                        invoiceId = invoiceId,
                        productId = item.productId,
                        productName = item.productName,
                        unit = item.unit,
                        quantity = item.quantity,
                        unitPrice = item.unitPrice,
                        costPriceBase = item.costPriceBase,
                        lineTotal = AccountingCalculator.round2(item.quantity * item.unitPrice),
                        quantityDisplay = item.quantityDisplay
                    )
                }
            )

            // Post journal entry linked to invoice
            val entryId = postJournalInternal(
                dateMillis = dateMillis,
                description = "${InvoiceType.labelAr(type)} رقم $invoiceNumber - $contactName",
                referenceType = "INVOICE",
                referenceId = invoiceId,
                currency = currency,
                exchangeRate = exchangeRate,
                createdBy = createdBy,
                lines = journalLines
            )

            val savedInvoice = invoiceDao.getById(invoiceId)!!
            invoiceDao.updateInvoice(savedInvoice.copy(journalEntryId = entryId))

            // Update Inventory Stock & Weighted Average Cost
            for (item in resolvedItems) {
                val prodId = item.productId ?: continue
                val prod = productDao.getById(prodId) ?: continue
                if (type == InvoiceType.SALE) {
                    val newStock = AccountingCalculator.round2(prod.stockQuantity - item.quantity)
                    productDao.update(prod.copy(stockQuantity = newStock))
                    stockMovementDao.insert(
                        StockMovementEntity(
                            productId = prod.id,
                            productName = prod.name,
                            dateMillis = dateMillis,
                            type = StockMovementType.OUT_SALE,
                            quantityDelta = -item.quantity,
                            unitCostBase = item.costPriceBase,
                            referenceNumber = invoiceNumber,
                            notes = "مبيعات إلى $contactName"
                        )
                    )
                } else {
                    val newAvgCost = AccountingCalculator.computeWeightedAverageCost(
                        currentStock = prod.stockQuantity,
                        currentCostBase = prod.purchasePrice,
                        addedQty = item.quantity,
                        addedUnitCostBase = item.costPriceBase
                    )
                    val newStock = AccountingCalculator.round2(prod.stockQuantity + item.quantity)
                    productDao.update(prod.copy(stockQuantity = newStock, purchasePrice = newAvgCost))
                    stockMovementDao.insert(
                        StockMovementEntity(
                            productId = prod.id,
                            productName = prod.name,
                            dateMillis = dateMillis,
                            type = StockMovementType.IN_PURCHASE,
                            quantityDelta = item.quantity,
                            unitCostBase = item.costPriceBase,
                            referenceNumber = invoiceNumber,
                            notes = "مشتريات من $contactName"
                        )
                    )
                }
            }

            // Update Contact balance
            if (contactId != null && calc.remainingBaseAmount > 0.01) {
                contactDao.addBalance(contactId, calc.remainingBaseAmount)
            }

            // Optional Installments Schedule
            if (calc.remainingAmount > 0.01 && installmentCount > 0) {
                val firstDue = dueDateMillis ?: (dateMillis + installmentIntervalDays.toLong() * 86_400_000L)
                val installments = AccountingCalculator.generateInstallments(
                    invoiceId = invoiceId,
                    invoiceNumber = invoiceNumber,
                    contactId = contactId,
                    contactName = contactName,
                    type = if (type == InvoiceType.SALE) "RECEIVABLE" else "PAYABLE",
                    totalRemainingAmount = calc.remainingAmount,
                    count = installmentCount,
                    firstDueDateMillis = firstDue,
                    intervalDays = installmentIntervalDays,
                    currency = currency,
                    baseCurrency = settings.baseCurrency,
                    exchangeRate = exchangeRate
                )
                installmentDao.insertAll(installments)
            }

            invoiceId
        }
    }

    suspend fun voidInvoice(invoiceId: Long, createdBy: String): Result<Unit> = runCatching {
        db.withTransaction {
            val invoice = invoiceDao.getById(invoiceId) ?: error("الفاتورة غير موجودة")
            require(invoice.status != InvoiceStatus.VOID) { "الفاتورة ملغاة مسبقاً" }

            // Reverse original journal entry
            val origEntryId = invoice.journalEntryId
            if (origEntryId != null) {
                val origEntry = journalDao.getEntryById(origEntryId)
                val origLines = journalDao.getLinesByEntryId(origEntryId)
                if (origEntry != null && origLines.isNotEmpty()) {
                    journalDao.updateEntry(origEntry.copy(isReversed = true))
                    val reversedLines = origLines.map { line ->
                        JournalLineDraft(
                            accountId = line.accountId,
                            debit = line.credit,
                            credit = line.debit,
                            foreignAmount = line.foreignAmount,
                            currency = line.currency,
                            memo = "عكس: ${line.memo}",
                            contactId = line.contactId
                        )
                    }
                    postJournalInternal(
                        dateMillis = System.currentTimeMillis(),
                        description = "إلغاء وعكس ${InvoiceType.labelAr(invoice.type)} رقم ${invoice.invoiceNumber}",
                        referenceType = "REVERSAL",
                        referenceId = invoice.id,
                        currency = invoice.currency,
                        exchangeRate = invoice.exchangeRate,
                        createdBy = createdBy,
                        lines = reversedLines
                    )
                }
            }

            // Restore inventory
            val items = invoiceDao.getItemsByInvoiceId(invoiceId)
            for (item in items) {
                val prodId = item.productId ?: continue
                val prod = productDao.getById(prodId) ?: continue
                val delta = if (invoice.type == InvoiceType.SALE) item.quantity else -item.quantity
                productDao.update(prod.copy(stockQuantity = AccountingCalculator.round2(prod.stockQuantity + delta)))
                stockMovementDao.insert(
                    StockMovementEntity(
                        productId = prod.id,
                        productName = prod.name,
                        dateMillis = System.currentTimeMillis(),
                        type = StockMovementType.REVERSAL,
                        quantityDelta = delta,
                        unitCostBase = item.costPriceBase,
                        referenceNumber = invoice.invoiceNumber,
                        notes = "إلغاء فاتورة ${invoice.invoiceNumber}"
                    )
                )
            }

            // Adjust contact balance back for remaining balance
            if (invoice.contactId != null && invoice.remainingBaseAmount > 0.01) {
                contactDao.addBalance(invoice.contactId, -invoice.remainingBaseAmount)
            }

            installmentDao.deleteByInvoiceId(invoiceId)
            invoiceDao.updateInvoice(invoice.copy(status = InvoiceStatus.VOID, remainingAmount = 0.0, remainingBaseAmount = 0.0))
        }
    }

    // --- Vouchers (Receipt, Payment, Expense, Transfer) ---
    suspend fun createVoucher(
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
        createdBy: String = "المدير"
    ): Result<Long> = runCatching {
        require(amount > 0.0) { "المبلغ يجب أن يكون أكبر من صفر" }
        db.withTransaction {
            val settings = getSettings()
            val baseAmount = AccountingCalculator.toBaseCurrency(amount, currency, settings.baseCurrency, exchangeRate)
            val seq = voucherDao.countByType(type) + 1
            val prefix = when (type) {
                VoucherType.RECEIPT -> "RCV"
                VoucherType.PAYMENT -> "PAY"
                VoucherType.EXPENSE -> "EXP"
                VoucherType.TRANSFER -> "TRF"
                else -> "VCH"
            }
            val voucherNumber = "$prefix-${seq.toString().padStart(4, '0')}"
            val desc = description.trim().ifBlank { "${VoucherType.labelAr(type)} $contactName".trim() }

            val lines = when (type) {
                VoucherType.RECEIPT -> listOf(
                    JournalLineDraft(accountId = cashAccountId, debit = baseAmount, foreignAmount = amount, currency = currency, memo = desc, contactId = contactId),
                    JournalLineDraft(accountId = counterAccountId, credit = baseAmount, foreignAmount = amount, currency = currency, memo = desc, contactId = contactId)
                )
                VoucherType.PAYMENT, VoucherType.EXPENSE -> listOf(
                    JournalLineDraft(accountId = counterAccountId, debit = baseAmount, foreignAmount = amount, currency = currency, memo = desc, contactId = contactId),
                    JournalLineDraft(accountId = cashAccountId, credit = baseAmount, foreignAmount = amount, currency = currency, memo = desc, contactId = contactId)
                )
                VoucherType.TRANSFER -> listOf(
                    JournalLineDraft(accountId = counterAccountId, debit = baseAmount, foreignAmount = amount, currency = currency, memo = "تحويل وارد - $desc"),
                    JournalLineDraft(accountId = cashAccountId, credit = baseAmount, foreignAmount = amount, currency = currency, memo = "تحويل صادر - $desc")
                )
                else -> error("نوع سند غير معروف")
            }

            val entryId = postJournalInternal(
                dateMillis = dateMillis,
                description = "${VoucherType.labelAr(type)} رقم $voucherNumber - $desc",
                referenceType = "VOUCHER",
                referenceId = null,
                currency = currency,
                exchangeRate = exchangeRate,
                createdBy = createdBy,
                lines = lines
            )

            val voucherId = voucherDao.insert(
                VoucherEntity(
                    voucherNumber = voucherNumber,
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
                    baseAmount = baseAmount,
                    description = desc,
                    journalEntryId = entryId,
                    createdBy = createdBy
                )
            )

            // Reduce contact balance when receiving from Customer or paying Supplier
            if (contactId != null && (type == VoucherType.RECEIPT || type == VoucherType.PAYMENT)) {
                contactDao.addBalance(contactId, -baseAmount)
            }

            // Update linked invoice paid/remaining
            if (invoiceId != null) {
                val inv = invoiceDao.getById(invoiceId)
                if (inv != null && inv.status != InvoiceStatus.VOID) {
                    val paidInInvoiceCurrency = if (inv.currency.equals(currency, ignoreCase = true)) {
                        amount
                    } else {
                        AccountingCalculator.fromBaseCurrency(baseAmount, inv.currency, settings.baseCurrency, inv.exchangeRate)
                    }
                    val newPaid = AccountingCalculator.round2(inv.paidAmount + paidInInvoiceCurrency)
                    val newRem = AccountingCalculator.round2(max(0.0, inv.totalAmount - newPaid))
                    val newPaidBase = AccountingCalculator.round2(inv.paidBaseAmount + baseAmount)
                    val newRemBase = AccountingCalculator.round2(max(0.0, inv.totalBaseAmount - newPaidBase))
                    val newStatus = if (newRemBase <= 0.01) InvoiceStatus.PAID else InvoiceStatus.PARTIAL
                    invoiceDao.updateInvoice(
                        inv.copy(
                            paidAmount = newPaid,
                            remainingAmount = newRem,
                            paidBaseAmount = newPaidBase,
                            remainingBaseAmount = newRemBase,
                            status = newStatus
                        )
                    )
                }
            }

            // Mark linked installment paid
            if (installmentId != null) {
                val inst = installmentDao.getById(installmentId)
                if (inst != null) {
                    val newPaid = AccountingCalculator.round2(inst.paidAmount + amount)
                    val isDone = newPaid + 0.01 >= inst.amount
                    installmentDao.update(
                        inst.copy(
                            paidAmount = newPaid.coerceAtMost(inst.amount),
                            status = if (isDone) InstallmentStatus.PAID else InstallmentStatus.PENDING,
                            paidDateMillis = if (isDone) dateMillis else null
                        )
                    )
                }
            }

            voucherId
        }
    }

    suspend fun payInstallment(
        installmentId: Long,
        cashAccountId: Long,
        createdBy: String
    ): Result<Long> = runCatching {
        val inst = installmentDao.getById(installmentId) ?: error("القسط غير موجود")
        require(inst.status != InstallmentStatus.PAID) { "القسط مدفوع مسبقاً" }
        val isReceivable = inst.type == "RECEIVABLE"
        val counterAcc = requireAccount(
            if (isReceivable) SystemAccountCode.ACCOUNTS_RECEIVABLE else SystemAccountCode.ACCOUNTS_PAYABLE
        )
        val remaining = AccountingCalculator.round2(max(0.0, inst.amount - inst.paidAmount))
        createVoucher(
            type = if (isReceivable) VoucherType.RECEIPT else VoucherType.PAYMENT,
            dateMillis = System.currentTimeMillis(),
            contactId = inst.contactId,
            contactName = inst.contactName,
            invoiceId = inst.invoiceId,
            installmentId = inst.id,
            cashAccountId = cashAccountId,
            counterAccountId = counterAcc.id,
            amount = remaining,
            currency = inst.currency,
            exchangeRate = inst.exchangeRate,
            description = "تسديد قسط رقم ${inst.installmentNumber}/${inst.totalInstallments} - ${inst.invoiceNumber}",
            createdBy = createdBy
        ).getOrThrow()
    }

    // --- Users & Security ---
    suspend fun saveUser(
        id: Long,
        fullName: String,
        username: String,
        rawPin: String?,
        role: String,
        isActive: Boolean
    ): Result<Long> = runCatching {
        require(fullName.isNotBlank()) { "الاسم الكامل مطلوب" }
        require(username.isNotBlank()) { "اسم المستخدم مطلوب" }
        if (id == 0L) {
            require(!rawPin.isNullOrBlank() && rawPin.length >= 4) { "رمز PIN يجب أن يكون 4 أرقام على الأقل" }
            settingsDao.insertUser(
                UserEntity(
                    fullName = fullName.trim(),
                    username = username.trim().lowercase(),
                    pinHash = AccountingCalculator.hashPin(rawPin),
                    role = role,
                    isActive = isActive
                )
            )
        } else {
            val existing = settingsDao.getAllUsers().find { it.id == id } ?: error("المستخدم غير موجود")
            val newHash = if (!rawPin.isNullOrBlank()) AccountingCalculator.hashPin(rawPin) else existing.pinHash
            settingsDao.updateUser(
                existing.copy(
                    fullName = fullName.trim(),
                    username = username.trim().lowercase(),
                    pinHash = newHash,
                    role = role,
                    isActive = isActive
                )
            )
            id
        }
    }

    suspend fun deleteUser(userId: Long): Result<Unit> = runCatching {
        val all = settingsDao.getAllUsers()
        val target = all.find { it.id == userId } ?: return@runCatching
        if (target.role == UserRole.ADMIN && all.count { it.role == UserRole.ADMIN && it.isActive } <= 1) {
            error("لا يمكن حذف آخر مدير نظام نشط")
        }
        settingsDao.deleteUserById(userId)
    }

    // --- Backup & Restore (JSON) ---
    suspend fun exportBackupJson(): String {
        ensureInitialized()
        val payload = BackupPayload(
            settings = getSettings(),
            accounts = accountDao.getAll(),
            users = settingsDao.getAllUsers(),
            contacts = contactDao.getAll(),
            products = productDao.getAll(),
            journalEntries = journalDao.getAllEntries(),
            journalLines = journalDao.getAllLines(),
            invoices = invoiceDao.getAll(),
            invoiceItems = invoiceDao.getAllItems(),
            vouchers = voucherDao.getAll(),
            installments = installmentDao.getAll(),
            stockMovements = stockMovementDao.getAll()
        )
        return gson.toJson(payload)
    }

    suspend fun restoreBackupJson(json: String): Result<Unit> = runCatching {
        val payload = gson.fromJson(json, BackupPayload::class.java)
            ?: error("ملف النسخة الاحتياطية غير صالح")
        require(payload.accounts.isNotEmpty()) { "ملف النسخة الاحتياطية لا يحتوي على شجرة الحسابات" }

        db.withTransaction {
            // Clear in FK-safe order
            journalDao.deleteAllLines()
            journalDao.deleteAllEntries()
            invoiceDao.deleteAllItems()
            invoiceDao.deleteAllInvoices()
            installmentDao.deleteAll()
            voucherDao.deleteAll()
            stockMovementDao.deleteAll()
            productDao.deleteAll()
            contactDao.deleteAll()
            accountDao.deleteAll()
            settingsDao.deleteAllUsers()

            // Restore in FK-safe order
            settingsDao.upsert(payload.settings.copy(id = 1))
            accountDao.insertAll(payload.accounts)
            settingsDao.insertAllUsers(payload.users.ifEmpty { DatabaseSeeder.defaultUsers() })
            contactDao.insertAll(payload.contacts)
            productDao.insertAll(payload.products)
            journalDao.insertAllEntries(payload.journalEntries)
            journalDao.insertLines(payload.journalLines)
            invoiceDao.insertAllInvoices(payload.invoices)
            invoiceDao.insertItems(payload.invoiceItems)
            voucherDao.insertAll(payload.vouchers)
            installmentDao.insertAll(payload.installments)
            stockMovementDao.insertAll(payload.stockMovements)
        }
    }

    // --- Demo Data & Factory Reset ---
    suspend fun resetAllTransactionsAndData(): Result<Unit> = runCatching {
        db.withTransaction {
            journalDao.deleteAllLines()
            journalDao.deleteAllEntries()
            invoiceDao.deleteAllItems()
            invoiceDao.deleteAllInvoices()
            installmentDao.deleteAll()
            voucherDao.deleteAll()
            stockMovementDao.deleteAll()
            productDao.deleteAll()
            contactDao.deleteAll()
            accountDao.deleteAll()
            accountDao.insertAll(DatabaseSeeder.defaultChartOfAccounts())
        }
    }

    suspend fun loadDemoData(): Result<Unit> = runCatching {
        resetAllTransactionsAndData().getOrThrow()
        ensureInitialized()
        val now = System.currentTimeMillis()
        val day = 86_400_000L

        val cashIqd = requireAccount(SystemAccountCode.CASH_IQD)
        val cashUsd = requireAccount(SystemAccountCode.CASH_USD)
        val bankAcc = requireAccount(SystemAccountCode.BANK)
        val capitalAcc = requireAccount(SystemAccountCode.OWNERS_CAPITAL)
        val arAcc = requireAccount(SystemAccountCode.ACCOUNTS_RECEIVABLE)
        val apAcc = requireAccount(SystemAccountCode.ACCOUNTS_PAYABLE)
        val rentAcc = requireAccount(SystemAccountCode.RENT_EXPENSE)
        val salaryAcc = requireAccount(SystemAccountCode.SALARIES_EXPENSE)
        val utilAcc = requireAccount(SystemAccountCode.UTILITIES_EXPENSE)

        // 1. Opening Capital Injection (35,000,000 IQD Cash + 15,000,000 IQD Bank + $5,000 USD Cash = 7,500,000 IQD)
        postManualJournalEntry(
            dateMillis = now - 45 * day,
            description = "قيد إيداع رأس المال الافتتاحي للشركة",
            currency = "IQD",
            exchangeRate = 1500.0,
            createdBy = "المدير العام",
            lines = listOf(
                JournalLineDraft(accountId = cashIqd.id, debit = 35_000_000.0, foreignAmount = 35_000_000.0, currency = "IQD", memo = "رأس مال نقدي بالدينار"),
                JournalLineDraft(accountId = bankAcc.id, debit = 15_000_000.0, foreignAmount = 15_000_000.0, currency = "IQD", memo = "إيداع مصرفي"),
                JournalLineDraft(accountId = cashUsd.id, debit = 7_500_000.0, foreignAmount = 5000.0, currency = "USD", memo = "رأس مال 5,000 دولار"),
                JournalLineDraft(accountId = capitalAcc.id, credit = 57_500_000.0, foreignAmount = 57_500_000.0, currency = "IQD", memo = "رأس المال المدفوع")
            )
        ).getOrThrow()

        // 2. Contacts (Customers, Suppliers & Importers)
        val cust1 = saveContact(ContactEntity(name = "شركة النور التجارية", type = ContactType.CUSTOMER, phone = "07701234567", address = "بغداد - الكرادة", creditLimit = 10_000_000.0)).getOrThrow()
        val cust2 = saveContact(ContactEntity(name = "مكتب الرشيد للإلكترونيات", type = ContactType.CUSTOMER, phone = "07809876543", address = "بغداد - شارع الصناعة", creditLimit = 8_000_000.0)).getOrThrow()
        val cust3 = saveContact(ContactEntity(name = "مجمع البصرة الحديث", type = ContactType.CUSTOMER, phone = "07714455667", address = "البصرة - العشار", creditLimit = 15_000_000.0)).getOrThrow()
        val sup1 = saveContact(ContactEntity(name = "شركة الرافدين للاستيراد", type = ContactType.IMPORTER, phone = "07705551122", address = "بغداد - جميلة / دبي")).getOrThrow()
        val imp2 = saveContact(ContactEntity(name = "مؤسسة الخليج للاستيراد المباشر", type = ContactType.IMPORTER, phone = "07719998877", address = "الصين - غوانزو / البصرة")).getOrThrow()
        val sup2 = saveContact(ContactEntity(name = "مجموعة دجلة للتجهيزات", type = ContactType.SUPPLIER, phone = "07902223344", address = "أربيل - شارع 100")).getOrThrow()

        // Ensure demo Telegram QR is visible if blank
        val currentSettings = getSettings()
        if (currentSettings.qrChannelUrl.isBlank()) {
            settingsDao.upsert(currentSettings.copy(qrChannelLabel = "قناة التلغرام", qrChannelUrl = "https://t.me/AlMizanStore", showQrOnInvoices = true))
        }

        // 3. Products with Importer, Cost (السعر علينا), Wholesale (جملة), and Retail (مفرد)
        val p1 = productDao.insert(ProductEntity(sku = "ALM-000101", name = "لابتوب Dell Latitude 15", category = "حواسيب", unit = "جهاز", purchasePrice = 750_000.0, wholesalePrice = 860_000.0, salePrice = 950_000.0, importerId = sup1, importerName = "شركة الرافدين للاستيراد", importCostUsd = 500.0, stockQuantity = 0.0, minStockLevel = 4.0))
        val p2 = productDao.insert(ProductEntity(sku = "ALM-000102", name = "طابعة ليزرية HP Pro", category = "طابعات", unit = "قطعة", purchasePrice = 240_000.0, wholesalePrice = 290_000.0, salePrice = 325_000.0, importerId = sup1, importerName = "شركة الرافدين للاستيراد", importCostUsd = 160.0, stockQuantity = 0.0, minStockLevel = 5.0))
        val p3 = productDao.insert(ProductEntity(sku = "ALM-000103", name = "شاشة Samsung 27 بوصة", category = "شاشات", unit = "قطعة", purchasePrice = 210_000.0, wholesalePrice = 250_000.0, salePrice = 285_000.0, importerId = imp2, importerName = "مؤسسة الخليج للاستيراد المباشر", importCostUsd = 140.0, stockQuantity = 0.0, minStockLevel = 5.0))
        val p4 = productDao.insert(ProductEntity(sku = "ALM-000104", name = "جهاز UPS حماية 1500VA", category = "طاقة", unit = "قطعة", purchasePrice = 95_000.0, wholesalePrice = 115_000.0, salePrice = 135_000.0, importerId = sup2, importerName = "مجموعة دجلة للتجهيزات", importCostUsd = 63.33, stockQuantity = 0.0, minStockLevel = 8.0))
        val p5 = productDao.insert(ProductEntity(sku = "ALM-000105", name = "لوحة مفاتيح وماوس لاسلكي", category = "ملحقات", unit = "طقم", purchasePrice = 28_000.0, wholesalePrice = 36_000.0, salePrice = 45_000.0, importerId = imp2, importerName = "مؤسسة الخليج للاستيراد المباشر", importCostUsd = 18.67, stockQuantity = 0.0, minStockLevel = 10.0))

        // 4. Purchase Invoices
        createInvoice(
            type = InvoiceType.PURCHASE,
            contactId = sup1,
            contactName = "شركة الرافدين للاستيراد",
            dateMillis = now - 38 * day,
            dueDateMillis = now - 8 * day,
            currency = "IQD",
            exchangeRate = 1500.0,
            items = listOf(
                InvoiceDraftItem(p1, "لابتوب Dell Latitude 15", "جهاز", 15.0, 750_000.0, 750_000.0),
                InvoiceDraftItem(p2, "طابعة ليزرية HP Pro", "قطعة", 18.0, 240_000.0, 240_000.0),
                InvoiceDraftItem(p3, "شاشة Samsung 27 بوصة", "قطعة", 20.0, 210_000.0, 210_000.0)
            ),
            discountAmount = 270_000.0,
            taxRatePercent = 0.0,
            paidAmount = 14_000_000.0,
            paymentAccountId = bankAcc.id,
            notes = "توريد دفعة الأجهزة الأساسية",
            createdBy = "المدير العام"
        ).getOrThrow()

        createInvoice(
            type = InvoiceType.PURCHASE,
            contactId = sup2,
            contactName = "مجموعة دجلة للتجهيزات",
            dateMillis = now - 30 * day,
            dueDateMillis = now + 15 * day,
            currency = "USD",
            exchangeRate = 1500.0,
            items = listOf(
                InvoiceDraftItem(p4, "جهاز UPS حماية 1500VA", "قطعة", 25.0, 63.33, 95_000.0),
                InvoiceDraftItem(p5, "لوحة مفاتيح وماوس لاسلكي", "طقم", 40.0, 18.67, 28_000.0)
            ),
            discountAmount = 0.0,
            taxRatePercent = 0.0,
            paidAmount = 1500.0,
            paymentAccountId = cashUsd.id,
            notes = "شراء بالدولار الأمريكي",
            createdBy = "المدير العام"
        ).getOrThrow()

        // 5. Sales Invoices (Cash, Partial with Installments, USD Sale)
        createInvoice(
            type = InvoiceType.SALE,
            contactId = cust1,
            contactName = "شركة النور التجارية",
            dateMillis = now - 25 * day,
            dueDateMillis = now - 5 * day,
            currency = "IQD",
            exchangeRate = 1500.0,
            items = listOf(
                InvoiceDraftItem(p1, "لابتوب Dell Latitude 15", "جهاز", 6.0, 950_000.0, 750_000.0),
                InvoiceDraftItem(p3, "شاشة Samsung 27 بوصة", "قطعة", 8.0, 285_000.0, 210_000.0)
            ),
            discountAmount = 180_000.0,
            taxRatePercent = 0.0,
            paidAmount = 4_800_000.0,
            paymentAccountId = cashIqd.id,
            notes = "تجهيز مكاتب الفرع الجديد - تقسيط المتبقي",
            installmentCount = 3,
            installmentIntervalDays = 15,
            createdBy = "المدير العام"
        ).getOrThrow()

        createInvoice(
            type = InvoiceType.SALE,
            contactId = cust2,
            contactName = "مكتب الرشيد للإلكترونيات",
            dateMillis = now - 16 * day,
            dueDateMillis = now + 10 * day,
            currency = "IQD",
            exchangeRate = 1500.0,
            items = listOf(
                InvoiceDraftItem(p2, "طابعة ليزرية HP Pro", "قطعة", 14.0, 325_000.0, 240_000.0),
                InvoiceDraftItem(p5, "لوحة مفاتيح وماوس لاسلكي", "طقم", 25.0, 45_000.0, 28_000.0)
            ),
            discountAmount = 75_000.0,
            taxRatePercent = 0.0,
            paidAmount = 5_600_000.0,
            paymentAccountId = cashIqd.id,
            notes = "بيع نقدي كامل",
            createdBy = "المدير العام"
        ).getOrThrow()

        createInvoice(
            type = InvoiceType.SALE,
            contactId = cust3,
            contactName = "مجمع البصرة الحديث",
            dateMillis = now - 6 * day,
            dueDateMillis = now + 20 * day,
            currency = "USD",
            exchangeRate = 1500.0,
            items = listOf(
                InvoiceDraftItem(p1, "لابتوب Dell Latitude 15", "جهاز", 6.0, 640.0, 750_000.0),
                InvoiceDraftItem(p4, "جهاز UPS حماية 1500VA", "قطعة", 19.0, 92.0, 95_000.0)
            ),
            discountAmount = 88.0,
            taxRatePercent = 0.0,
            paidAmount = 3000.0,
            paymentAccountId = cashUsd.id,
            notes = "فاتورة بيع بالدولار - الباقي على دفعتين",
            installmentCount = 2,
            installmentIntervalDays = 20,
            createdBy = "المدير العام"
        ).getOrThrow()

        // 6. Operating Expenses & Supplier/Customer Vouchers
        createVoucher(
            type = VoucherType.EXPENSE,
            dateMillis = now - 20 * day,
            contactId = null,
            contactName = "إيجار المعرض",
            invoiceId = null,
            installmentId = null,
            cashAccountId = cashIqd.id,
            counterAccountId = rentAcc.id,
            amount = 1_200_000.0,
            currency = "IQD",
            exchangeRate = 1500.0,
            description = "إيجار المعرض والمخزن الشهري",
            createdBy = "المحاسب الرئيسي"
        ).getOrThrow()

        createVoucher(
            type = VoucherType.EXPENSE,
            dateMillis = now - 10 * day,
            contactId = null,
            contactName = "رواتب الموظفين",
            invoiceId = null,
            installmentId = null,
            cashAccountId = bankAcc.id,
            counterAccountId = salaryAcc.id,
            amount = 2_100_000.0,
            currency = "IQD",
            exchangeRate = 1500.0,
            description = "رواتب كادر المبيعات والمحاسبة",
            createdBy = "المحاسب الرئيسي"
        ).getOrThrow()

        createVoucher(
            type = VoucherType.EXPENSE,
            dateMillis = now - 4 * day,
            contactId = null,
            contactName = "كهرباء وإنترنت",
            invoiceId = null,
            installmentId = null,
            cashAccountId = cashIqd.id,
            counterAccountId = utilAcc.id,
            amount = 280_000.0,
            currency = "IQD",
            exchangeRate = 1500.0,
            description = "أجور المولدة والإنترنت الشهري",
            createdBy = "المحاسب الرئيسي"
        ).getOrThrow()

        createVoucher(
            type = VoucherType.PAYMENT,
            dateMillis = now - 12 * day,
            contactId = sup1,
            contactName = "شركة الرافدين للاستيراد",
            invoiceId = null,
            installmentId = null,
            cashAccountId = cashIqd.id,
            counterAccountId = apAcc.id,
            amount = 2_500_000.0,
            currency = "IQD",
            exchangeRate = 1500.0,
            description = "دفعة على الحساب للمورد",
            createdBy = "المدير العام"
        ).getOrThrow()

        createVoucher(
            type = VoucherType.RECEIPT,
            dateMillis = now - 2 * day,
            contactId = cust1,
            contactName = "شركة النور التجارية",
            invoiceId = null,
            installmentId = null,
            cashAccountId = cashIqd.id,
            counterAccountId = arAcc.id,
            amount = 1_000_000.0,
            currency = "IQD",
            exchangeRate = 1500.0,
            description = "دفعة تحصيل من العميل",
            createdBy = "موظف المبيعات"
        ).getOrThrow()
    }

    // --- Internal Helpers ---
    private suspend fun requireAccount(code: String): AccountEntity {
        return accountDao.getByCode(code) ?: error("الحساب القياسي ($code) غير موجود في شجرة الحسابات")
    }

    private suspend fun postJournalInternal(
        dateMillis: Long,
        description: String,
        referenceType: String,
        referenceId: Long?,
        currency: String,
        exchangeRate: Double,
        createdBy: String,
        lines: List<JournalLineDraft>
    ): Long {
        require(AccountingCalculator.isBalanced(lines)) { "لا يمكن ترحيل قيد غير متوازن" }
        val seq = journalDao.countEntries() + 1
        val entryNumber = "JE-${seq.toString().padStart(4, '0')}"
        val entryId = journalDao.insertEntry(
            JournalEntryEntity(
                entryNumber = entryNumber,
                dateMillis = dateMillis,
                description = description,
                referenceType = referenceType,
                referenceId = referenceId,
                currency = currency,
                exchangeRate = exchangeRate,
                createdBy = createdBy
            )
        )
        journalDao.insertLines(
            lines.map { l ->
                JournalLineEntity(
                    entryId = entryId,
                    accountId = l.accountId,
                    debit = AccountingCalculator.round2(l.debit),
                    credit = AccountingCalculator.round2(l.credit),
                    foreignAmount = AccountingCalculator.round2(l.foreignAmount),
                    currency = l.currency,
                    memo = l.memo,
                    contactId = l.contactId
                )
            }
        )
        return entryId
    }
}
