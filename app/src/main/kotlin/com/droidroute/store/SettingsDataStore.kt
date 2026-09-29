package com.droidroute.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * The one on-disk [DataStore] for scalar settings.
 *
 * DataStore throws if two instances are created for the same file within a
 * process, so this is a process-wide singleton keyed by the *application*
 * context — an Activity context would hand out a fresh instance per screen and
 * crash on the second read.
 *
 * Tests do not come through here. They build their own DataStore over a
 * temporary file with [PreferenceDataStoreFactory], which is what lets the
 * persistence test run on a host where Robolectric cannot (D-010).
 */
object SettingsDataStore {

    private const val STORE_DIRECTORY = "datastore"
    private const val STORE_NAME = "droidroute_settings.preferences_pb"

    /**
     * DataStore's own background scope. A [SupervisorJob] on [Dispatchers.IO]:
     * it has to outlive any one screen, and a failure writing one preference
     * must not cancel the writes queued behind it.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var instance: DataStore<Preferences>? = null

    /** Returns the process-wide instance, creating it on first use. */
    fun get(context: Context): DataStore<Preferences> =
        instance ?: synchronized(this) {
            instance ?: PreferenceDataStoreFactory.create(scope = scope) {
                // Built by hand rather than via the `preferencesDataStoreFile`
                // extension: that lives in the Android-only artifact, and this
                // class is the single place where a Context is allowed in.
                File(context.applicationContext.filesDir, STORE_DIRECTORY)
                    .also { it.mkdirs() }
                    .resolve(STORE_NAME)
            }.also { instance = it }
        }
}
