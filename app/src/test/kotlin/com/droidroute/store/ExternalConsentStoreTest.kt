package com.droidroute.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Verification workstream for the consent half of T-014.
 *
 * The claim under test is the one the security argument rests on: consent is
 * *persisted*, so a sticky service restart cannot quietly re-open an externally
 * reachable port on a value that only ever lived in memory. The restart is
 * therefore simulated the same way [PortSettingStoreTest] does it — throw the
 * store away, build a second one over the same file, read it back — because a
 * process death is, at this layer, exactly that.
 */
class ExternalConsentStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var scope: Job? = null

    /**
     * Cancels and *joins* the writer scope.
     *
     * `cancel()` alone returns before the writer coroutine has released the
     * file, and the next `PreferenceDataStoreFactory.create` over that file
     * then fails with "multiple DataStores active for the same file" — a race
     * that shows up on a loaded phone and not on a fast laptop, so the tests
     * would be flaky rather than reliably wrong. Joining is what makes the
     * simulated restart deterministic.
     */
    @After
    fun tearDown() = runBlocking {
        scope?.cancelAndJoin()
        scope = null
    }

    /** A DataStore over its own file, as one process would have. */
    private fun dataStore(name: String): DataStore<Preferences> {
        val job = SupervisorJob()
        scope = job
        val created = CoroutineScope(job + Dispatchers.IO)
        val file = File(tmp.root, name)
        return PreferenceDataStoreFactory.create(scope = created) { file }
    }

    @Test
    fun aFreshInstallHasNoConsent() = runBlocking {
        val store = ExternalConsentStore(dataStore("fresh.preferences_pb"))
        assertFalse("consent must never be the default", store.currentConsent())
    }

    @Test
    fun recordedConsentSurvivesAProcessRestart() = runBlocking {
        val file = "restart.preferences_pb"
        ExternalConsentStore(dataStore(file)).recordConsent()
        // Drop every instance before reading again: DataStore allows only one
        // live instance per file, and a second live one would hide exactly the
        // persistence bug this test exists to catch.
        tearDown()

        val rebuilt = ExternalConsentStore(dataStore(file))
        assertTrue("a confirmed consent must survive a restart", rebuilt.currentConsent())
    }

    @Test
    fun revokedConsentStaysRevokedAcrossARestart() = runBlocking {
        val file = "revoke.preferences_pb"
        val first = ExternalConsentStore(dataStore(file))
        first.recordConsent()
        first.revokeConsent()
        tearDown()

        val rebuilt = ExternalConsentStore(dataStore(file))
        assertFalse("turning external access off must not leave the box ticked", rebuilt.currentConsent())
    }

    @Test
    fun readingConsentDoesNotGrantIt() = runBlocking {
        val file = "readonly.preferences_pb"
        val store = ExternalConsentStore(dataStore(file))
        repeat(3) { assertFalse(store.currentConsent()) }
        tearDown()

        val rebuilt = ExternalConsentStore(dataStore(file))
        assertFalse("reading is not consenting", rebuilt.currentConsent())
    }

    @Test
    fun aStoreWithoutAFileBehindItStillReportsNoConsent() = runBlocking {
        // Guards the null-handling: an absent key is what "never confirmed" is,
        // and a store that threw here would take the whole service down on start.
        val store = ExternalConsentStore(dataStore("absent.preferences_pb"))
        assertFalse(store.currentConsent())
    }

    @Test
    fun theConsentFlowEmitsSoTheUiCanReactToARevocation() = runBlocking {
        val store = ExternalConsentStore(dataStore("flow.preferences_pb"))
        assertFalse(store.consent.first())
        store.recordConsent()
        assertTrue(store.consent.first())
        store.revokeConsent()
        assertFalse(store.consent.first())
    }
}
