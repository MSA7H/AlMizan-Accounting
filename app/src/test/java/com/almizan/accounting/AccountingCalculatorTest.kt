package com.almizan.accounting

import com.almizan.accounting.data.local.DatabaseSeeder
import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.domain.InvoiceDraftItem
import com.almizan.accounting.domain.JournalLineDraft
import org.junit.Assert.*
import org.junit.Test

class AccountingCalculatorTest {

    @Test
    fun dualCurrencyConversion_iqdAndUsd_isAccurate() {
        val usdToIqd = AccountingCalculator.toBaseCurrency(100.0, "USD", "IQD", 1500.0)
        assertEquals(150_000.0, usdToIqd, 0.01)

        val iqdBackToUsd = AccountingCalculator.fromBaseCurrency(150_000.0, "USD", "IQD", 1500.0)
        assertEquals(100.0, iqdBackToUsd, 0.01)

        val sameCurrency = AccountingCalculator.toBaseCurrency(500_000.0, "IQD", "IQD", 1500.0)
        assertEquals(500_000.0, sameCurrency, 0.01)
    }

    @Test
    fun salesInvoice_doubleEntryWithDiscountTaxPartialPaymentAndCogs_isStrictlyBalanced() {
        val items = listOf(
            InvoiceDraftItem(productId = 1, productName = "Laptop", quantity = 2.0, unitPrice = 600.0, costPriceBase = 700_000.0),
            InvoiceDraftItem(productId = 2, productName = "Mouse", quantity = 5.0, unitPrice = 20.0, costPriceBase = 20_000.0)
        )
        // Subtotal = 1300 USD, discount = 100 USD -> taxable = 1200 USD, tax 5% = 60 USD -> total = 1260 USD
        val calc = AccountingCalculator.calculateInvoiceTotals(
            items = items,
            discountAmount = 100.0,
            taxRatePercent = 5.0,
            paidAmount = 500.0,
            currency = "USD",
            baseCurrency = "IQD",
            exchangeRate = 1500.0
        )

        assertEquals(1300.0, calc.subtotal, 0.01)
        assertEquals(60.0, calc.taxAmount, 0.01)
        assertEquals(1260.0, calc.totalAmount, 0.01)
        assertEquals(760.0, calc.remainingAmount, 0.01)
        assertEquals(InvoiceStatus.PARTIAL, calc.status)
        assertEquals(1_890_000.0, calc.totalBaseAmount, 0.01)

        val lines = AccountingCalculator.buildSalesInvoiceLines(
            calc = calc,
            items = items,
            currency = "USD",
            baseCurrency = "IQD",
            exchangeRate = 1500.0,
            contactId = 10L,
            paymentAccountId = 2L,
            arAccountId = 4L,
            salesRevenueAccountId = 15L,
            salesDiscountAccountId = 26L,
            taxPayableAccountId = 9L,
            cogsAccountId = 19L,
            inventoryAccountId = 5L,
            memo = "INV-0001"
        )

        assertTrue("Sales invoice journal entry must be balanced", AccountingCalculator.isBalanced(lines))
        val totalDebit = lines.sumOf { it.debit }
        val totalCredit = lines.sumOf { it.credit }
        assertEquals(totalDebit, totalCredit, 0.01)
    }

    @Test
    fun purchaseInvoice_weightedAverageCostAndBalancedJournal() {
        val avgCost = AccountingCalculator.computeWeightedAverageCost(
            currentStock = 10.0,
            currentCostBase = 100_000.0,
            addedQty = 10.0,
            addedUnitCostBase = 120_000.0
        )
        assertEquals(110_000.0, avgCost, 0.01)

        val items = listOf(InvoiceDraftItem(1, "Printer", "قطعة", 5.0, 200.0, 300_000.0))
        val calc = AccountingCalculator.calculateInvoiceTotals(
            items = items,
            discountAmount = 50.0,
            taxRatePercent = 0.0,
            paidAmount = 400.0,
            currency = "USD",
            baseCurrency = "IQD",
            exchangeRate = 1500.0
        )
        val lines = AccountingCalculator.buildPurchaseInvoiceLines(
            calc = calc,
            currency = "USD",
            baseCurrency = "IQD",
            exchangeRate = 1500.0,
            contactId = 20L,
            paymentAccountId = 2L,
            apAccountId = 8L,
            inventoryAccountId = 5L,
            purchaseDiscountAccountId = 17L,
            memo = "PUR-0001"
        )
        assertTrue(AccountingCalculator.isBalanced(lines))
    }

