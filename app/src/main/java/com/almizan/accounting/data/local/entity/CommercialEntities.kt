package com.almizan.accounting.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object ContactType {
    const val CUSTOMER = "CUSTOMER"
    const val SUPPLIER = "SUPPLIER"
    const val IMPORTER = "IMPORTER" // المستوردين

    fun isVendor(type: String): Boolean = type == SUPPLIER || type == IMPORTER

    fun labelAr(type: String): String = when (type) {
        CUSTOMER -> "عميل"
        SUPPLIER -> "مورد"
        IMPORTER -> "مستورد"
        else -> type
    }
}

object PriceTier {
    const val RETAIL = "RETAIL"
    const val WHOLESALE = "WHOLESALE"

    fun labelAr(tier: String): String = when (tier) {
        WHOLESALE -> "جملة"
        else -> "مفرد"
    }
}

object InvoiceType {
    const val SALE = "SALE"
    const val PURCHASE = "PURCHASE"

    fun labelAr(type: String): String = when (type) {
        SALE -> "فاتورة مبيعات"
        PURCHASE -> "فاتورة مشتريات"
        else -> type
    }
}

object InvoiceStatus {
    const val PAID = "PAID"
    const val PARTIAL = "PARTIAL"
    const val UNPAID = "UNPAID"
    const val VOID = "VOID"

    fun labelAr(status: String): String = when (status) {
        PAID -> "مدفوعة"
        PARTIAL -> "مدفوعة جزئياً"
        UNPAID -> "آجل"
        VOID -> "ملغاة"
        else -> status
    }
}

object VoucherType {
    const val RECEIPT = "RECEIPT"   // سند قبض من عميل أو إيراد
    const val PAYMENT = "PAYMENT"   // سند صرف لمورد أو مستورد
    const val EXPENSE = "EXPENSE"   // سند مصروف
    const val TRANSFER = "TRANSFER" // تحويل بين الصناديق/البنك

    fun labelAr(type: String): String = when (type) {
        RECEIPT -> "سند قبض"
        PAYMENT -> "سند صرف"
        EXPENSE -> "سند مصروف"
        TRANSFER -> "تحويل مالي"
        else -> type
    }
}

object InstallmentStatus {
    const val PENDING = "PENDING"
    const val PAID = "PAID"
}

object StockMovementType {
    const val IN_PURCHASE = "IN_PURCHASE"
    const val OUT_SALE = "OUT_SALE"
    const val ADJUSTMENT_IN = "ADJUSTMENT_IN"
    const val ADJUSTMENT_OUT = "ADJUSTMENT_OUT"
    const val REVERSAL = "REVERSAL"

    fun labelAr(type: String): String = when (type) {
        IN_PURCHASE -> "إدخال مشتريات"
        OUT_SALE -> "إخراج مبيعات"
        ADJUSTMENT_IN -> "تسوية زيادة"
        ADJUSTMENT_OUT -> "تسوية عجز"
        REVERSAL -> "عكس فاتورة"
        else -> type
    }
}

