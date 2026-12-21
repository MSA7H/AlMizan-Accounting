package com.almizan.accounting.util

import com.almizan.accounting.data.local.entity.CompanySettingsEntity
import com.almizan.accounting.data.local.entity.SyncMode
import com.google.gson.Gson
import java.nio.charset.StandardCharsets
import java.util.Base64

object SyncOpType {
    const val PRODUCT_UPSERT = "PRODUCT_UPSERT"
    const val STOCK_ADJUST = "STOCK_ADJUST"
    const val CONTACT_UPSERT = "CONTACT_UPSERT"
    const val CONTACT_DELETE = "CONTACT_DELETE"
    const val INVOICE_CREATE = "INVOICE_CREATE"
    const val INVOICE_VOID = "INVOICE_VOID"
    const val VOUCHER_CREATE = "VOUCHER_CREATE"
    const val JOURNAL_MANUAL = "JOURNAL_MANUAL"
    const val ACCOUNT_CREATE = "ACCOUNT_CREATE"
    const val ACCOUNT_DELETE = "ACCOUNT_DELETE"
    const val USER_UPSERT = "USER_UPSERT"
    const val USER_DELETE = "USER_DELETE"
    const val SETTINGS_UPDATE = "SETTINGS_UPDATE"
}

data class RemoteSyncEvent(
    val seq: Long = 0L,
    val eventId: String = "",
    val deviceId: String = "",
    val actor: String = "",
    val timestampMillis: Long = 0L,
    val opType: String = "",
    val payloadJson: String = ""
)

data class RemoteSyncSnapshot(
    val exists: Boolean = false,
    val snapshotId: String = "",
    val snapshotSeq: Long = 0L,
    val actor: String = "",
    val timestampMillis: Long = 0L,
    val backupJson: String = ""
)

data class SyncRunResult(
    val pushedCount: Int = 0,
    val pulledCount: Int = 0,
    val appliedCount: Int = 0,
    val remoteHasSnapshot: Boolean = false,
    val remoteSnapshotId: String = "",
    val message: String = ""
)

// --- Event Payloads (using cross-device natural business keys) ---

data class ProductSyncPayload(
    val isNew: Boolean = true,
    val previousSku: String = "",
    val previousName: String = "",
    val sku: String = "",
    val name: String = "",
    val category: String = "عام",
    val unit: String = "قطعة",
    val purchasePrice: Double = 0.0,
    val wholesalePrice: Double = 0.0,
    val salePrice: Double = 0.0,
    val importerName: String = "",
    val importCostUsd: Double = 0.0,
    val openingStock: Double = 0.0,
    val stockDelta: Double = 0.0,
    val minStockLevel: Double = 5.0,
    val midUnitName: String = "",
    val midUnitFactor: Double = 0.0,
    val largeUnitName: String = "",
    val largeUnitFactor: Double = 0.0,
    val largeUnitContainsMid: Double = 0.0,
    val isActive: Boolean = true
)

data class StockAdjustSyncPayload(
    val productSku: String = "",
    val productName: String = "",
    val quantityDelta: Double = 0.0,
    val notes: String = "",
    val createdBy: String = ""
)

data class ContactSyncPayload(
    val isNew: Boolean = true,
    val previousName: String = "",
    val previousType: String = "",
    val name: String = "",
    val type: String = "",
    val phone: String = "",
    val address: String = "",
    val email: String = "",
    val notes: String = "",
    val creditLimit: Double = 0.0,
    val openingBalanceBase: Double = 0.0
)

data class ContactDeleteSyncPayload(
    val name: String = "",
    val type: String = ""
)

data class InvoiceItemSyncPayload(
    val productSku: String = "",
    val productName: String = "",
    val unit: String = "قطعة",
    val quantity: Double = 0.0,
    val unitPrice: Double = 0.0,
    val costPriceBase: Double = 0.0,
    val quantityDisplay: String = ""
)

