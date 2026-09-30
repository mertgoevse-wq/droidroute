package com.droidroute.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.droidroute.server.ServerConfigKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The owner's recorded confirmation for [com.droidroute.server.BindMode.EXTERNAL].
 *
 * Consent lives in the store rather than in a checkbox because the checkbox is
 * not what the floor reads. [com.droidroute.server.BindPolicy] reads a boolean
 * out of the config the server is started with, and the only honest way to
 * fill that boolean is to have persisted the act of confirming it — including
 * across a process death, which is precisely when a sticky service restarts and
 * would otherwise re-open an externally reachable port on a value that only
 * ever existed in a ViewModel.
 *
 * Design rules, taken from [PortSettingStore] (D-013):
 *
 * - The [DataStore] is injected, so this is a plain JVM test and not a
 *   Robolectric one — Robolectric cannot run on this ARM64 host (D-010), and an
 *   untested consent claim on a security floor is worth nothing.
 * - Writing is one-way per owner action: [recordConsent] and [revokeConsent] are
 *   explicit, and nothing here re-grants consent implicitly. A value that could
 *   heal itself back to `true` is not consent.
 * - A fresh install is `false`. Never default to consent.
 */
class ExternalConsentStore(
    private val dataStore: DataStore<Preferences>,
) {

    /** Whether external access is currently confirmed. `false` on a fresh install. */
    val consent: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[CONSENT_KEY] ?: false
    }

    /** The consent as of right now, for the service that needs it before it starts. */
    suspend fun currentConsent(): Boolean = consent.first()

    /**
     * Records the owner's confirmation.
     *
     * Called from the warning screen's checkbox. Storing `true` here is the
     * only way a [BindMode.EXTERNAL] start can be allowed, so the UI must not
     * call it on the way *past* the screen without the owner having actually
     * seen it — that ordering is the UI task's responsibility, and the test
     * below pins the stored value, not the screen.
     */
    suspend fun recordConsent() {
        dataStore.edit { preferences -> preferences[CONSENT_KEY] = true }
    }

    /**
     * Withdraws the confirmation. Called when the owner turns external access
     * back off, so that turning it on again later asks again.
     */
    suspend fun revokeConsent() {
        dataStore.edit { preferences -> preferences[CONSENT_KEY] = false }
    }

    private companion object {
        val CONSENT_KEY = booleanPreferencesKey(ServerConfigKeys.EXTERNAL_CONSENT)
    }
}
