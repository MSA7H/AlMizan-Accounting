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
    // Windows 7 32-bit Print Bridge (A4 & TSPL)
    val bridgeHost: String = "",
    val bridgePort: Int = 9191,
    val bridgeToken: String = "",
    val defaultA4Printer: String = "",
    val defaultTsplPrinter: String = "",
    val labelWidthMm: Int = 50,
    val labelHeightMm: Int = 30,
    val labelGapMm: Int = 2,
    val labelDensity: Int = 10,
    // Telegram / Social Channel QR displayed at top of app & A4 invoices
    val qrChannelLabel: String = "قناة التلغرام",
    val qrChannelUrl: String = "",
    val showQrOnInvoices: Boolean = true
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
