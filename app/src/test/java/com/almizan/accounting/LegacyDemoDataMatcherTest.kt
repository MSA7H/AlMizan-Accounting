package com.almizan.accounting

import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.LegacyDemoDataMatcher
import org.junit.Assert.*
import org.junit.Test

class LegacyDemoDataMatcherTest {

    private val demoProduct = ProductEntity(
        id = 1,
        sku = "ALM-000101",
        name = "لابتوب Dell Latitude 15",
        stockQuantity = 0.0
    )
    private val realProduct = ProductEntity(
        id = 2,
        sku = "ALM-000201",
        name = "جهاز عميل حقيقي",
        stockQuantity = 10.0
    )
    private val demoCustomer = ContactEntity(
        id = 10,
        name = "شركة النور التجارية",
        type = ContactType.CUSTOMER,
        phone = "07701234567",
        balanceBase = 0.0
    )
    private val demoSupplier = ContactEntity(
        id = 11,
        name = "مجموعة دجلة للتجهيزات",
        type = ContactType.SUPPLIER,
        phone = "07902223344",
        balanceBase = 0.0
    )
    private val realCustomer = ContactEntity(
        id = 12,
        name = "عميل حقيقي",
        type = ContactType.CUSTOMER,
        phone = "07711112222",
        balanceBase = 50_000.0
    )

    @Test
    fun emptyDatabase_isNotTreatedAsDemo() {
        assertFalse(
            LegacyDemoDataMatcher.isPureLegacyDemoDataset(
                products = emptyList(),
                contacts = emptyList(),
                invoices = emptyList(),
                vouchers = emptyList(),
                journalEntries = emptyList()
            )
        )
    }

    @Test
    fun pureDemoDataset_isDetectedForCleanPurge() {
        val demoInvoice = InvoiceEntity(
            id = 1,
            invoiceNumber = "INV-1",
            type = InvoiceType.SALE,
            contactId = demoCustomer.id,
            contactName = demoCustomer.name,
            dateMillis = 1L,
            notes = "بيع نقدي كامل"
        )
        val demoEntry = JournalEntryEntity(
            id = 1,
            entryNumber = "JE-1",
            dateMillis = 1L,
            description = "قيد إيداع رأس المال الافتتاحي للشركة",
            referenceType = "MANUAL"
        )
        assertTrue(
            LegacyDemoDataMatcher.isPureLegacyDemoDataset(
                products = listOf(demoProduct),
                contacts = listOf(demoCustomer, demoSupplier),
                invoices = listOf(demoInvoice),
                vouchers = emptyList(),
                journalEntries = listOf(demoEntry)
            )
        )
    }

    @Test
    fun mixedDataset_neverTriggersFullReset_andOnlyRemovesUnreferencedDemoRows() {
        val realInvoice = InvoiceEntity(
            id = 2,
            invoiceNumber = "INV-2",
            type = InvoiceType.SALE,
            contactId = realCustomer.id,
            contactName = realCustomer.name,
            dateMillis = 2L,
            notes = "فاتورة بيع حقيقية"
        )
        val realItem = InvoiceItemEntity(
            id = 1,
            invoiceId = realInvoice.id,
            productId = realProduct.id,
            productName = realProduct.name,
            unit = "قطعة",
            quantity = 1.0,
            unitPrice = 100_000.0,
            costPriceBase = 80_000.0,
            lineTotal = 100_000.0
        )

        assertFalse(
            LegacyDemoDataMatcher.isPureLegacyDemoDataset(
                products = listOf(demoProduct, realProduct),
                contacts = listOf(demoCustomer, demoSupplier, realCustomer),
                invoices = listOf(realInvoice),
                vouchers = emptyList(),
                journalEntries = emptyList()
            )
        )

        val removableProducts = LegacyDemoDataMatcher.findRemovableDemoProductIds(
            products = listOf(demoProduct, realProduct),
            invoiceItems = listOf(realItem)
        )
        assertEquals(listOf(demoProduct.id), removableProducts)

        val removableContacts = LegacyDemoDataMatcher.findRemovableDemoContactIds(
            contacts = listOf(demoCustomer, demoSupplier, realCustomer),
            invoices = listOf(realInvoice),
            vouchers = emptyList()
        )
        assertEquals(listOf(demoCustomer.id, demoSupplier.id), removableContacts)
    }
}
