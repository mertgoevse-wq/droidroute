package com.droidroute.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.droidroute.server.AuthMode
import com.droidroute.server.BindMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Verification for the mode half of T-018. A process restart is simulated the
 * way the consent and port tests do it: drop the store, open a second DataStore
 * over the same file, read back.
 */
class ServerModeStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var writerJob: Job? = null

    @After
    fun tearDown() {
        runBlocking { writerJob?.cancelAndJoin() }
    }

    private fun open(file: File): DataStore<Preferences> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        writerJob = scope.coroutineContext[Job]
        return PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
    }

    @Test
    fun modesWrittenBeforeARestartAreReadBackAfterIt() {
        val file = tmp.newFile("modes.preferences_pb")
        runBlocking {
            ServerModeStore(open(file)).record(BindMode.LAN, AuthMode.API_KEY)
        }
        // Restart: the first store and its writer are gone; reopen the same file.
        runBlocking { writerJob?.cancelAndJoin() }
        val restored = ServerModeStore(open(file))
        runBlocking {
            assertEquals("LAN", restored.currentBindModeName())
            assertEquals("API_KEY", restored.currentAuthModeName())
        }
    }

    @Test
    fun nothingStoredReadsAsNull() {
        val store = ServerModeStore(open(tmp.newFile("empty.preferences_pb")))
        runBlocking {
            assertNull(store.currentBindModeName())
            assertNull(store.currentAuthModeName())
        }
    }
}