@Entity(
    tableName = "contacts",
    indices = [Index(value = ["type"])]
)
data class ContactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String, // CUSTOMER, SUPPLIER, or IMPORTER
    val phone: String = "",
    val address: String = "",
    val email: String = "",
    val notes: String = "",
    val creditLimit: Double = 0.0,
    val balanceBase: Double = 0.0, // Positive: customer owes us / we owe supplier or importer
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "products",
    indices = [Index(value = ["sku"])]
)
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sku: String = "",
    val name: String,
    val category: String = "عام",
    val unit: String = "قطعة",
    val purchasePrice: Double = 0.0,  // السعر علينا للوحدة الأساسية (base currency)
    val wholesalePrice: Double = 0.0, // سعر البيع بالجملة للوحدة الأساسية (base currency)
    val salePrice: Double = 0.0,      // سعر البيع بالمفرد للوحدة الأساسية (base currency)
    val importerId: Long? = null,     // المستورد / المورد الأساسي
    val importerName: String = "",
    val importCostUsd: Double = 0.0,  // سعر الاستيراد المرجعي بالدولار (اختياري)
    val stockQuantity: Double = 0.0,  // الرصيد دائماً بالوحدة الأساسية (قطعة)
    val minStockLevel: Double = 5.0,
    val imagePath1: String = "",      // صورة المنتج الرئيسية
    val imagePath2: String = "",      // صورة المنتج الإضافية
    val midUnitName: String = "",     // الوحدة المتوسطة (مثل: درزن / باكيت)
    val midUnitFactor: Double = 0.0,  // عدد الوحدات الأساسية في الوحدة المتوسطة (مثل: 12)
    val largeUnitName: String = "",   // الوحدة الكبرى (مثل: كارتون / صندوق)
    val largeUnitFactor: Double = 0.0,// إجمالي الوحدات الأساسية في الوحدة الكبرى (مثل: 300)
    val largeUnitContainsMid: Double = 0.0, // عدد الوحدات المتوسطة في الوحدة الكبرى (مثل: 25 درزن)
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "invoices",
    indices = [Index(value = ["dateMillis"]), Index(value = ["type"]), Index(value = ["contactId"])]
)
data class InvoiceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val invoiceNumber: String,
    val type: String, // SALE or PURCHASE
    val contactId: Long? = null,
    val contactName: String = "عميل نقدي",
    val dateMillis: Long,
    val dueDateMillis: Long? = null,
    val currency: String = "IQD",
    val exchangeRate: Double = 1500.0,
    val subtotal: Double = 0.0,
    val discountAmount: Double = 0.0,
    val taxRate: Double = 0.0,
    val taxAmount: Double = 0.0,
    val totalAmount: Double = 0.0,
    val paidAmount: Double = 0.0,
    val remainingAmount: Double = 0.0,
    val totalBaseAmount: Double = 0.0,
    val paidBaseAmount: Double = 0.0,
    val remainingBaseAmount: Double = 0.0,
    val status: String = InvoiceStatus.PAID,
    val paymentAccountId: Long? = null,
    val notes: String = "",
    val journalEntryId: Long? = null,
    val createdBy: String = "المدير",
    val priceTier: String = PriceTier.RETAIL
)

@Entity(
    tableName = "invoice_items",
    foreignKeys = [
        ForeignKey(
            entity = InvoiceEntity::class,
            parentColumns = ["id"],
            childColumns = ["invoiceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["invoiceId"]), Index(value = ["productId"])]
)
data class InvoiceItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val invoiceId: Long,
    val productId: Long? = null,
    val productName: String,
    val unit: String = "قطعة",
    val quantity: Double,            // دائماً بالوحدة الأساسية لخصم المخزون بدقة
    val unitPrice: Double,           // In invoice currency (per base unit)
    val costPriceBase: Double,       // Cost per unit in base currency at time of invoice
    val lineTotal: Double,           // In invoice currency
    val quantityDisplay: String = "" // نص الكمية المختلطة (مثال: 1 درزن و 4 قطعة)
)

@Entity(
    tableName = "vouchers",
    indices = [Index(value = ["dateMillis"]), Index(value = ["type"]), Index(value = ["contactId"])]
)
data class VoucherEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val voucherNumber: String,
    val type: String, // RECEIPT, PAYMENT, EXPENSE, TRANSFER
    val dateMillis: Long,
    val contactId: Long? = null,
    val contactName: String = "",
    val invoiceId: Long? = null,
    val installmentId: Long? = null,
    val cashAccountId: Long,
    val counterAccountId: Long,
    val amount: Double,
    val currency: String = "IQD",
    val exchangeRate: Double = 1500.0,
    val baseAmount: Double,
    val description: String = "",
    val journalEntryId: Long? = null,
    val createdBy: String = "المدير"
)

@Entity(
    tableName = "installments",
    indices = [Index(value = ["dueDateMillis"]), Index(value = ["status"]), Index(value = ["contactId"]), Index(value = ["invoiceId"])]
)
data class InstallmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val invoiceId: Long? = null,
    val invoiceNumber: String = "",
    val contactId: Long? = null,
    val contactName: String,
    val type: String = "RECEIVABLE", // RECEIVABLE (from customer) or PAYABLE (to supplier)
    val installmentNumber: Int = 1,
    val totalInstallments: Int = 1,
    val dueDateMillis: Long,
    val amount: Double,
    val paidAmount: Double = 0.0,
    val currency: String = "IQD",
    val exchangeRate: Double = 1500.0,
    val baseAmount: Double,
    val status: String = InstallmentStatus.PENDING,
    val paidDateMillis: Long? = null,
    val notes: String = ""
)

@Entity(
    tableName = "stock_movements",
    indices = [Index(value = ["productId"]), Index(value = ["dateMillis"])]
)
data class StockMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val productName: String,
    val dateMillis: Long,
    val type: String,
    val quantityDelta: Double,
    val unitCostBase: Double,
    val referenceNumber: String = "",
    val notes: String = ""
)
