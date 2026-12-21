package com.almizan.accounting.domain

import com.almizan.accounting.data.local.entity.*
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

/**
 * Pure deterministic double-entry accounting engine and financial statement calculator.
 * Shared directly between the Android repository and JUnit unit tests.
 */
object AccountingCalculator {

    private const val EPSILON = 0.01

    fun round2(value: Double): Double = round(value * 100.0) / 100.0

    fun toBaseCurrency(
        amount: Double,
        currency: String,
        baseCurrency: String,
        exchangeRate: Double
    ): Double {
        if (currency.equals(baseCurrency, ignoreCase = true) || exchangeRate <= 0.0) {
            return round2(amount)
        }
        // Standard convention: exchangeRate = how many baseCurrency units equal 1 secondaryCurrency (e.g., 1 USD = 1500 IQD)
        return if (baseCurrency.equals("IQD", ignoreCase = true) && !currency.equals("IQD", ignoreCase = true)) {
            round2(amount * exchangeRate)
        } else if (!baseCurrency.equals("IQD", ignoreCase = true) && currency.equals("IQD", ignoreCase = true)) {
            round2(amount / exchangeRate)
        } else {
            round2(amount * exchangeRate)
        }
    }

    fun fromBaseCurrency(
        baseAmount: Double,
        targetCurrency: String,
        baseCurrency: String,
        exchangeRate: Double
    ): Double {
        if (targetCurrency.equals(baseCurrency, ignoreCase = true) || exchangeRate <= 0.0) {
            return round2(baseAmount)
        }
        return if (baseCurrency.equals("IQD", ignoreCase = true) && !targetCurrency.equals("IQD", ignoreCase = true)) {
            round2(baseAmount / exchangeRate)
        } else if (!baseCurrency.equals("IQD", ignoreCase = true) && targetCurrency.equals("IQD", ignoreCase = true)) {
            round2(baseAmount * exchangeRate)
        } else {
            round2(baseAmount / exchangeRate)
        }
    }

    fun calculateInvoiceTotals(
        items: List<InvoiceDraftItem>,
        discountAmount: Double,
        taxRatePercent: Double,
        paidAmount: Double,
        currency: String,
        baseCurrency: String,
        exchangeRate: Double
    ): InvoiceCalculation {
        val subtotal = round2(items.sumOf { round2(it.quantity * it.unitPrice) })
        val safeDiscount = round2(discountAmount.coerceIn(0.0, subtotal))
        val taxable = round2(max(0.0, subtotal - safeDiscount))
        val taxAmount = round2(taxable * (taxRatePercent.coerceAtLeast(0.0) / 100.0))
        val total = round2(taxable + taxAmount)
        val safePaid = round2(paidAmount.coerceIn(0.0, total))
        val remaining = round2(max(0.0, total - safePaid))

        val totalBase = toBaseCurrency(total, currency, baseCurrency, exchangeRate)
        val paidBase = toBaseCurrency(safePaid, currency, baseCurrency, exchangeRate)
        val remainingBase = round2(max(0.0, totalBase - paidBase))

        val status = when {
            remaining <= EPSILON -> InvoiceStatus.PAID
            safePaid <= EPSILON -> InvoiceStatus.UNPAID
            else -> InvoiceStatus.PARTIAL
        }

        return InvoiceCalculation(
            subtotal = subtotal,
            discountAmount = safeDiscount,
            taxableAmount = taxable,
            taxAmount = taxAmount,
            totalAmount = total,
            paidAmount = safePaid,
            remainingAmount = remaining,
            totalBaseAmount = totalBase,
            paidBaseAmount = paidBase,
            remainingBaseAmount = remainingBase,
            status = status
        )
    }

