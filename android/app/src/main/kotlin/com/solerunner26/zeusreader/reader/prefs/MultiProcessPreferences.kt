package com.solerunner26.zeusreader.reader.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.MultiProcessDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Preferences DataStores shared by the main process and the isolated
 * `:reader` process. The regular preferencesDataStore delegate is explicitly
 * single-process: two instances over one file can overwrite each other's edits.
 */
internal object MultiProcessPreferences {
    private val stores = ConcurrentHashMap<String, DataStore<Preferences>>()

    fun get(context: Context, name: String): DataStore<Preferences> =
        stores.computeIfAbsent(name) {
            val appContext = context.applicationContext
            MultiProcessDataStoreFactory.create(
                serializer = PreferencesSerializer,
                produceFile = {
                    File(appContext.filesDir, "datastore/$name.preferences_pb")
                }
            )
        }
}
