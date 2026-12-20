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
    version = 2,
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

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "almizan_accounting.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
        }
    }
}