    fun computeWeightedAverageCost(
        currentStock: Double,
        currentCostBase: Double,
        addedQty: Double,
        addedUnitCostBase: Double
    ): Double {
        if (addedQty <= 0.0) return round2(currentCostBase)
        val effectiveCurrentStock = max(0.0, currentStock)
        val totalQty = effectiveCurrentStock + addedQty
        if (totalQty <= 0.0) return round2(addedUnitCostBase)
        val totalValue = (effectiveCurrentStock * currentCostBase) + (addedQty * addedUnitCostBase)
        return round2(totalValue / totalQty)
    }

    fun isBalanced(lines: List<JournalLineDraft>): Boolean {
        if (lines.size < 2) return false
        val totalDebit = round2(lines.sumOf { it.debit })
        val totalCredit = round2(lines.sumOf { it.credit })
        return totalDebit > 0.0 && abs(totalDebit - totalCredit) < EPSILON
    }

    /**
     * Builds balanced double-entry journal lines for a Sales Invoice, including discount, tax, and COGS.
     */
    fun buildSalesInvoiceLines(
        calc: InvoiceCalculation,
        items: List<InvoiceDraftItem>,
        currency: String,
        baseCurrency: String,
        exchangeRate: Double,
        contactId: Long?,
        paymentAccountId: Long,
        arAccountId: Long,
        salesRevenueAccountId: Long,
        salesDiscountAccountId: Long,
        taxPayableAccountId: Long,
        cogsAccountId: Long,
        inventoryAccountId: Long,
        memo: String
    ): List<JournalLineDraft> {
        val lines = mutableListOf<JournalLineDraft>()
        val subtotalBase = toBaseCurrency(calc.subtotal, currency, baseCurrency, exchangeRate)
        val discountBase = toBaseCurrency(calc.discountAmount, currency, baseCurrency, exchangeRate)
        val taxBase = toBaseCurrency(calc.taxAmount, currency, baseCurrency, exchangeRate)
        // Reconcile any 0.01 rounding difference onto subtotalBase so debits == credits strictly
        val revenueCreditBase = round2(calc.totalBaseAmount + discountBase - taxBase)

        if (calc.paidBaseAmount > EPSILON) {
            lines.add(
                JournalLineDraft(
                    accountId = paymentAccountId,
                    debit = calc.paidBaseAmount,
                    foreignAmount = calc.paidAmount,
                    currency = currency,
                    memo = "تحصيل نقدي - $memo",
                    contactId = contactId
                )
            )
        }
        if (calc.remainingBaseAmount > EPSILON) {
            lines.add(
                JournalLineDraft(
                    accountId = arAccountId,
                    debit = calc.remainingBaseAmount,
                    foreignAmount = calc.remainingAmount,
                    currency = currency,
                    memo = "ذمم عملاء - $memo",
                    contactId = contactId
                )
            )
        }
        if (discountBase > EPSILON) {
            lines.add(
                JournalLineDraft(
                    accountId = salesDiscountAccountId,
                    debit = discountBase,
                    foreignAmount = calc.discountAmount,
                    currency = currency,
                    memo = "خصم مسموح به - $memo"
                )
            )
        }
        if (revenueCreditBase > EPSILON) {
            lines.add(
                JournalLineDraft(
                    accountId = salesRevenueAccountId,
                    credit = revenueCreditBase,
                    foreignAmount = calc.subtotal,
                    currency = currency,
                    memo = "إيراد مبيعات - $memo"
                )
            )
        }
        if (taxBase > EPSILON) {
            lines.add(
                JournalLineDraft(
                    accountId = taxPayableAccountId,
                    credit = taxBase,
                    foreignAmount = calc.taxAmount,
                    currency = currency,
                    memo = "ضريبة مبيعات مستحقة - $memo"
                )
            )
        }

        // Cost of Goods Sold (Perpetual Inventory System)
        val totalCogsBase = round2(items.sumOf { round2(it.quantity * it.costPriceBase) })
        if (totalCogsBase > EPSILON) {
            lines.add(
                JournalLineDraft(
                    accountId = cogsAccountId,
                    debit = totalCogsBase,
                    foreignAmount = totalCogsBase,
                    currency = baseCurrency,
                    memo = "تكلفة بضاعة مباعة - $memo"
                )
            )
            lines.add(
                JournalLineDraft(
                    accountId = inventoryAccountId,
                    credit = totalCogsBase,
                    foreignAmount = totalCogsBase,
                    currency = baseCurrency,
                    memo = "صرف من المخزون - $memo"
                )
            )
        }
        return lines
    }

