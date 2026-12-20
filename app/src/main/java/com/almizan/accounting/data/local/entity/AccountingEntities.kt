package com.almizan.accounting.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object AccountType {
    const val ASSET = "ASSET"
    const val LIABILITY = "LIABILITY"
    const val EQUITY = "EQUITY"
    const val REVENUE = "REVENUE"
    const val EXPENSE = "EXPENSE"

    fun isDebitNormal(type: String): Boolean = type == ASSET || type == EXPENSE

    fun labelAr(type: String): String = when (type) {
        ASSET -> "الأصول"
        LIABILITY -> "الالتزامات"
        EQUITY -> "حقوق الملكية"
        REVENUE -> "الإيرادات"
        EXPENSE -> "المصاريف والتكاليف"
        else -> type
    }
}

object SystemAccountCode {
    const val CASH_IQD = "1101"
    const val CASH_USD = "1102"
    const val BANK = "1103"
    const val ACCOUNTS_RECEIVABLE = "1110"
    const val INVENTORY = "1120"
    const val FURNITURE = "1201"
    const val EQUIPMENT = "1202"

    const val ACCOUNTS_PAYABLE = "2101"
    const val TAX_PAYABLE = "2102"
    const val ACCRUED_EXPENSES = "2103"
    const val LOANS_PAYABLE = "2201"

    const val OWNERS_CAPITAL = "3101"
    const val RETAINED_EARNINGS = "3102"
    const val OWNERS_DRAWINGS = "3103"

    const val SALES_REVENUE = "4101"
    const val SERVICE_REVENUE = "4102"
    const val PURCHASE_DISCOUNT = "4103"
    const val OTHER_REVENUE = "4104"

    const val COGS = "5101"
    const val SALARIES_EXPENSE = "5201"
    const val RENT_EXPENSE = "5202"
    const val UTILITIES_EXPENSE = "5203"
    const val TRANSPORT_EXPENSE = "5204"
    const val MAINTENANCE_EXPENSE = "5205"
    const val MARKETING_EXPENSE = "5206"
    const val SALES_DISCOUNT = "5207"
    const val GENERAL_EXPENSE = "5208"
}

@Entity(
    tableName = "accounts",
    indices = [Index(value = ["code"], unique = true)]
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val code: String,
    val nameAr: String,
    val nameEn: String = "",
    val type: String,
    val parentCode: String? = null,
    val currency: String = "IQD",
    val isSystem: Boolean = false,
    val isActive: Boolean = true
)

@Entity(
    tableName = "journal_entries",
    indices = [Index(value = ["dateMillis"]), Index(value = ["entryNumber"])]
)
data class JournalEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryNumber: String,
    val dateMillis: Long,
    val description: String,
    val referenceType: String = "MANUAL", // INVOICE, VOUCHER, MANUAL, ADJUSTMENT, REVERSAL, OPENING
    val referenceId: Long? = null,
    val currency: String = "IQD",
    val exchangeRate: Double = 1500.0,
    val createdBy: String = "المدير",
    val isReversed: Boolean = false
)

@Entity(
    tableName = "journal_lines",
    foreignKeys = [
        ForeignKey(
            entity = JournalEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index(value = ["entryId"]), Index(value = ["accountId"]), Index(value = ["contactId"])]
)
data class JournalLineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryId: Long,
    val accountId: Long,
    val debit: Double = 0.0,   // Always in base currency
    val credit: Double = 0.0,  // Always in base currency
    val foreignAmount: Double = 0.0,
    val currency: String = "IQD",
    val memo: String = "",
    val contactId: Long? = null
)