data class InvoiceCreateSyncPayload(
    val invoiceNumber: String = "",
    val type: String = "",
    val contactName: String = "",
    val contactType: String = "",
    val hasContact: Boolean = false,
    val dateMillis: Long = 0L,
    val dueDateMillis: Long? = null,
    val currency: String = "IQD",
    val exchangeRate: Double = 1500.0,
    val items: List<InvoiceItemSyncPayload> = emptyList(),
    val discountAmount: Double = 0.0,
    val taxRatePercent: Double = 0.0,
    val paidAmount: Double = 0.0,
    val paymentAccountCode: String = "1001",
    val notes: String = "",
    val installmentCount: Int = 0,
    val installmentIntervalDays: Int = 30,
    val createdBy: String = "المدير",
    val priceTier: String = "RETAIL"
)

data class InvoiceVoidSyncPayload(
    val invoiceNumber: String = "",
    val createdBy: String = ""
)

data class VoucherCreateSyncPayload(
    val voucherNumber: String = "",
    val type: String = "",
    val dateMillis: Long = 0L,
    val hasContact: Boolean = false,
    val contactName: String = "",
    val contactType: String = "",
    val invoiceNumber: String? = null,
    val installmentNumber: Int? = null,
    val cashAccountCode: String = "1001",
    val counterAccountCode: String = "1101",
    val amount: Double = 0.0,
    val currency: String = "IQD",
    val exchangeRate: Double = 1500.0,
    val description: String = "",
    val createdBy: String = "المدير"
)

data class JournalLineSyncPayload(
    val accountCode: String = "",
    val debit: Double = 0.0,
    val credit: Double = 0.0,
    val foreignAmount: Double = 0.0,
    val currency: String = "IQD",
    val memo: String = "",
    val contactName: String = "",
    val contactType: String = ""
)

data class JournalManualSyncPayload(
    val entryNumber: String = "",
    val dateMillis: Long = 0L,
    val description: String = "",
    val currency: String = "IQD",
    val exchangeRate: Double = 1500.0,
    val createdBy: String = "المدير",
    val lines: List<JournalLineSyncPayload> = emptyList()
)

data class AccountCreateSyncPayload(
    val code: String = "",
    val nameAr: String = "",
    val nameEn: String = "",
    val type: String = "",
    val currency: String = "IQD"
)

data class AccountDeleteSyncPayload(
    val code: String = ""
)

data class UserUpsertSyncPayload(
    val previousUsername: String = "",
    val fullName: String = "",
    val username: String = "",
    val pinHash: String = "",
    val role: String = "ADMIN",
    val isActive: Boolean = true
)

data class UserDeleteSyncPayload(
    val username: String = ""
)

data class SharedSettingsSyncPayload(
    val companyName: String = "",
    val businessActivity: String = "",
    val phone: String = "",
    val address: String = "",
    val taxNumber: String = "",
    val baseCurrency: String = "IQD",
    val secondaryCurrency: String = "USD",
    val exchangeRate: Double = 1500.0,
    val defaultTaxRate: Double = 0.0,
    val pinEnabled: Boolean = false,
    val invoiceFooter: String = "",
    val labelWidthMm: Int = 50,
    val labelHeightMm: Int = 30,
    val labelGapMm: Int = 2,
    val labelDensity: Int = 10,
    val qrChannelLabel: String = "",
    val qrChannelUrl: String = "",
    val showQrOnInvoices: Boolean = true,
    val qrSecondaryLabel: String = "",
    val qrSecondaryUrl: String = "",
    val showSecondaryQrOnInvoices: Boolean = false,
    val invoiceQrSizePt: Int = 66,
    val bridgeMonochromeOnly: Boolean = true,
    val bridgePrintDpi: Int = 600,
    val bridgeArchivePdf: Boolean = true,
    val invoiceTitleSale: String = "فاتورة مبيعات",
    val invoiceFontScale: Float = 1.0f,
    val invoiceMarginPt: Int = 28,
    val invoiceShowPriceTier: Boolean = true,
    val invoiceShowItemUnit: Boolean = true,
    val invoiceShowNotes: Boolean = true,
    val invoiceShowRemaining: Boolean = true,
    val invoiceShowSignatureLine: Boolean = true,
    val invoiceShowTaxNumber: Boolean = true,
    val invoiceCopiesDefault: Int = 1
)