    /**
     * Builds balanced double-entry journal lines for a Purchase Invoice.
     */
    fun buildPurchaseInvoiceLines(
        calc: InvoiceCalculation,
        currency: String,
        baseCurrency: String,
        exchangeRate: Double,
        contactId: Long?,
        paymentAccountId: Long,
        apAccountId: Long,
        inventoryAccountId: Long,
        purchaseDiscountAccountId: Long,
        memo: String
    ): List<JournalLineDraft> {
        val lines = mutableListOf<JournalLineDraft>()
        val discountBase = toBaseCurrency(calc.discountAmount, currency, baseCurrency, exchangeRate)
        val inventoryDebitBase = round2(calc.totalBaseAmount + discountBase)

        if (inventoryDebitBase > EPSILON) {
            lines.add(
                JournalLineDraft(
                    accountId = inventoryAccountId,
                    debit = inventoryDebitBase,
                    foreignAmount = round2(calc.totalAmount + calc.discountAmount),
                    currency = currency,
                    memo = "مشتريات مخزون - $memo"
                )
            )
        }
        if (calc.paidBaseAmount > EPSILON) {
            lines.add(
                JournalLineDraft(
                    accountId = paymentAccountId,
                    credit = calc.paidBaseAmount,
                    foreignAmount = calc.paidAmount,
                    currency = currency,
                    memo = "دفع نقدي للمورد - $memo",
                    contactId = contactId
                )
            )
        }
        if (calc.remainingBaseAmount > EPSILON) {
            lines.add(
                JournalLineDraft(
                    accountId = apAccountId,
                    credit = calc.remainingBaseAmount,
                    foreignAmount = calc.remainingAmount,
                    currency = currency,
                    memo = "ذمم موردين - $memo",
                    contactId = contactId
                )
            )
        }
        if (discountBase > EPSILON) {
            lines.add(
                JournalLineDraft(
                    accountId = purchaseDiscountAccountId,
                    credit = discountBase,
                    foreignAmount = calc.discountAmount,
                    currency = currency,
                    memo = "خصم مكتسب - $memo"
                )
            )
        }
        return lines
    }

    fun generateInstallments(
        invoiceId: Long?,
        invoiceNumber: String,
        contactId: Long?,
        contactName: String,
        type: String,
        totalRemainingAmount: Double,
        count: Int,
        firstDueDateMillis: Long,
        intervalDays: Int,
        currency: String,
        baseCurrency: String,
        exchangeRate: Double
    ): List<InstallmentEntity> {
        if (count <= 0 || totalRemainingAmount <= EPSILON) return emptyList()
        val eachAmount = round2(totalRemainingAmount / count)
        val dayMs = 86_400_000L
        var allocated = 0.0
        return (1..count).map { index ->
            val amt = if (index == count) round2(totalRemainingAmount - allocated) else eachAmount
            allocated = round2(allocated + amt)
            InstallmentEntity(
                invoiceId = invoiceId,
                invoiceNumber = invoiceNumber,
                contactId = contactId,
                contactName = contactName,
                type = type,
                installmentNumber = index,
                totalInstallments = count,
                dueDateMillis = firstDueDateMillis + ((index - 1).toLong() * intervalDays * dayMs),
                amount = amt,
                paidAmount = 0.0,
                currency = currency,
                exchangeRate = exchangeRate,
                baseAmount = toBaseCurrency(amt, currency, baseCurrency, exchangeRate),
                status = InstallmentStatus.PENDING
            )
        }
    }

