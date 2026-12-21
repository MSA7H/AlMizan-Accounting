package com.almizan.accounting

import android.app.Application
import com.almizan.accounting.data.local.AppDatabase
import com.almizan.accounting.data.local.DeviceIdentityStore
import com.almizan.accounting.domain.AccountingRepository

class AlMizanApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val deviceStore: DeviceIdentityStore by lazy { DeviceIdentityStore(this) }
    val repository: AccountingRepository by lazy { AccountingRepository(database, deviceStore) }
}
