package com.droidroute.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.droidroute.server.PortAllocator
import com.droidroute.server.PortAllocator.Suggestion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * Tests for [PortSettingStore]: validation, consent, and survival of a restart.
 *
 * Plain JUnit4 with a real DataStore over a temporary file. Robolectric cannot
 * run on this ARM64 host (D-010), and the acceptance criterion that matters
 * here — "the persisted port survives a process restart" — is exactly what
 * this setup reproduces.
 *
 * Two details the tests have to get right, both learned the hard way:
 *
 *  - A held port must be held **while** the code under test runs. Wrapping the
 *    holder in `use { }` and reading the port out of the block closes the
 *    socket before the assertion, so the probe correctly reports the port free
 *    and the test fails for the wrong reason.
 *  - DataStore refuses a second instance over a file the first still owns. A
 *    process restart is therefore modelled by cancelling the first scope, not
 *    merely by building a new object — which is the honest simulation anyway,
 *    since a dead process really does release its file handle.
 */
class PortSettingStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var file: File

    /** A port that is free right now, from [from] upward. */
    private fun freePort(from: Int = 20000): Int =
        requireNotNull(PortAllocator.findNextFreePort(from)) {
            "no free port found from $from"
        }

    private companion object {
        /**
         * How long to let DataStore's IO continuations drain after a scope is
         * cancelled. Generous on purpose: a test host is not a real-time
         * system, and a slow settle should cost a few milliseconds, not a
         * flaky failure.
         */
        const val FILE_RELEASE_SETTLE = 200L
    }

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        file = File(temporaryFolder.newFolder("prefs"), "droidroute_settings.preferences_pb")
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun openStore(): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = scope) { file }

    private fun store(): PortSettingStore = PortSettingStore(openStore())

    /**
     * Ends the current "process": the DataStore scope is cancelled, which is
     * what releases the file, and a fresh one takes its place.
     *
     * The join is not optional. `cancel()` only requests cancellation; the
     * Okio storage releases the file when its coroutines actually finish, and
     * building the next DataStore before that happens trips DataStore's
     * "multiple DataStores active for the same file" guard. A real process
     * death releases the handle synchronously — this is where the test has to
     * wait for the equivalent.
     */
    private suspend fun restartProcess() {
        val ending = scope.coroutineContext[Job]
        scope.cancel()
        ending?.join()
        // The job is done, but DataStore drops its file lock from a
        // continuation on the IO dispatcher, which can still be queued when
        // join() returns. One yield was not enough for a second restart in the
        // same test, so let the dispatcher settle before the next DataStore
        // asks for the same file.
        //
        // Probing by opening a throwaway DataStore does not work: the probe
        // registers itself as the file's new owner and then has to be torn
        // down, which is the same race one level deeper.
        delay(FILE_RELEASE_SETTLE)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    // --- acceptance criterion 1: range -----------------------------------

    @Test
    fun `port 80 is rejected with a message naming the valid range`() = runBlocking {
        val suggestion = store().setPort(80)
        assertTrue("80 must be rejected, was $suggestion", suggestion is Suggestion.Rejected)
        val message = (suggestion as Suggestion.Rejected).reason
        assertTrue(
            "the message must name the usable range, was: $message",
            message.contains("${PortAllocator.MIN_PORT}") && message.contains("${PortAllocator.MAX_PORT}"),
        )
    }

    @Test
    fun `port 70000 is rejected with a message naming the valid range`() = runBlocking {
        val suggestion = store().setPort(70000)
        assertTrue("70000 must be rejected, was $suggestion", suggestion is Suggestion.Rejected)
        val message = (suggestion as Suggestion.Rejected).reason
        assertTrue(
            "the message must name the usable range, was: $message",
            message.contains("${PortAllocator.MIN_PORT}") && message.contains("${PortAllocator.MAX_PORT}"),
        )
    }

    @Test
    fun `a rejected port is not stored`() = runBlocking {
        val store = store()
        store.setPort(80)
        assertEquals(
            "a rejected value must leave the default in place",
            PortAllocator.DEFAULT_PORT,
            store.currentPort(),
        )
    }

    @Test
    fun `a rejected port leaves an earlier valid port untouched`() = runBlocking {
        val store = store()
        val kept = freePort()
        store.setPort(kept)
        store.setPort(70000)
        assertEquals(
            "rejecting 70000 must not disturb the stored $kept",
            kept,
            store.currentPort(),
        )
    }

    @Test
    fun `the rejection message is readable by the UI`() = runBlocking {
        val store = store()
        store.setPort(80)
        val message = store.lastMessage.first()
        assertNotNull("a rejected write must leave a message for the UI", message)
        assertTrue(
            "the message must not be a stack trace, was: $message",
            !message!!.contains("Exception") && !message.contains("at com.droidroute"),
        )
    }

    // --- acceptance criterion 2: collision -------------------------------

    @Test
    fun `a busy port is reported as busy and is not stored`() = runBlocking {
        val store = store()
        // The holder stays open for the whole assertion — it is the thing that
        // makes the port busy, so closing it first would test nothing.
        ServerSocket().use { holder ->
            holder.bind(InetSocketAddress("127.0.0.1", 0))
            val busy = holder.localPort
            val suggestion = store.setPort(busy)
            assertTrue("a held port must be Busy, was $suggestion", suggestion is Suggestion.Busy)
            assertNotNull("a free neighbour must be offered", (suggestion as Suggestion.Busy).suggested)
            assertEquals(
                "the busy port must not have been stored",
                PortAllocator.DEFAULT_PORT,
                store.currentPort(),
            )
        }
    }

    @Test
    fun `the suggested port is accepted on the owner's second tap`() = runBlocking {
        val store = store()
        ServerSocket().use { holder ->
            holder.bind(InetSocketAddress("127.0.0.1", 0))
            val busy = holder.localPort
            val first = store.setPort(busy)
            assertTrue("a held port must be Busy, was $first", first is Suggestion.Busy)
            val suggested = (first as Suggestion.Busy).suggested
            assertNotNull("a free neighbour must be offered", suggested)

            val second = store.setPort(suggested!!)
            assertTrue("the suggestion must be accepted, was $second", second is Suggestion.Accepted)
            assertEquals("the suggested port must be the stored one", suggested, store.currentPort())
        }
    }

    @Test
    fun `a rejected busy port leaves the stored port alone`() = runBlocking {
        val store = store()
        val kept = freePort()
        store.setPort(kept)
        ServerSocket().use { holder ->
            holder.bind(InetSocketAddress("127.0.0.1", 0))
            store.setPort(holder.localPort)
            assertEquals("a busy port must not overwrite $kept", kept, store.currentPort())
        }
    }

    // --- acceptance criterion 3: survives a restart -----------------------

    @Test
    fun `the persisted port survives a process restart`() = runBlocking {
        val chosen = freePort()
        val first = store()
        first.setPort(chosen)
        assertEquals(chosen, first.currentPort())

        restartProcess()

        val restarted = store()
        assertEquals(
            "the port must come back after a restart",
            chosen,
            restarted.currentPort(),
        )
    }

    @Test
    fun `the default is reported when nothing was ever stored`() = runBlocking {
        assertEquals(PortAllocator.DEFAULT_PORT, store().currentPort())
    }

    @Test
    fun `a restart after a rejected write still reports the default`() = runBlocking {
        store().setPort(80)
        restartProcess()
        assertEquals(PortAllocator.DEFAULT_PORT, store().currentPort())
    }

    @Test
    fun `a restart after a busy port leaves the default in place`() = runBlocking {
        ServerSocket().use { holder ->
            holder.bind(InetSocketAddress("127.0.0.1", 0))
            store().setPort(holder.localPort)
        }
        restartProcess()
        assertEquals(PortAllocator.DEFAULT_PORT, store().currentPort())
    }

    @Test
    fun `a port written before a restart is still writable afterwards`() = runBlocking {
        // Ports are looked up, never hardcoded: a literal like 90211 can be
        // occupied on the machine running the tests, and setPort would then
        // correctly refuse it — a green test has to depend on the code under
        // test, not on which ports happen to be free on this host.
        val first = freePort()
        val second = freePort(first + 1)

        // One store at a time. DataStore allows exactly one instance per file
        // per process, so `store()` must not be called again while a previous
        // one is still alive — that is a test bug, not a product behaviour.
        val beforeRestart = store()
        beforeRestart.setPort(first)
        assertEquals(first, beforeRestart.currentPort())

        restartProcess()
        val afterFirst = store()
        afterFirst.setPort(second)
        assertEquals(second, afterFirst.currentPort())

        restartProcess()
        val afterSecond = store()
        assertEquals(
            "the value written after the first restart must survive the second",
            second,
            afterSecond.currentPort(),
        )
    }

    @Test
    fun `recordBoundPort stores a port the server already proved it can bind`() = runBlocking {
        val store = store()
        val bound = freePort()
        store.recordBoundPort(bound)
        assertEquals(bound, store.currentPort())
    }

    @Test
    fun `recordBoundPort refuses an out-of-range port`() = runBlocking {
        val store = store()
        store.recordBoundPort(70000)
        assertEquals(
            "an impossible port must not be recorded",
            PortAllocator.DEFAULT_PORT,
            store.currentPort(),
        )
    }

    @Test
    fun `a successful write clears the previous message`() = runBlocking {
        val store = store()
        store.setPort(80)
        assertNotNull(store.lastMessage.first())
        store.setPort(freePort())
        assertNull("an accepted write must clear the stale message", store.lastMessage.first())
    }
}
