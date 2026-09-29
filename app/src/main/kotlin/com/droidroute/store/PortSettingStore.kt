package com.droidroute.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import com.droidroute.server.PortAllocator
import com.droidroute.server.PortAllocator.Suggestion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The owner's port, persisted to disk, with validation that refuses to store a
 * port the server could never bind.
 *
 * Why this is not a field on [SettingsStore]: a setting that is only in a
 * `MutableStateFlow` is gone when the process dies, and "the port survives a
 * process restart" is an acceptance criterion rather than a nicety — a gateway
 * that forgets its own port makes every client URL the owner configured wrong.
 *
 * The [DataStore] is injected rather than built from a `Context` so the whole
 * class is exercisable as a plain JVM test. On this ARM64 build host Robolectric
 * cannot run at all (D-010), so the alternative was an untested persistence
 * claim. A test can hand this class a DataStore over a temporary file, write a
 * port, throw the instance away, build a second one over the same file, and
 * read it back — which is precisely what a process restart is at this layer.
 *
 * Writing is validated and, crucially, **not** self-healing: a rejected port is
 * reported and the previously stored port is left alone. Silently substituting a
 * nearby free port would change the address without telling anyone, and every
 * client configured against the old one would stop working.
 */
class PortSettingStore(
    private val dataStore: DataStore<Preferences>,
) {

    /**
     * The persisted port, falling back to the D-003 default when nothing has
     * been stored yet or the stored value is unreadable.
     */
    val port: Flow<Int> = dataStore.data.map { preferences ->
        preferences[PORT_KEY] ?: PortAllocator.DEFAULT_PORT
    }

    /**
     * The most recent owner-facing message, or `null` when the last write was
     * accepted. A separate flow from [port] so a rejected value can never be
     * mistaken for a stored one.
     */
    val lastMessage: Flow<String?> = dataStore.data.map { preferences ->
        preferences[MESSAGE_KEY]
    }

    /** The port as of right now, for the service that needs it before it binds. */
    suspend fun currentPort(): Int = port.first()

    /**
     * Validates [candidate] and stores it when it is both in range and free.
     *
     * Returns what happened, including a sentence for the UI, so the caller
     * never has to re-derive the rules. A [Suggestion.Busy] is a *proposal*:
     * [suggested] is free right now, but nothing is written until the owner
     * accepts it by calling this method again with that port.
     */
    suspend fun setPort(candidate: Int): Suggestion {
        val suggestion = PortAllocator.suggest(candidate)
        if (suggestion is Suggestion.Accepted) {
            dataStore.edit { preferences ->
                preferences[PORT_KEY] = suggestion.port
                // DataStore has no null: an absent key is what "no message" is.
                preferences.remove(MESSAGE_KEY)
            }
        } else {
            // The old value survives untouched; only the message is new.
            dataStore.edit { preferences ->
                preferences[MESSAGE_KEY] = PortAllocator.describe(suggestion)
            }
        }
        return suggestion
    }

    /**
     * Stores [port] without probing, for the one caller that has already proven
     * the port bindable: the server itself, reporting the port it came up on.
     *
     * Range validation still applies — a port that came from a bind is in range
     * by construction, and the check costs nothing.
     */
    suspend fun recordBoundPort(port: Int) {
        if (PortAllocator.validate(port) is PortAllocator.Validation.Invalid) return
        dataStore.edit { preferences ->
            preferences[PORT_KEY] = port
            preferences.remove(MESSAGE_KEY)
        }
    }

    private companion object {
        /**
         * Named to match [StorePreferences.SERVER_PORT] so a value written by
         * one path is the same value to every other reader of the store.
         */
        val PORT_KEY = intPreferencesKey(StorePreferences.SERVER_PORT)
        val MESSAGE_KEY = androidx.datastore.preferences.core.stringPreferencesKey(
            "server_port_message",
        )
    }
}