    @Test
    fun installmentsSchedule_exactSumWithRoundingOnFinalInstallment() {
        val schedule = AccountingCalculator.generateInstallments(
            invoiceId = 1L,
            invoiceNumber = "INV-0001",
            contactId = 5L,
            contactName = "عميل اختبار",
            type = "RECEIVABLE",
            totalRemainingAmount = 1000.0,
            count = 3,
            firstDueDateMillis = 1_700_000_000_000L,
            intervalDays = 30,
            currency = "USD",
            baseCurrency = "IQD",
            exchangeRate = 1500.0
        )
        assertEquals(3, schedule.size)
        assertEquals(1000.0, schedule.sumOf { it.amount }, 0.001)
        assertEquals(333.33, schedule[0].amount, 0.001)
        assertEquals(333.34, schedule[2].amount, 0.001)
    }

    @Test
    fun fullFinancialStatements_trialBalanceIncomeStatementAndBalanceSheetEquationHold() {
        val accounts = DatabaseSeeder.defaultChartOfAccounts().mapIndexed { idx, acc ->
            acc.copy(id = (idx + 1).toLong())
        }
        fun accId(code: String) = accounts.first { it.code == code }.id

        val entries = listOf(
            JournalEntryEntity(id = 1, entryNumber = "JE-0001", dateMillis = 1000L, description = "رأس مال"),
            JournalEntryEntity(id = 2, entryNumber = "JE-0002", dateMillis = 2000L, description = "شراء مخزون"),
            JournalEntryEntity(id = 3, entryNumber = "JE-0003", dateMillis = 3000L, description = "بيع بضاعة وتكلفة"),
            JournalEntryEntity(id = 4, entryNumber = "JE-0004", dateMillis = 4000L, description = "مصروف إيجار")
        )
        val lines = listOf(
            // 1. Capital 10,000,000 IQD into Cash
            JournalLineEntity(id = 1, entryId = 1, accountId = accId(SystemAccountCode.CASH_IQD), debit = 10_000_000.0),
            JournalLineEntity(id = 2, entryId = 1, accountId = accId(SystemAccountCode.OWNERS_CAPITAL), credit = 10_000_000.0),
            // 2. Purchase 4,000,000 IQD Inventory (2,500,000 cash + 1,500,000 AP)
            JournalLineEntity(id = 3, entryId = 2, accountId = accId(SystemAccountCode.INVENTORY), debit = 4_000_000.0),
            JournalLineEntity(id = 4, entryId = 2, accountId = accId(SystemAccountCode.CASH_IQD), credit = 2_500_000.0),
            JournalLineEntity(id = 5, entryId = 2, accountId = accId(SystemAccountCode.ACCOUNTS_PAYABLE), credit = 1_500_000.0),
            // 3. Sale 3,500,000 IQD (2,000,000 cash + 1,500,000 AR), COGS = 2,000,000 IQD
            JournalLineEntity(id = 6, entryId = 3, accountId = accId(SystemAccountCode.CASH_IQD), debit = 2_000_000.0),
            JournalLineEntity(id = 7, entryId = 3, accountId = accId(SystemAccountCode.ACCOUNTS_RECEIVABLE), debit = 1_500_000.0),
            JournalLineEntity(id = 8, entryId = 3, accountId = accId(SystemAccountCode.SALES_REVENUE), credit = 3_500_000.0),
            JournalLineEntity(id = 9, entryId = 3, accountId = accId(SystemAccountCode.COGS), debit = 2_000_000.0),
            JournalLineEntity(id = 10, entryId = 3, accountId = accId(SystemAccountCode.INVENTORY), credit = 2_000_000.0),
            // 4. Rent Expense 500,000 IQD cash
            JournalLineEntity(id = 11, entryId = 4, accountId = accId(SystemAccountCode.RENT_EXPENSE), debit = 500_000.0),
            JournalLineEntity(id = 12, entryId = 4, accountId = accId(SystemAccountCode.CASH_IQD), credit = 500_000.0)
        )

        val tb = AccountingCalculator.computeTrialBalance(accounts, entries, lines)
        assertTrue("Trial balance must be balanced", tb.isBalanced)
        assertEquals(tb.totalDebitBalance, tb.totalCreditBalance, 0.01)

        val inc = AccountingCalculator.computeIncomeStatement(accounts, entries, lines)
        assertEquals(3_500_000.0, inc.totalRevenue, 0.01)
        assertEquals(2_000_000.0, inc.totalCogs, 0.01)
        assertEquals(1_500_000.0, inc.grossProfit, 0.01)
        assertEquals(500_000.0, inc.totalOperatingExpenses, 0.01)
        assertEquals(1_000_000.0, inc.netProfit, 0.01)

        val bs = AccountingCalculator.computeBalanceSheet(accounts, entries, lines)
        assertTrue("Balance sheet equation Assets == Liabilities + Equity + Net Income must hold", bs.isBalanced)
        // Cash = 9M, AR = 1.5M, Inventory = 2M -> Total Assets = 12.5M
        assertEquals(12_500_000.0, bs.totalAssets, 0.01)
        // AP = 1.5M, Capital 10M + Net Profit 1M = 11M -> Total L+E = 12.5M
        assertEquals(1_500_000.0, bs.totalLiabilities, 0.01)
        assertEquals(11_000_000.0, bs.totalEquityWithNetIncome, 0.01)
    }

