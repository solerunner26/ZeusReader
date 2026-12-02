package com.solerunner26.zeusreader.reader.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.MultiProcessDataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import okio.buffer
import okio.sink
import okio.source
import java.util.concurrent.ConcurrentHashMap

/**
 * Preferences DataStores shared by the main process and the isolated
 * `:reader` process. The regular preferencesDataStore delegate is explicitly
 * single-process: two instances over one file can overwrite each other's edits.
 */
internal object MultiProcessPreferences {
    private val stores = ConcurrentHashMap<String, DataStore<Preferences>>()

    private val preferencesSerializer = object : Serializer<Preferences> {
        override val defaultValue: Preferences = PreferencesSerializer.defaultValue
        override suspend fun readFrom(input: InputStream): Preferences =
            PreferencesSerializer.readFrom(input.source().buffer())

        override suspend fun writeTo(t: Preferences, output: OutputStream) {
            val sink = output.sink().buffer()
            PreferencesSerializer.writeTo(t, sink)
            sink.flush()
        }
    }

    fun get(context: Context, name: String): DataStore<Preferences> =
        stores.computeIfAbsent(name) {
            val appContext = context.applicationContext
            val produceFile = {
                File(appContext.filesDir, "datastore/$name.preferences_pb")
            }
            if (android.os.Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) {
                // The multi-process coordinator needs a native shared-counter
                // library that JVM/Robolectric tests cannot load; unit tests
                // are single-process, so the plain factory is equivalent there.
                PreferenceDataStoreFactory.create(produceFile = produceFile)
            } else {
                MultiProcessDataStoreFactory.create(
                    serializer = preferencesSerializer,
                    produceFile = produceFile
                )
            }
        }
}
