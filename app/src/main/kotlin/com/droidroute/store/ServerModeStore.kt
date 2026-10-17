package com.droidroute.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.droidroute.server.AuthMode
import com.droidroute.server.BindMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The owner's bind mode and auth mode, persisted to disk (T-018).
 *
 * Stored as enum *names*, read back as raw strings. Parsing happens in
 * [com.droidroute.server.StartupSnapshot], not here: a corrupted or unknown
 * value must be reported and replaced with a safe default at startup, and a
 * typed read would throw before anyone could log why.
 *
 * Writing both values in one edit keeps the pair consistent on disk: a process
 * death cannot leave a new bind mode with an old auth mode.
 */
class ServerModeStore(
    private val dataStore: DataStore<Preferences>,
) {
    /** The stored bind mode name, or `null` when nothing was ever stored. */
    val bindModeName: Flow<String?> = dataStore.data.map { it[BIND_KEY] }

    /** The stored auth mode name, or `null` when nothing was ever stored. */
    val authModeName: Flow<String?> = dataStore.data.map { it[AUTH_KEY] }

    suspend fun currentBindModeName(): String? = bindModeName.first()

    suspend fun currentAuthModeName(): String? = authModeName.first()

    /** Stores both modes in one write. */
    suspend fun record(bindMode: BindMode, authMode: AuthMode) {
        dataStore.edit { preferences ->
            preferences[BIND_KEY] = bindMode.name
            preferences[AUTH_KEY] = authMode.name
        }
    }

    private companion object {
        val BIND_KEY = stringPreferencesKey("server_bind_mode")
        val AUTH_KEY = stringPreferencesKey("server_auth_mode")
    }
}