    @Test
    fun contactStatement_doesNotDoubleCountLinkedVoucherPayments() {
        val customer = ContactEntity(id = 1, name = "عميل أ", type = ContactType.CUSTOMER, balanceBase = 300_000.0)
        val invoice = InvoiceEntity(
            id = 10,
            invoiceNumber = "INV-0001",
            type = InvoiceType.SALE,
            contactId = 1,
            contactName = "عميل أ",
            dateMillis = 1000L,
            totalAmount = 1_000_000.0,
            paidAmount = 700_000.0, // 400k initial + 300k subsequent voucher
            remainingAmount = 300_000.0,
            totalBaseAmount = 1_000_000.0,
            paidBaseAmount = 700_000.0,
            remainingBaseAmount = 300_000.0,
            status = InvoiceStatus.PARTIAL
        )
        val voucher = VoucherEntity(
            id = 5,
            voucherNumber = "RCV-0001",
            type = VoucherType.RECEIPT,
            dateMillis = 2000L,
            contactId = 1,
            contactName = "عميل أ",
            invoiceId = 10,
            cashAccountId = 1,
            counterAccountId = 4,
            amount = 300_000.0,
            baseAmount = 300_000.0,
            description = "دفعة ثانية"
        )

        val rows = AccountingCalculator.computeContactStatement(customer, listOf(invoice), listOf(voucher))
        assertEquals(3, rows.size)
        assertEquals(300_000.0, rows.last().runningBalance, 0.01)
    }

    @Test
    fun pinHash_isDeterministicAndDistinct() {
        val h1 = AccountingCalculator.hashPin("1234")
        val h2 = AccountingCalculator.hashPin("1234")
        val h3 = AccountingCalculator.hashPin("4321")
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
        assertEquals(64, h1.length)
    }

    @Test
    fun unbalancedJournal_isRejected() {
        val badLines = listOf(
            JournalLineDraft(accountId = 1, debit = 100.0),
            JournalLineDraft(accountId = 2, credit = 90.0)
        )
        assertFalse(AccountingCalculator.isBalanced(badLines))
    }

    @Test
    fun serialBarcodeGenerator_incrementsUniquelyWithoutCollision() {
        val first = AccountingCalculator.generateNextSerialBarcode(emptyList())
        assertEquals("ALM-000101", first)

        val next = AccountingCalculator.generateNextSerialBarcode(listOf("ALM-000101", "ALM-000105", "OTHER-999"))
        assertEquals("ALM-000106", next)
    }

    @Test
    fun telegramUrlNormalizer_andProfitMarginCalculator() {
        assertEquals("https://t.me/AlMizanStore", AccountingCalculator.normalizeChannelUrl("@AlMizanStore"))
        assertEquals("https://t.me/MyShop", AccountingCalculator.normalizeChannelUrl("t.me/MyShop"))
        assertEquals("https://example.com", AccountingCalculator.normalizeChannelUrl("https://example.com"))
        assertEquals(25.0, AccountingCalculator.calculateProfitMarginPercent(100_000.0, 125_000.0), 0.01)
    }

    @Test
    fun importerContactStatement_tracksPurchasesAndPaymentsCorrectly() {
        val importer = ContactEntity(id = 9, name = "مستورد الخليج", type = ContactType.IMPORTER, balanceBase = 2_000_000.0)
        val purchase = InvoiceEntity(
            id = 20,
            invoiceNumber = "PUR-0001",
            type = InvoiceType.PURCHASE,
            contactId = 9,
            contactName = "مستورد الخليج",
            dateMillis = 1000L,
            totalBaseAmount = 5_000_000.0,
            paidBaseAmount = 3_000_000.0,
            remainingBaseAmount = 2_000_000.0,
            status = InvoiceStatus.PARTIAL
        )
        val payment = VoucherEntity(
            id = 8,
            voucherNumber = "PAY-0001",
            type = VoucherType.PAYMENT,
            dateMillis = 2000L,
            contactId = 9,
            contactName = "مستورد الخليج",
            invoiceId = 20,
            cashAccountId = 1,
            counterAccountId = 8,
            amount = 1_000_000.0,
            baseAmount = 1_000_000.0,
            description = "دفعة للمستورد"
        )
        val rows = AccountingCalculator.computeContactStatement(importer, listOf(purchase), listOf(payment))
        assertEquals(3, rows.size)
        assertEquals(2_000_000.0, rows.last().runningBalance, 0.01)
    }
}