// --- 1-Tap Pairing QR Payload (shared from Device 1 -> Devices 2 & 3) ---

data class PairingConfig(
    val mode: String = SyncMode.WINDOWS_BRIDGE,
    val shop: String = "almizan_shop",
    val host: String = "",
    val port: Int = 9191,
    val token: String = "",
    val cloudUrl: String = "",
    val apiKey: String = "",
    val a4Printer: String = "",
    val tsplPrinter: String = ""
)

object SyncCodec {
    private val gson = Gson()
    const val PAIRING_PREFIX = "ALMIZAN_PAIR:"

    fun sanitizeShopCode(raw: String): String {
        val cleaned = raw.trim().filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(40)
        return cleaned.ifBlank { "almizan_shop" }
    }

    fun toBase64Utf8(text: String): String {
        return Base64.getEncoder().encodeToString(text.toByteArray(StandardCharsets.UTF_8))
    }

    fun fromBase64Utf8(b64: String): String {
        if (b64.isBlank()) return ""
        return String(Base64.getDecoder().decode(b64.trim()), StandardCharsets.UTF_8)
    }

    fun encodePairingQr(settings: CompanySettingsEntity): String {
        val cfg = PairingConfig(
            mode = settings.syncMode,
            shop = sanitizeShopCode(settings.syncShopCode),
            host = settings.bridgeHost.trim(),
            port = settings.bridgePort,
            token = settings.bridgeToken.trim(),
            cloudUrl = settings.syncCloudUrl.trim(),
            apiKey = settings.syncApiKey.trim(),
            a4Printer = settings.defaultA4Printer.trim(),
            tsplPrinter = settings.defaultTsplPrinter.trim()
        )
        return PAIRING_PREFIX + toBase64Utf8(gson.toJson(cfg))
    }

    fun decodePairingQr(rawQr: String): PairingConfig? {
        val trimmed = rawQr.trim()
        if (!trimmed.startsWith(PAIRING_PREFIX)) return null
        val encoded = trimmed.removePrefix(PAIRING_PREFIX).trim()
        return runCatching {
            val json = fromBase64Utf8(encoded)
            val parsed = gson.fromJson(json, PairingConfig::class.java)
            if (parsed != null && parsed.shop.isNotBlank()) {
                parsed.copy(shop = sanitizeShopCode(parsed.shop))
            } else {
                null
            }
        }.getOrNull()
    }

    fun toSharedSettingsPayload(s: CompanySettingsEntity): SharedSettingsSyncPayload = SharedSettingsSyncPayload(
        companyName = s.companyName,
        businessActivity = s.businessActivity,
        phone = s.phone,
        address = s.address,
        taxNumber = s.taxNumber,
        baseCurrency = s.baseCurrency,
        secondaryCurrency = s.secondaryCurrency,
        exchangeRate = s.exchangeRate,
        defaultTaxRate = s.defaultTaxRate,
        pinEnabled = s.pinEnabled,
        invoiceFooter = s.invoiceFooter,
        labelWidthMm = s.labelWidthMm,
        labelHeightMm = s.labelHeightMm,
        labelGapMm = s.labelGapMm,
        labelDensity = s.labelDensity,
        qrChannelLabel = s.qrChannelLabel,
        qrChannelUrl = s.qrChannelUrl,
        showQrOnInvoices = s.showQrOnInvoices,
        qrSecondaryLabel = s.qrSecondaryLabel,
        qrSecondaryUrl = s.qrSecondaryUrl,
        showSecondaryQrOnInvoices = s.showSecondaryQrOnInvoices,
        invoiceQrSizePt = s.invoiceQrSizePt,
        bridgeMonochromeOnly = s.bridgeMonochromeOnly,
        bridgePrintDpi = s.bridgePrintDpi,
        bridgeArchivePdf = s.bridgeArchivePdf,
        invoiceTitleSale = s.invoiceTitleSale,
        invoiceFontScale = s.invoiceFontScale,
        invoiceMarginPt = s.invoiceMarginPt,
        invoiceShowPriceTier = s.invoiceShowPriceTier,
        invoiceShowItemUnit = s.invoiceShowItemUnit,
        invoiceShowNotes = s.invoiceShowNotes,
        invoiceShowRemaining = s.invoiceShowRemaining,
        invoiceShowSignatureLine = s.invoiceShowSignatureLine,
        invoiceShowTaxNumber = s.invoiceShowTaxNumber,
        invoiceCopiesDefault = s.invoiceCopiesDefault
    )