    fun computeAccountBalances(
        accounts: List<AccountEntity>,
        entries: List<JournalEntryEntity>,
        lines: List<JournalLineEntity>,
        fromMillis: Long? = null,
        toMillis: Long? = null
    ): List<AccountBalance> {
        val validEntryIds = entries.asSequence()
            .filter { entry ->
                (fromMillis == null || entry.dateMillis >= fromMillis) &&
                    (toMillis == null || entry.dateMillis <= toMillis)
            }
            .map { it.id }
            .toHashSet()

        val debitMap = HashMap<Long, Double>()
        val creditMap = HashMap<Long, Double>()
        for (line in lines) {
            if (line.entryId !in validEntryIds) continue
            debitMap[line.accountId] = round2((debitMap[line.accountId] ?: 0.0) + line.debit)
            creditMap[line.accountId] = round2((creditMap[line.accountId] ?: 0.0) + line.credit)
        }

        return accounts.map { acc ->
            val dr = debitMap[acc.id] ?: 0.0
            val cr = creditMap[acc.id] ?: 0.0
            val bal = if (AccountType.isDebitNormal(acc.type)) round2(dr - cr) else round2(cr - dr)
            AccountBalance(acc, dr, cr, bal)
        }
    }

    fun computeTrialBalance(
        accounts: List<AccountEntity>,
        entries: List<JournalEntryEntity>,
        lines: List<JournalLineEntity>,
        asOfMillis: Long? = null
    ): TrialBalanceReport {
        val balances = computeAccountBalances(accounts, entries, lines, null, asOfMillis)
        val rows = balances.filter { it.totalDebit > EPSILON || it.totalCredit > EPSILON }
            .map { ab ->
                val netDebit = round2(ab.totalDebit - ab.totalCredit)
                val drBal = if (netDebit > 0.0) netDebit else 0.0
                val crBal = if (netDebit < 0.0) abs(netDebit) else 0.0
                TrialBalanceRow(
                    account = ab.account,
                    debitTurnover = ab.totalDebit,
                    creditTurnover = ab.totalCredit,
                    debitBalance = drBal,
                    creditBalance = crBal
                )
            }
        val totDrTurn = round2(rows.sumOf { it.debitTurnover })
        val totCrTurn = round2(rows.sumOf { it.creditTurnover })
        val totDrBal = round2(rows.sumOf { it.debitBalance })
        val totCrBal = round2(rows.sumOf { it.creditBalance })
        val balanced = abs(totDrTurn - totCrTurn) < EPSILON && abs(totDrBal - totCrBal) < EPSILON

        return TrialBalanceReport(
            rows = rows,
            totalDebitTurnover = totDrTurn,
            totalCreditTurnover = totCrTurn,
            totalDebitBalance = totDrBal,
            totalCreditBalance = totCrBal,
            isBalanced = balanced
        )
    }

    fun computeIncomeStatement(
        accounts: List<AccountEntity>,
        entries: List<JournalEntryEntity>,
        lines: List<JournalLineEntity>,
        fromMillis: Long? = null,
        toMillis: Long? = null
    ): IncomeStatementReport {
        val balances = computeAccountBalances(accounts, entries, lines, fromMillis, toMillis)
        val revenueItems = balances.filter {
            it.account.type == AccountType.REVENUE && abs(it.balance) > EPSILON
        }
        val cogsItems = balances.filter {
            it.account.type == AccountType.EXPENSE &&
                (it.account.code == SystemAccountCode.COGS || it.account.code.startsWith("51")) &&
                abs(it.balance) > EPSILON
        }
        val expenseItems = balances.filter {
            it.account.type == AccountType.EXPENSE &&
                it.account.code != SystemAccountCode.COGS &&
                !it.account.code.startsWith("51") &&
                abs(it.balance) > EPSILON
        }

        val totalRev = round2(revenueItems.sumOf { it.balance })
        val totalCogs = round2(cogsItems.sumOf { it.balance })
        val grossProfit = round2(totalRev - totalCogs)
        val totalOpEx = round2(expenseItems.sumOf { it.balance })
        val netProfit = round2(grossProfit - totalOpEx)
        val margin = if (totalRev > EPSILON) round2((netProfit / totalRev) * 100.0) else 0.0

        return IncomeStatementReport(
            fromMillis = fromMillis,
            toMillis = toMillis,
            revenueItems = revenueItems,
            cogsItems = cogsItems,
            expenseItems = expenseItems,
            totalRevenue = totalRev,
            totalCogs = totalCogs,
            grossProfit = grossProfit,
            totalOperatingExpenses = totalOpEx,
            netProfit = netProfit,
            profitMarginPercent = margin
        )
    }

