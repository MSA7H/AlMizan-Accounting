package com.almizan.accounting

import com.almizan.accounting.data.local.entity.CompanySettingsEntity
import com.almizan.accounting.data.local.entity.SyncMode
import com.almizan.accounting.util.InvoiceCreateSyncPayload
import com.almizan.accounting.util.InvoiceItemSyncPayload
import com.almizan.accounting.util.SyncCodec
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class SyncModelsTest {

    @Test
    fun `pairing QR encodes and decodes bridge and supabase settings accurately`() {
        val original = CompanySettingsEntity(
            syncEnabled = true,
            syncMode = SyncMode.SUPABASE,
            syncShopCode = "Baghdad_Shop-1",
            bridgeHost = "192.168.1.55",
            bridgePort = 9191,
            bridgeToken = "SECRET-77",
            syncCloudUrl = "https://demo-shop.supabase.co",
            syncApiKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9",
            defaultA4Printer = "HP LaserJet P1102",
            defaultTsplPrinter = "Xprinter XP-365B"
        )

        val qr = SyncCodec.encodePairingQr(original)
        assertTrue(qr.startsWith(SyncCodec.PAIRING_PREFIX))

        val decoded = SyncCodec.decodePairingQr(qr)
        assertNotNull(decoded)
        assertEquals(SyncMode.SUPABASE, decoded!!.mode)
        assertEquals("Baghdad_Shop-1", decoded.shop)
        assertEquals("192.168.1.55", decoded.host)
        assertEquals(9191, decoded.port)
        assertEquals("SECRET-77", decoded.token)
        assertEquals("https://demo-shop.supabase.co", decoded.cloudUrl)
        assertEquals("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9", decoded.apiKey)
        assertEquals("HP LaserJet P1102", decoded.a4Printer)
        assertEquals("Xprinter XP-365B", decoded.tsplPrinter)
    }

    @Test
    fun `invalid QR returns null cleanly`() {
        assertNull(SyncCodec.decodePairingQr("https://t.me/AlMizanStore"))
        assertNull(SyncCodec.decodePairingQr("ALMIZAN_PAIR:not-valid-base64!!!"))
    }

    @Test
    fun `shop code sanitization removes unsafe path chars`() {
        assertEquals("shop_123", SyncCodec.sanitizeShopCode("  ../shop_123!@#  "))
        assertEquals("almizan_shop", SyncCodec.sanitizeShopCode("   "))
    }

    @Test
    fun `base64 utf8 preserves Arabic seller names and mixed unit invoice payloads`() {
        val payload = InvoiceCreateSyncPayload(
            invoiceNumber = "INV-A4F2-0001",
            type = "SALE",
            contactName = "شركة النور التجارية",
            contactType = "CUSTOMER",
            hasContact = true,
            dateMillis = 1766300000000L,
            currency = "IQD",
            exchangeRate = 1500.0,
            items = listOf(
                InvoiceItemSyncPayload(
                    productSku = "ALM-1001",
                    productName = "صابون فاخر",
                    unit = "قطعة",
                    quantity = 16.0,
                    unitPrice = 2000.0,
                    costPriceBase = 1200.0,
                    quantityDisplay = "1 درزن و 4 قطعة"
                )
            ),
            paidAmount = 32000.0,
            paymentAccountCode = "1001",
            createdBy = "أحمد — أدمن 2",
            priceTier = "WHOLESALE"
        )
        val json = Gson().toJson(payload)
        val b64 = SyncCodec.toBase64Utf8(json)
        val restoredJson = SyncCodec.fromBase64Utf8(b64)
        val restored = Gson().fromJson(restoredJson, InvoiceCreateSyncPayload::class.java)

        assertEquals("INV-A4F2-0001", restored.invoiceNumber)
        assertEquals("أحمد — أدمن 2", restored.createdBy)
        assertEquals("1 درزن و 4 قطعة", restored.items.first().quantityDisplay)
        assertEquals(16.0, restored.items.first().quantity, 0.001)
    }

    @Test
    fun `merging remote shared settings preserves local device sync and bridge config`() {
        val localDevice2 = CompanySettingsEntity(
            companyName = "الاسم القديم",
            exchangeRate = 1500.0,
            darkMode = true,
            bridgeHost = "192.168.1.99",
            bridgePort = 9192,
            bridgeToken = "LOCAL_TOK",
            syncEnabled = true,
            syncMode = SyncMode.WINDOWS_BRIDGE,
            syncShopCode = "my_shop",
            syncCloudUrl = "https://local.supabase.co",
            syncApiKey = "LOCAL_KEY"
        )
        val remoteFromDevice1 = CompanySettingsEntity(
            companyName = "شركة الميزان المحدّثة",
            exchangeRate = 1525.0,
            invoiceTitleSale = "قائمة بيع جملة",
            invoiceQrSizePt = 84,
            darkMode = false,
            bridgeHost = "10.0.0.5",
            syncEnabled = false,
            syncShopCode = "other_shop"
        )

        val merged = SyncCodec.mergeSharedSettings(localDevice2, SyncCodec.toSharedSettingsPayload(remoteFromDevice1))

        // Shared company/invoice fields updated
        assertEquals("شركة الميزان المحدّثة", merged.companyName)
        assertEquals(1525.0, merged.exchangeRate, 0.001)
        assertEquals("قائمة بيع جملة", merged.invoiceTitleSale)
        assertEquals(84, merged.invoiceQrSizePt)

        // Device-local fields preserved untouched
        assertTrue(merged.darkMode)
        assertEquals("192.168.1.99", merged.bridgeHost)
        assertEquals(9192, merged.bridgePort)
        assertEquals("LOCAL_TOK", merged.bridgeToken)
        assertTrue(merged.syncEnabled)
        assertEquals(SyncMode.WINDOWS_BRIDGE, merged.syncMode)
        assertEquals("my_shop", merged.syncShopCode)
        assertEquals("https://local.supabase.co", merged.syncCloudUrl)
        assertEquals("LOCAL_KEY", merged.syncApiKey)
    }

    @Test
    fun `supabase sql schema contains both sync tables`() {
        val sql = SyncCodec.SUPABASE_SETUP_SQL
        assertTrue(sql.contains("almizan_sync_events"))
        assertTrue(sql.contains("almizan_sync_snapshots"))
        assertTrue(sql.contains("event_id text not null unique"))
    }
}
