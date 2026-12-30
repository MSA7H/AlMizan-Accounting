package com.almizan.accounting

import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.util.InvoiceNotesSyncPayload
import com.almizan.accounting.util.SyncCodec
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class ProductCategoryAndExpenseTest {

    @Test
    fun productCategoryHelper_handlesParseAddDedupeRemoveAndDefaultProtection() {
        val defaults = ProductCategoryHelper.parseCategories("")
        assertTrue(defaults.contains(ProductCategoryHelper.DEFAULT_CATEGORY))
        assertTrue(defaults.size >= 5)

        val addedCsv = ProductCategoryHelper.addCategory(ProductCategoryHelper.DEFAULT_CATEGORIES_CSV, "أدوات كهربائية")
        val afterAdd = ProductCategoryHelper.parseCategories(addedCsv)
        assertTrue(afterAdd.contains("أدوات كهربائية"))

        // Duplicate should not be added twice
        val dedupedCsv = ProductCategoryHelper.addCategory(addedCsv, "  أدوات كهربائية  ")
        assertEquals(afterAdd.size, ProductCategoryHelper.parseCategories(dedupedCsv).size)

        // Removing custom category removes it cleanly
        val afterRemoveCsv = ProductCategoryHelper.removeCategory(dedupedCsv, "أدوات كهربائية")
        assertFalse(ProductCategoryHelper.parseCategories(afterRemoveCsv).contains("أدوات كهربائية"))

        // Default category "عام" must NEVER be removed
        val tryRemoveDefaultCsv = ProductCategoryHelper.removeCategory(afterRemoveCsv, ProductCategoryHelper.DEFAULT_CATEGORY)
        assertTrue(ProductCategoryHelper.parseCategories(tryRemoveDefaultCsv).contains(ProductCategoryHelper.DEFAULT_CATEGORY))
    }

    @Test
    fun syncCodec_preservesCategoriesAndDefaultInvoiceNote_andSanitizesLegacyJson() {
        val original = CompanySettingsEntity(
            companyName = "متجر الميزان",
            invoiceDefaultNote = "البضاعة لا ترد بعد الاستلام",
            productCategoriesCsv = ProductCategoryHelper.addCategory(ProductCategoryHelper.DEFAULT_CATEGORIES_CSV, "كماليات")
        )
        val payload = SyncCodec.toSharedSettingsPayload(original)
        val merged = SyncCodec.mergeSharedSettings(CompanySettingsEntity(), payload)
        assertEquals("البضاعة لا ترد بعد الاستلام", merged.invoiceDefaultNote)
        assertTrue(ProductCategoryHelper.parseCategories(merged.productCategoriesCsv).contains("كماليات"))

        // Legacy JSON missing new v1.6.1 fields should sanitize without NPE
        val legacyJson = """{"id":1,"companyName":"شركة قديمة"}"""
        val raw = Gson().fromJson(legacyJson, CompanySettingsEntity::class.java)
        val sanitized = SyncCodec.sanitizeDeserializedSettings(raw)
        assertEquals("", sanitized.invoiceDefaultNote)
        assertTrue(ProductCategoryHelper.parseCategories(sanitized.productCategoriesCsv).contains("عام"))

        val notePayload = InvoiceNotesSyncPayload(invoiceNumber = "INV-0001", notes = "ملاحظة معدّلة")
        val decoded = Gson().fromJson(Gson().toJson(notePayload), InvoiceNotesSyncPayload::class.java)
        assertEquals("INV-0001", decoded.invoiceNumber)
        assertEquals("ملاحظة معدّلة", decoded.notes)
    }

    @Test
    fun expensesAndAccruedObligations_deductProfitImmediately_andSettleWithoutDoubleCounting() {
        val accCash = AccountEntity(id = 1, code = SystemAccountCode.CASH_IQD, nameAr = "صندوق الدينار", type = AccountType.ASSET, isSystem = true)
        val accInv = AccountEntity(id = 2, code = SystemAccountCode.INVENTORY, nameAr = "المخزون", type = AccountType.ASSET, isSystem = true)
        val accAccrued = AccountEntity(id = 3, code = SystemAccountCode.ACCRUED_EXPENSES, nameAr = "مصاريف ورواتب مستحقة", type = AccountType.LIABILITY, isSystem = true)
        val accCapital = AccountEntity(id = 4, code = SystemAccountCode.OWNERS_CAPITAL, nameAr = "رأس المال", type = AccountType.EQUITY, isSystem = true)
        val accSales = AccountEntity(id = 5, code = SystemAccountCode.SALES_REVENUE, nameAr = "إيراد المبيعات", type = AccountType.REVENUE, isSystem = true)
        val accCogs = AccountEntity(id = 6, code = SystemAccountCode.COGS, nameAr = "تكلفة البضاعة المباعة", type = AccountType.EXPENSE, isSystem = true)
        val accRent = AccountEntity(id = 7, code = SystemAccountCode.RENT_EXPENSE, nameAr = "إيجار المحل", type = AccountType.EXPENSE, isSystem = true)
        val accUtilities = AccountEntity(id = 8, code = SystemAccountCode.UTILITIES_EXPENSE, nameAr = "كهرباء ومولدة", type = AccountType.EXPENSE, isSystem = true)
        val accounts = listOf(accCash, accInv, accAccrued, accCapital, accSales, accCogs, accRent, accUtilities)

        val entries = mutableListOf<JournalEntryEntity>()
        val lines = mutableListOf<JournalLineEntity>()
        val now = 1_700_000_000_000L

        // 1. Opening Capital: Cash 2,000,000 + Inventory 1,000,000 = Capital 3,000,000
        entries.add(JournalEntryEntity(id = 1, entryNumber = "JE-1", dateMillis = now, description = "قيد افتتاحي"))
        lines.add(JournalLineEntity(entryId = 1, accountId = accCash.id, debit = 2_000_000.0))
        lines.add(JournalLineEntity(entryId = 1, accountId = accInv.id, debit = 1_000_000.0))
        lines.add(JournalLineEntity(entryId = 1, accountId = accCapital.id, credit = 3_000_000.0))

        // 2. Cash Sale: 1,000,000 (COGS 600,000 -> Gross Profit = 400,000)
        entries.add(JournalEntryEntity(id = 2, entryNumber = "JE-2", dateMillis = now + 1000, description = "فاتورة بيع"))
        lines.add(JournalLineEntity(entryId = 2, accountId = accCash.id, debit = 1_000_000.0))
        lines.add(JournalLineEntity(entryId = 2, accountId = accSales.id, credit = 1_000_000.0))
        lines.add(JournalLineEntity(entryId = 2, accountId = accCogs.id, debit = 600_000.0))
        lines.add(JournalLineEntity(entryId = 2, accountId = accInv.id, credit = 600_000.0))

        // 3. Paid Expense (Rent 100,000 from Cash) -> Net Profit drops to 300,000
        entries.add(JournalEntryEntity(id = 3, entryNumber = "JE-3", dateMillis = now + 2000, description = "مصروف إيجار مدفوع"))
        lines.add(JournalLineEntity(entryId = 3, accountId = accRent.id, debit = 100_000.0))
        lines.add(JournalLineEntity(entryId = 3, accountId = accCash.id, credit = 100_000.0))

        // 4. Unpaid Accrued Obligation (Utilities 50,000 -> CR 2103) -> Net Profit drops immediately to 250,000!
        entries.add(JournalEntryEntity(id = 4, entryNumber = "JE-4", dateMillis = now + 3000, description = "التزام مستحق كهرباء ومولدة"))
        lines.add(JournalLineEntity(entryId = 4, accountId = accUtilities.id, debit = 50_000.0))
        lines.add(JournalLineEntity(entryId = 4, accountId = accAccrued.id, credit = 50_000.0))

        val incomeBeforeSettle = AccountingCalculator.computeIncomeStatement(accounts, entries, lines)
        val tbBeforeSettle = AccountingCalculator.computeTrialBalance(accounts, entries, lines)
        val bsBeforeSettle = AccountingCalculator.computeBalanceSheet(accounts, entries, lines)
        val balancesBeforeSettle = AccountingCalculator.computeAccountBalances(accounts, entries, lines).associateBy { it.account.code }

        assertEquals(400_000.0, incomeBeforeSettle.grossProfit, 0.01)
        assertEquals(150_000.0, incomeBeforeSettle.totalOperatingExpenses, 0.01)
        assertEquals(250_000.0, incomeBeforeSettle.netProfit, 0.01)
        assertEquals(50_000.0, balancesBeforeSettle[SystemAccountCode.ACCRUED_EXPENSES]!!.balance, 0.01)
        assertEquals(2_900_000.0, balancesBeforeSettle[SystemAccountCode.CASH_IQD]!!.balance, 0.01)
        assertTrue(tbBeforeSettle.isBalanced)
        assertTrue(bsBeforeSettle.isBalanced)

        // 5. Settle the Accrued Obligation later from Cash (DR 2103 / CR 1101)
        // Net Profit MUST stay 250,000 (no double-deduction), Accrued becomes 0, Cash drops by 50,000!
        entries.add(JournalEntryEntity(id = 5, entryNumber = "JE-5", dateMillis = now + 4000, description = "تسديد التزام مستحق"))
        lines.add(JournalLineEntity(entryId = 5, accountId = accAccrued.id, debit = 50_000.0))
        lines.add(JournalLineEntity(entryId = 5, accountId = accCash.id, credit = 50_000.0))

        val incomeAfterSettle = AccountingCalculator.computeIncomeStatement(accounts, entries, lines)
        val tbAfterSettle = AccountingCalculator.computeTrialBalance(accounts, entries, lines)
        val bsAfterSettle = AccountingCalculator.computeBalanceSheet(accounts, entries, lines)
        val balancesAfterSettle = AccountingCalculator.computeAccountBalances(accounts, entries, lines).associateBy { it.account.code }

        assertEquals(150_000.0, incomeAfterSettle.totalOperatingExpenses, 0.01)
        assertEquals(250_000.0, incomeAfterSettle.netProfit, 0.01)
        assertEquals(0.0, balancesAfterSettle[SystemAccountCode.ACCRUED_EXPENSES]!!.balance, 0.01)
        assertEquals(2_850_000.0, balancesAfterSettle[SystemAccountCode.CASH_IQD]!!.balance, 0.01)
        assertTrue(tbAfterSettle.isBalanced)
        assertTrue(bsAfterSettle.isBalanced)
    }
}