    fun mergeSharedSettings(local: CompanySettingsEntity, remote: SharedSettingsSyncPayload): CompanySettingsEntity {
        return local.copy(
            companyName = remote.companyName.ifBlank { local.companyName },
            businessActivity = remote.businessActivity,
            phone = remote.phone,
            address = remote.address,
            taxNumber = remote.taxNumber,
            baseCurrency = remote.baseCurrency.ifBlank { local.baseCurrency },
            secondaryCurrency = remote.secondaryCurrency.ifBlank { local.secondaryCurrency },
            exchangeRate = if (remote.exchangeRate > 0.0) remote.exchangeRate else local.exchangeRate,
            defaultTaxRate = remote.defaultTaxRate,
            pinEnabled = remote.pinEnabled,
            invoiceFooter = remote.invoiceFooter,
            labelWidthMm = remote.labelWidthMm.coerceIn(20, 110),
            labelHeightMm = remote.labelHeightMm.coerceIn(15, 100),
            labelGapMm = remote.labelGapMm.coerceIn(1, 10),
            labelDensity = remote.labelDensity.coerceIn(1, 15),
            qrChannelLabel = remote.qrChannelLabel,
            qrChannelUrl = remote.qrChannelUrl,
            showQrOnInvoices = remote.showQrOnInvoices,
            qrSecondaryLabel = remote.qrSecondaryLabel,
            qrSecondaryUrl = remote.qrSecondaryUrl,
            showSecondaryQrOnInvoices = remote.showSecondaryQrOnInvoices,
            invoiceQrSizePt = remote.invoiceQrSizePt.coerceIn(44, 96),
            bridgeMonochromeOnly = remote.bridgeMonochromeOnly,
            bridgePrintDpi = remote.bridgePrintDpi.coerceIn(150, 600),
            bridgeArchivePdf = remote.bridgeArchivePdf,
            invoiceTitleSale = remote.invoiceTitleSale.ifBlank { local.invoiceTitleSale },
            invoiceFontScale = remote.invoiceFontScale.coerceIn(0.8f, 1.35f),
            invoiceMarginPt = remote.invoiceMarginPt.coerceIn(16, 42),
            invoiceShowPriceTier = remote.invoiceShowPriceTier,
            invoiceShowItemUnit = remote.invoiceShowItemUnit,
            invoiceShowNotes = remote.invoiceShowNotes,
            invoiceShowRemaining = remote.invoiceShowRemaining,
            invoiceShowSignatureLine = remote.invoiceShowSignatureLine,
            invoiceShowTaxNumber = remote.invoiceShowTaxNumber,
            invoiceCopiesDefault = remote.invoiceCopiesDefault.coerceIn(1, 20)
        )
    }

    val SUPABASE_SETUP_SQL: String = """
-- شغّل هذا الكود مرة واحدة فقط في Supabase -> SQL Editor
create table if not exists public.almizan_sync_events (
  seq bigserial primary key,
  shop_code text not null,
  event_id text not null unique,
  device_id text not null,
  actor text not null default '',
  ts bigint not null,
  op_type text not null,
  payload_base64 text not null
);

create index if not exists idx_almizan_events_shop_seq
  on public.almizan_sync_events (shop_code, seq);

create table if not exists public.almizan_sync_snapshots (
  shop_code text primary key,
  snapshot_id text not null,
  snapshot_seq bigint not null default 0,
  actor text not null default '',
  ts bigint not null,
  backup_base64 text not null
);

alter table public.almizan_sync_events disable row level security;
alter table public.almizan_sync_snapshots disable row level security;
""".trimIndent()
}
