package com.almizan.accounting.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object UserRole {
    const val ADMIN = "ADMIN"
    const val ACCOUNTANT = "ACCOUNTANT"
    const val CASHIER = "CASHIER"

    fun labelAr(role: String): String = when (role) {
        ADMIN -> "مدير النظام"
        ACCOUNTANT -> "محاسب"
        CASHIER -> "كاشير / مبيعات"
        else -> role
    }

    fun canAccessAccounting(role: String): Boolean = role == ADMIN || role == ACCOUNTANT
    fun canAccessReports(role: String): Boolean = role == ADMIN || role == ACCOUNTANT
    fun canAccessSettings(role: String): Boolean = role == ADMIN
    fun canVoidOrDelete(role: String): Boolean = role == ADMIN
}

object SyncMode {
    const val WINDOWS_BRIDGE = "WINDOWS_BRIDGE"
    const val SUPABASE = "SUPABASE"
    const val FIREBASE_RTDB = "FIREBASE_RTDB"

    fun labelAr(mode: String): String = when (mode) {
        SUPABASE -> "سحابة Supabase المجانية (عبر الإنترنت)"
        FIREBASE_RTDB -> "سحابة Firebase RTDB (عبر الإنترنت)"
        else -> "جسر ويندوز 7 (داخل شبكة المحل)"
    }
}

object LabelPrintAlgorithm {
    const val TSPL = "TSPL"
    const val VECTOR_PDF = "VECTOR_PDF"

    fun normalize(value: String?): String = when (value?.trim()?.uppercase()) {
        VECTOR_PDF -> VECTOR_PDF
        else -> TSPL
    }

    fun labelAr(mode: String?): String = when (normalize(mode)) {
        VECTOR_PDF -> "PDF متجهي عالي الدقة (Vector PDF)"
        else -> "أوامر TSPL الحرارية المباشرة (RAW)"
    }

    fun shortBadgeAr(mode: String?): String = when (normalize(mode)) {
        VECTOR_PDF -> "PDF متجهي"
        else -> "TSPL خام"
    }
}

object ProductCategoryHelper {
    const val DEFAULT_CATEGORY = "عام"
    private const val DELIMITER = "|"

    val DEFAULT_CATEGORIES: List<String> = listOf(
        "عام",
        "حواسيب",
        "إلكترونيات",
        "موبايلات",
        "ملابس",
        "مواد غذائية",
        "أجهزة منزلية",
        "عطور وتجميل",
        "قطع غيار"
    )

    val DEFAULT_CATEGORIES_CSV: String = DEFAULT_CATEGORIES.joinToString(DELIMITER)

    fun parseCategories(csv: String?): List<String> {
        if (csv.isNullOrBlank()) return DEFAULT_CATEGORIES
        val parsed = csv.split(DELIMITER)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        if (parsed.isEmpty()) return DEFAULT_CATEGORIES
        return if (parsed.contains(DEFAULT_CATEGORY)) parsed else listOf(DEFAULT_CATEGORY) + parsed
    }

    fun encodeCategories(categories: List<String>): String {
        val cleaned = categories
            .map { it.replace(DELIMITER, " ").trim() }
            .filter { it.isNotBlank() }
            .distinct()
        val withDefault = if (cleaned.contains(DEFAULT_CATEGORY)) cleaned else listOf(DEFAULT_CATEGORY) + cleaned
        return withDefault.joinToString(DELIMITER)
    }

    fun addCategory(csv: String?, newCategory: String): String {
        val clean = newCategory.replace(DELIMITER, " ").trim()
        if (clean.isBlank()) return encodeCategories(parseCategories(csv))
        val current = parseCategories(csv)
        if (current.any { it.equals(clean, ignoreCase = true) }) {
            return encodeCategories(current)
        }
        return encodeCategories(current + clean)
    }

    fun removeCategory(csv: String?, categoryToRemove: String): String {
        val clean = categoryToRemove.trim()
        if (clean.isBlank() || clean == DEFAULT_CATEGORY) return encodeCategories(parseCategories(csv))
        val updated = parseCategories(csv).filterNot { it.equals(clean, ignoreCase = true) }
        return encodeCategories(updated)
    }
}