    fun computeBalanceSheet(
        accounts: List<AccountEntity>,
        entries: List<JournalEntryEntity>,
        lines: List<JournalLineEntity>,
        asOfMillis: Long? = null
    ): BalanceSheetReport {
        val balances = computeAccountBalances(accounts, entries, lines, null, asOfMillis)
        val incomeStatement = computeIncomeStatement(accounts, entries, lines, null, asOfMillis)

        val assets = balances.filter { it.account.type == AccountType.ASSET && abs(it.balance) > EPSILON }
        val liabilities = balances.filter { it.account.type == AccountType.LIABILITY && abs(it.balance) > EPSILON }
        val equity = balances.filter { it.account.type == AccountType.EQUITY && abs(it.balance) > EPSILON }

        val totalAssets = round2(assets.sumOf { it.balance })
        val totalLiabilities = round2(liabilities.sumOf { it.balance })
        val baseEquity = round2(equity.sumOf { it.balance })
        val totalEquityWithIncome = round2(baseEquity + incomeStatement.netProfit)
        val balanced = abs(totalAssets - (totalLiabilities + totalEquityWithIncome)) < EPSILON

        return BalanceSheetReport(
            asOfMillis = asOfMillis,
            assets = assets,
            liabilities = liabilities,
            equity = equity,
            currentNetIncome = incomeStatement.netProfit,
            totalAssets = totalAssets,
            totalLiabilities = totalLiabilities,
            totalEquityWithNetIncome = totalEquityWithIncome,
            isBalanced = balanced
        )
    }

    fun computeAccountLedger(
        account: AccountEntity,
        entries: List<JournalEntryEntity>,
        lines: List<JournalLineEntity>
    ): List<LedgerRow> {
        val entryMap = entries.associateBy { it.id }
        val accountLines = lines.filter { it.accountId == account.id }
            .mapNotNull { line -> entryMap[line.entryId]?.let { entry -> entry to line } }
            .sortedWith(compareBy<Pair<JournalEntryEntity, JournalLineEntity>> { it.first.dateMillis }.thenBy { it.second.id })

        var running = 0.0
        val debitNormal = AccountType.isDebitNormal(account.type)
        return accountLines.map { (entry, line) ->
            running = if (debitNormal) {
                round2(running + line.debit - line.credit)
            } else {
                round2(running + line.credit - line.debit)
            }
            LedgerRow(
                entryId = entry.id,
                entryNumber = entry.entryNumber,
                dateMillis = entry.dateMillis,
                description = entry.description,
                memo = line.memo.ifBlank { entry.description },
                debit = line.debit,
                credit = line.credit,
                runningBalance = running
            )
        }
    }

