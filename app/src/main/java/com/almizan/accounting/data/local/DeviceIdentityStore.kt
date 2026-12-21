package com.almizan.accounting.data.local

import android.content.Context
import java.util.UUID

/**
 * Per-device local state stored in SharedPreferences (never overwritten by cloud sync):
 * - Unique short deviceId (e.g., "A4F2") for collision-free document numbering & sync echo filtering
 * - Active Admin username selected on THIS physical Android device
 * - Incremental sync cursor (lastPulledSeq / lastPulledTs / appliedSnapshotId)
 */
class DeviceIdentityStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("almizan_device_sync_v1", Context.MODE_PRIVATE)

    val deviceId: String
        get() {
            val existing = prefs.getString("device_id", null)
            if (!existing.isNullOrBlank()) return existing
            val generated = UUID.randomUUID().toString().replace("-", "").take(4).uppercase()
            prefs.edit().putString("device_id", generated).apply()
            return generated
        }

    var activeUsername: String
        get() = prefs.getString("active_username", "") ?: ""
        set(value) { prefs.edit().putString("active_username", value).apply() }

    var lastPulledSeq: Long
        get() = prefs.getLong("last_pulled_seq", 0L)
        set(value) { prefs.edit().putLong("last_pulled_seq", value).apply() }

    var lastPulledTimestamp: Long
        get() = prefs.getLong("last_pulled_ts", 0L)
        set(value) { prefs.edit().putLong("last_pulled_ts", value).apply() }

    var appliedSnapshotId: String
        get() = prefs.getString("applied_snapshot_id", "") ?: ""
        set(value) { prefs.edit().putString("applied_snapshot_id", value).apply() }

    var lastSyncAtMillis: Long
        get() = prefs.getLong("last_sync_at", 0L)
        set(value) { prefs.edit().putLong("last_sync_at", value).apply() }

    fun resetSyncCursors() {
        prefs.edit()
            .putLong("last_pulled_seq", 0L)
            .putLong("last_pulled_ts", 0L)
            .putString("applied_snapshot_id", "")
            .apply()
    }
}
