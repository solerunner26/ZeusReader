package com.solerunner26.zeusreader.sync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists per-record server versions and the incremental sync cursor.
 *
 * Without this, the client had to send base_version = 0 forever (so the server
 * treated every re-sync as a conflict and dropped the edit) and re-downloaded
 * every record on every sync. Versions are keyed per server so switching
 * between the relay and a private server never mixes version spaces.
 */
@Singleton
class SyncStateStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences("zeus_sync_state", Context.MODE_PRIVATE)

    private fun serverKey(baseUrl: String): String =
        baseUrl.trimEnd('/').lowercase().hashCode().toString(16)

    fun versionFor(baseUrl: String, recordType: String, recordId: String): Int =
        prefs.getInt("v:${serverKey(baseUrl)}:$recordType:$recordId", 0)

    fun setVersion(baseUrl: String, recordType: String, recordId: String, version: Int) {
        prefs.edit().putInt("v:${serverKey(baseUrl)}:$recordType:$recordId", version).apply()
    }

    fun sinceMs(baseUrl: String): Long = prefs.getLong("since:${serverKey(baseUrl)}", 0L)

    fun setSinceMs(baseUrl: String, sinceMs: Long) {
        prefs.edit().putLong("since:${serverKey(baseUrl)}", sinceMs).apply()
    }
}