    fun computeContactStatement(
        contact: ContactEntity,
        invoices: List<InvoiceEntity>,
        vouchers: List<VoucherEntity>
    ): List<ContactStatementRow> {
        data class RawEvent(
            val dateMillis: Long,
            val ref: String,
            val label: String,
            val desc: String,
            val debit: Double,
            val credit: Double
        )

        val events = mutableListOf<RawEvent>()
        val linkedVoucherSums = vouchers
            .filter { it.invoiceId != null }
            .groupBy { it.invoiceId!! }
            .mapValues { (_, list) -> round2(list.sumOf { it.baseAmount }) }

        invoices.filter { it.contactId == contact.id && it.status != InvoiceStatus.VOID }.forEach { inv ->
            val isCustomer = contact.type == ContactType.CUSTOMER
            if ((isCustomer && inv.type == InvoiceType.SALE) || (!isCustomer && inv.type == InvoiceType.PURCHASE)) {
                events.add(
                    RawEvent(
                        dateMillis = inv.dateMillis,
                        ref = inv.invoiceNumber,
                        label = InvoiceType.labelAr(inv.type),
                        desc = inv.notes.ifBlank { "${InvoiceType.labelAr(inv.type)} رقم ${inv.invoiceNumber}" },
                        debit = inv.totalBaseAmount,
                        credit = 0.0
                    )
                )
                val subsequentVouchers = linkedVoucherSums[inv.id] ?: 0.0
                val initialPaid = round2(max(0.0, inv.paidBaseAmount - subsequentVouchers))
                if (initialPaid > EPSILON) {
                    events.add(
                        RawEvent(
                            dateMillis = inv.dateMillis + 1,
                            ref = inv.invoiceNumber,
                            label = if (isCustomer) "دفعة فاتورة" else "سداد فاتورة",
                            desc = "الدفعة الفورية للفاتورة ${inv.invoiceNumber}",
                            debit = 0.0,
                            credit = initialPaid
                        )
                    )
                }
            }
        }

        vouchers.filter { it.contactId == contact.id }.forEach { v ->
            val reducesDebt = (contact.type == ContactType.CUSTOMER && v.type == VoucherType.RECEIPT) ||
                (ContactType.isVendor(contact.type) && v.type == VoucherType.PAYMENT)
            events.add(
                RawEvent(
                    dateMillis = v.dateMillis,
                    ref = v.voucherNumber,
                    label = VoucherType.labelAr(v.type),
                    desc = v.description.ifBlank { VoucherType.labelAr(v.type) },
                    debit = if (reducesDebt) 0.0 else v.baseAmount,
                    credit = if (reducesDebt) v.baseAmount else 0.0
                )
            )
        }

        var running = 0.0
        return events.sortedBy { it.dateMillis }.map { e ->
            running = round2(running + e.debit - e.credit)
            ContactStatementRow(
                dateMillis = e.dateMillis,
                referenceNumber = e.ref,
                typeLabel = e.label,
                description = e.desc,
                debit = e.debit,
                credit = e.credit,
                runningBalance = running
            )
        }
    }

    /**
     * Generates a unique sequential serial barcode (e.g., ALM-000101, ALM-000102...)
     * guaranteed not to collide with any existing SKU in inventory.
     */
    fun generateNextSerialBarcode(existingSkus: Collection<String>, prefix: String = "ALM"): String {
        val cleanPrefix = prefix.trim().uppercase().ifBlank { "ALM" }
        val regex = Regex("^${Regex.escape(cleanPrefix)}-(\\d+)$")
        var maxNum = 100L
        val normalizedSet = existingSkus.map { it.trim().uppercase() }.toHashSet()
        for (sku in normalizedSet) {
            val match = regex.matchEntire(sku)
            val num = match?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (num != null && num > maxNum) maxNum = num
        }
        var next = maxNum + 1
        var candidate = "$cleanPrefix-${next.toString().padStart(6, '0')}"
        while (candidate in normalizedSet) {
            next++
            candidate = "$cleanPrefix-${next.toString().padStart(6, '0')}"
        }
        return candidate
    }

    /**
     * Normalizes a Telegram handle (@channel) or short URL (t.me/channel) into a scannable HTTPS URL.
     */
    fun normalizeChannelUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        return when {
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("@") -> "https://t.me/${trimmed.removePrefix("@").trim()}"
            trimmed.startsWith("t.me/", ignoreCase = true) -> "https://$trimmed"
            else -> trimmed
        }
    }

    fun calculateProfitMarginPercent(cost: Double, sellPrice: Double): Double {
        if (cost <= 0.0) return 0.0
        return round2(((sellPrice - cost) / cost) * 100.0)
    }

    fun hashPin(pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest("ALMIZAN_SALT_2026:$pin".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