@Entity(tableName = "company_settings")
data class CompanySettingsEntity(
    @PrimaryKey val id: Int = 1,
    val companyName: String = "شركة الميزان للتجارة العامة",
    val businessActivity: String = "تجارة عامة ومبيعات",
    val phone: String = "0770-000-0000",
    val address: String = "بغداد - العراق",
    val taxNumber: String = "",
    val baseCurrency: String = "IQD",
    val secondaryCurrency: String = "USD",
    val exchangeRate: Double = 1500.0, // 1 secondaryCurrency = exchangeRate baseCurrency
    val defaultTaxRate: Double = 0.0,
    val pinEnabled: Boolean = false,
    val darkMode: Boolean = false,
    val invoiceFooter: String = "شكراً لتعاملكم معنا - البضاعة المباعة ترد وتستبدل خلال 7 أيام",
    // Windows 7 32-bit Print Bridge (A4 & Thermal Label: TSPL / Vector PDF)
    val bridgeHost: String = "",
    val bridgePort: Int = 9191,
    val bridgeToken: String = "",
    val defaultA4Printer: String = "",
    val defaultTsplPrinter: String = "",
    val labelWidthMm: Int = 50,
    val labelHeightMm: Int = 30,
    val labelGapMm: Int = 2,
    val labelDensity: Int = 10,
    val labelPrintAlgorithm: String = LabelPrintAlgorithm.TSPL,
    val labelTextScale: Float = 1.0f,             // حجم نص ملصق الباركود (0.65..1.60)
    // Telegram / Social Channel QR displayed at top of app & A4 invoices
    val qrChannelLabel: String = "قناة التلغرام",
    val qrChannelUrl: String = "",
    val showQrOnInvoices: Boolean = true,
    // Secondary Invoice-Only QR (beside Telegram QR on A4 invoices only) + Adjustable QR Size for Bridge/PDF
    val qrSecondaryLabel: String = "واتساب / رابط إضافي",
    val qrSecondaryUrl: String = "",
    val showSecondaryQrOnInvoices: Boolean = false,
    val invoiceQrSizePt: Int = 66,                // حجم رموز QR بالفاتورة (44..96 pt)
    // Professional Invoice Print Customization for Windows 7 Bridge (High-Res PDF & B&W Laser)
    val bridgeMonochromeOnly: Boolean = true,     // طباعة الجسر بالأبيض والأسود فقط
    val bridgePrintDpi: Int = 600,                // دقة الطباعة الفائقة (200 / 300 / 600 DPI)
    val bridgeArchivePdf: Boolean = true,         // حفظ نسخة PDF عالية الدقة على الجسر
    val invoiceTitleSale: String = "فاتورة مبيعات",
    val invoiceFontScale: Float = 1.0f,           // 0.85, 1.0, 1.15, 1.30
    val invoiceHeaderSubFontScale: Float = 1.35f, // حجم خط وصف المحل والعنوان بالفاتورة (0.85..2.00)
    val invoiceMarginPt: Int = 28,                // 16..42 pt
    val invoiceShowPriceTier: Boolean = true,
    val invoiceShowItemUnit: Boolean = true,
    val invoiceShowNotes: Boolean = true,
    val invoiceShowRemaining: Boolean = true,
    val invoiceShowSignatureLine: Boolean = true,
    val invoiceShowTaxNumber: Boolean = true,
    val invoiceCopiesDefault: Int = 1,
    // Multi-Admin Cloud & LAN Real-Time Synchronization
    val syncEnabled: Boolean = false,
    val syncMode: String = SyncMode.WINDOWS_BRIDGE,
    val syncShopCode: String = "almizan_shop",
    val syncCloudUrl: String = "",
    val syncApiKey: String = "",
    // Managed Product Categories & Default Invoice Note (v1.6.1)
    val productCategoriesCsv: String = ProductCategoryHelper.DEFAULT_CATEGORIES_CSV,
    val invoiceDefaultNote: String = ""
)

@Entity(
    tableName = "users",
    indices = [Index(value = ["username"], unique = true)]
)
data class UserEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fullName: String,
    val username: String,
    val pinHash: String,
    val role: String = UserRole.ADMIN,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "sync_outbox",
    indices = [Index(value = ["pushed"]), Index(value = ["timestampMillis"])]
)
data class SyncOutboxEntity(
    @PrimaryKey val eventId: String,
    val opType: String,
    val actorName: String,
    val timestampMillis: Long,
    val payloadJson: String,
    val pushed: Boolean = false
)

@Entity(tableName = "applied_sync_events")
data class AppliedSyncEventEntity(
    @PrimaryKey val eventId: String,
    val appliedAtMillis: Long = System.currentTimeMillis()
)
