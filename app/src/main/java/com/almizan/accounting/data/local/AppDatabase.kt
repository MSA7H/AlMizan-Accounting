package com.almizan.accounting.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.almizan.accounting.data.local.dao.*
import com.almizan.accounting.data.local.entity.*

@Database(
    entities = [
        AccountEntity::class,
        JournalEntryEntity::class,
        JournalLineEntity::class,
        ContactEntity::class,
        ProductEntity::class,
        InvoiceEntity::class,
        InvoiceItemEntity::class,
        VoucherEntity::class,
        InstallmentEntity::class,
        StockMovementEntity::class,
        CompanySettingsEntity::class,
        UserEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun journalDao(): JournalDao
    abstract fun contactDao(): ContactDao
    abstract fun productDao(): ProductDao
    abstract fun invoiceDao(): InvoiceDao
    abstract fun voucherDao(): VoucherDao
    abstract fun installmentDao(): InstallmentDao
    abstract fun stockMovementDao(): StockMovementDao
    abstract fun settingsDao(): SettingsDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE company_settings ADD COLUMN bridgeHost TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN bridgePort INTEGER NOT NULL DEFAULT 9191")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN bridgeToken TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN defaultA4Printer TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN defaultTsplPrinter TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN labelWidthMm INTEGER NOT NULL DEFAULT 50")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN labelHeightMm INTEGER NOT NULL DEFAULT 30")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN labelGapMm INTEGER NOT NULL DEFAULT 2")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN labelDensity INTEGER NOT NULL DEFAULT 10")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN wholesalePrice REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE products ADD COLUMN importerId INTEGER")
                db.execSQL("ALTER TABLE products ADD COLUMN importerName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE products ADD COLUMN importCostUsd REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN qrChannelLabel TEXT NOT NULL DEFAULT 'قناة التلغرام'")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN qrChannelUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN showQrOnInvoices INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE invoices ADD COLUMN priceTier TEXT NOT NULL DEFAULT 'RETAIL'")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN imagePath1 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE products ADD COLUMN imagePath2 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN bridgeMonochromeOnly INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN bridgePrintDpi INTEGER NOT NULL DEFAULT 300")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN bridgeArchivePdf INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceTitleSale TEXT NOT NULL DEFAULT 'فاتورة مبيعات'")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceFontScale REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceMarginPt INTEGER NOT NULL DEFAULT 28")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceShowPriceTier INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceShowItemUnit INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceShowNotes INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceShowRemaining INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceShowSignatureLine INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceShowTaxNumber INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceCopiesDefault INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN midUnitName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE products ADD COLUMN midUnitFactor REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE products ADD COLUMN largeUnitName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE products ADD COLUMN largeUnitFactor REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE products ADD COLUMN largeUnitContainsMid REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE invoice_items ADD COLUMN quantityDisplay TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN qrSecondaryLabel TEXT NOT NULL DEFAULT 'واتساب / رابط إضافي'")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN qrSecondaryUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN showSecondaryQrOnInvoices INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE company_settings ADD COLUMN invoiceQrSizePt INTEGER NOT NULL DEFAULT 66")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "almizan_accounting.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).build().also { INSTANCE = it }
            }
        }
    }
}
