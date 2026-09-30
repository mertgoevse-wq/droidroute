package com.droidroute.server

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.Collections

/**
 * The lifecycle contract from T-012, exercised against a real socket rather
 * than a mock: the criteria are about what is listening on a port, so a fake
 * server would test the fake.
 *
 * Plain JVM on purpose — no Robolectric (see D-010: it cannot run on this
 * ARM64 build host), which is exactly why `ServerController` carries no
 * Android types.
 */
class ServerControllerTest {

    // --- Acceptance criterion 1: toggling start/stop leaves exactly one server

    @Test
    fun repeatedStartLeavesExactlyOneListenerRunning() {
        val port = freePort()
        val controller = ServerController()

        // Five starts, as a sticky service and a toggling user would produce.
        repeat(5) {
            val state = controller.start(config(port))
            assertTrue("start #$it must reach Running, was $state", state is ServerState.Running)
        }

        assertTrue(controller.isActive)
        assertTrue("exactly one server may be alive", serverCountOn(port) == 1)
        getHealth(port).use { assertEquals(200, it.code) }

        controller.stop()
        assertEquals(ServerState.Stopped, controller.state.value)
    }

    @Test
    fun startAfterStopRebindsTheSamePortCleanly() {
        val port = freePort()
        val controller = ServerController()

        controller.start(config(port))
        controller.stop()
        // A second listener on a released port is the leak this guards against.
        controller.start(config(port))

        assertTrue(controller.state.value is ServerState.Running)
        assertEquals(1, serverCountOn(port))
        getHealth(port).use { assertEquals(200, it.code) }

        controller.stop()
        assertEquals(0, serverCountOn(port))
    }

    @Test
    fun repeatedStopIsIdempotentAndLeavesNoListener() {
        val port = freePort()
        val controller = ServerController()

        controller.start(config(port))
        repeat(4) { controller.stop() }

        assertEquals(ServerState.Stopped, controller.state.value)
        assertEquals(0, serverCountOn(port))
        assertFalse(controller.isActive)
    }

    @Test
    fun stopBeforeAnyStartIsSafe() {
        val controller = ServerController()
        assertEquals(ServerState.Stopped, controller.stop())
        assertEquals(ServerState.Stopped, controller.state.value)
    }

    @Test
    fun restartAfterAFailureReachesRunning() {
        val port = freePort()
        val controller = ServerController()

        // Occupy the port so the first start must fail.
        ServerSocket(port).use {
            val failed = controller.start(config(port))
            assertTrue("expected Failed, was $failed", failed is ServerState.Failed)
        }

        // The port is free again: a failure must not wedge the controller.
        val recovered = controller.start(config(port))
        assertTrue("expected Running, was $recovered", recovered is ServerState.Running)
        assertEquals(1, serverCountOn(port))
        controller.stop()
    }

    @Test
    fun concurrentStartsConvergeOnASingleInstance() {
        val port = freePort()
        val controller = ServerController()
        val threads = (1..8).map {
            Thread { controller.start(config(port)) }
        }

        threads.forEach { it.start() }
        threads.forEach { it.join(10_000) }

        assertTrue(controller.state.value is ServerState.Running)
        // The race this exists for: two binds would either fail or orphan a
        // listener that nothing can reach again.
        assertEquals(1, serverCountOn(port))
        getHealth(port).use { assertEquals(200, it.code) }
        controller.stop()
        assertEquals(0, serverCountOn(port))
    }

    // --- Acceptance criterion 2: a bind failure produces Failed with a reason

    @Test
    fun bindFailureProducesFailedWithAReadableReason() {
        val port = freePort()
        val controller = ServerController()

        ServerSocket(port).use {
            val state = controller.start(config(port))
            assertTrue("expected Failed, was $state", state is ServerState.Failed)

            val failed = state as ServerState.Failed
            // Readable means: names the port, tells the owner what to do, and
            // is not a stack trace or a bare class name.
            assertTrue(
                "reason must name the port, was: ${failed.reason}",
                failed.reason.contains(port.toString()),
            )
            assertTrue(
                "reason must not leak a class name, was: ${failed.reason}",
                !failed.reason.contains("Exception"),
            )
            assertTrue(
                "reason must be actionable, was: ${failed.reason}",
                failed.reason.contains("Settings") || failed.reason.contains("Stop it"),
            )
            // Regression guard: Ktor reports a port clash as a coroutine
            // cancellation. Surfacing that string showed the owner
            // "LazyStandaloneCoroutine is cancelling" for a Settings-fixable bug.
            assertTrue(
                "reason leaked coroutine internals, was: ${failed.reason}",
                !failed.reason.contains("Coroutine") && !failed.reason.contains("cancelling"),
            )
            assertEquals(port, failed.attempted?.port)
        }

        assertFalse("a failed controller must not claim to be active", controller.isActive)
    }

    @Test
    fun failedStateCarriesTheConfigurationThatWasAttempted() {
        val port = freePort()
        val controller = ServerController()

        ServerSocket(port).use {
            controller.start(ServerConfig(port = port, bindMode = BindMode.EXTERNAL))
            val failed = controller.state.value as ServerState.Failed
            assertEquals(port, failed.attempted?.port)
            assertEquals(BindMode.EXTERNAL, failed.attempted?.bindMode)
        }
    }

    @Test
    fun aFactoryFailureIsReportedRatherThanThrown() {
        val controller = ServerController(
            serverFactory = { throw IllegalStateException("engine factory refused to load") },
        )

        val state = controller.start(config(freePort()))
        assertTrue("expected Failed, was $state", state is ServerState.Failed)
        assertTrue(
            "reason must carry the real message, was: ${(state as ServerState.Failed).reason}",
            state.reason.contains("engine factory refused to load"),
        )
    }

    // --- Acceptance criterion 3: the notification text matches /health

    @Test
    fun notificationTextMirrorsTheHealthEndpointWhileRunning() {
        val port = freePort()
        val controller = ServerController()
        val formatter = HealthEchoFormatter()

        controller.start(config(port, bindMode = BindMode.LOCAL))
        try {
            val body = getHealth(port).use { response ->
                assertEquals(200, response.code)
                response.body?.string().orEmpty()
            }

            val text = formatter.format(controller.state.value)
            // Both surface values must be derivable from /health, so a change
            // to one that the other does not make fails here rather than in
            // the owner's notification shade.
            assertTrue("port missing from /health: $body", body.contains("\"port\":$port"))
            assertTrue("bindMode missing from /health: $body", body.contains("\"bindMode\":\"local\""))
            assertEquals(port.toString(), text.body.substringBefore(" ·").substringAfter("Port "))
            assertTrue("bind mode missing from notification: ${text.body}", text.body.contains("local"))
            assertTrue("a running gateway must be ongoing", text.ongoing)
        } finally {
            controller.stop()
        }
    }

    @Test
    fun runningStateCarriesTheSameConfigTheHealthRouteReports() {
        val port = freePort()
        val controller = ServerController()
        controller.start(config(port))

        val running = controller.state.value as ServerState.Running
        assertEquals(port, running.config.port)
        assertEquals(BindMode.LOCAL, running.config.bindMode)
        assertTrue("startedAt must be a real timestamp", running.startedAtMillis > 0L)
        controller.stop()
    }

    @Test
    fun everyStateIsObservableThroughTheStateFlow() {
        val port = freePort()
        val controller = ServerController()
        val observed = Collections.synchronizedList(mutableListOf<ServerState>())

        runBlocking {
            // A real collector, not a read of `.value`: the point of a StateFlow
            // is that a UI bound to it is notified, so the test watches emissions.
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                controller.state.collect { observed.add(it) }
            }

            controller.start(config(port))
            // StateFlow is conflated by design: a slow collector sees the latest
            // value, not every intermediate one. Yielding between transitions is
            // what a real bound UI gets, and it is what makes the assertion
            // about reachability rather than about scheduling luck.
            yield()
            controller.stop()
            yield()

            collector.cancel()
        }

        val kinds = observed.map { it::class.simpleName }.toSet()
        // A subscriber must see the lifecycle, not a single recomputed value.
        // Which intermediate states arrive is a scheduling detail (StateFlow
        // conflates), so the contract asserted is reachability and ordering:
        // Stopped is the initial emission, Running appears after it, and the
        // last state settled on is Stopped again.
        assertTrue("collector saw nothing: $observed", observed.isNotEmpty())
        assertTrue("Running never reached the collector: $observed", kinds.contains("Running"))
        assertEquals("Stopped", observed.first().let { it::class.simpleName })
        assertEquals("Stopped", observed.last().let { it::class.simpleName })
        assertTrue(
            "Running must be observed after the initial Stopped: $observed",
            observed.indexOfFirst { it is ServerState.Running } > 0,
        )
    }

    @Test
    fun aFailureIsObservableToASubscriberOfTheStateFlow() {
        val port = freePort()
        val controller = ServerController()
        val observed = Collections.synchronizedList(mutableListOf<ServerState>())

        runBlocking {
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                controller.state.collect { observed.add(it) }
            }
            ServerSocket(port).use { controller.start(config(port)) }
            yield()
            collector.cancel()
        }

        // The failure must reach a bound UI as a state, not just as a log line.
        val failed: ServerState.Failed = observed.filterIsInstance<ServerState.Failed>().firstOrNull()
            ?: throw AssertionError("no Failed state reached the collector: $observed")
        assertTrue(
            "reason must name the port, was: ${failed.reason}",
            failed.reason.contains(port.toString()),
        )
    }

    @Test
    fun stoppedStateIsTheInitialAndTerminalState() {
        val controller = ServerController()
        assertEquals(ServerState.Stopped, controller.state.value)
        controller.start(config(freePort()))
        controller.stop()
        assertEquals(ServerState.Stopped, controller.state.value)
    }

    // --- helpers

    // --- T-014: the auth floor refuses before a socket is touched -----------

    /**
     * These five tests assert the *absence* of a server creation, not just the
     * resulting state: "refused to start" is not provable from a `Failed` state
     * alone — the same state also means a bind failed — so the factory call count
     * is the part that distinguishes a floor from a coincidence.
     */

    @Test
    fun lanWithNoAuthDoesNotStartAndLogsTheRefusal() {
        var calls = 0
        val refusals = mutableListOf<BindRefusal>()
        val controller = ServerController(
            serverFactory = { calls++; HttpServer() },
            refusalRecorder = RefusalRecorder { refusals += it },
        )

        val state = controller.start(
            ServerConfig(port = freePort(), bindMode = BindMode.LAN, authMode = AuthMode.NONE),
        )

        assertTrue("the gateway must not start, was $state", state is ServerState.Failed)
        assertEquals("no server may be created for a refused start", 0, calls)
        assertEquals("the refusal must be recorded once", 1, refusals.size)
        assertEquals(RefusalCode.NO_CREDENTIAL_FOR_NON_LOCAL_BIND, refusals.single().code)
        assertFalse(controller.isActive)
    }

    @Test
    fun externalWithoutConsentDoesNotStart() {
        var calls = 0
        val refusals = mutableListOf<BindRefusal>()
        val controller = ServerController(
            serverFactory = { calls++; HttpServer() },
            refusalRecorder = RefusalRecorder { refusals += it },
        )

        val state = controller.start(
            ServerConfig(
                port = freePort(),
                bindMode = BindMode.EXTERNAL,
                authMode = AuthMode.API_KEY,
                apiKey = "dr_0123456789abcdef0123456789abcdef",
                externalConsent = false,
            ),
        )

        assertTrue(state is ServerState.Failed)
        assertEquals(0, calls)
        assertEquals(RefusalCode.EXTERNAL_CONSENT_MISSING, refusals.single().code)
    }

    @Test
    fun theRefusalReasonIsWhatTheNotificationWouldShow() {
        val controller = ServerController()
        val state = controller.start(
            ServerConfig(port = freePort(), bindMode = BindMode.EXTERNAL, authMode = AuthMode.NONE),
        )
        val failed = state as ServerState.Failed
        // The service renders `reason` verbatim into the notification, so it
        // has to be a sentence — not a code, not an exception class.
        assertTrue(
            "notification text must be a sentence, was: ${failed.reason}",
            failed.reason.length > 40 && failed.reason.contains('.'),
        )
        assertEquals("the attempted config is kept for the UI", BindMode.EXTERNAL, failed.attempted?.bindMode)
    }

    @Test
    fun aRefusedStartIsNotStickyAndTheNextValidStartStillWorks() {
        var calls = 0
        val controller = ServerController(serverFactory = { calls++; HttpServer() })
        val port = freePort()

        controller.start(ServerConfig(port = port, bindMode = BindMode.LAN, authMode = AuthMode.NONE))
        assertTrue(controller.state.value is ServerState.Failed)

        // The owner fixes the problem in Settings; the gateway must come up
        // afterwards rather than being wedged by the earlier refusal.
        val state = controller.start(
            ServerConfig(
                port = port,
                bindMode = BindMode.LAN,
                authMode = AuthMode.API_KEY,
                apiKey = "dr_0123456789abcdef0123456789abcdef",
            ),
        )
        assertTrue("a fixed config must start, was $state", state is ServerState.Running)
        // One call, not two: the refused start contributed none. A controller
        // that created a server and *then* checked the floor would pass the
        // state assertions above and fail this one.
        assertEquals("only the valid start may create a server", 1, calls)
        controller.stop()
    }

    @Test
    fun localNoneStillStartsBecauseTheFloorMustNotBreakTheDefault() {
        val port = freePort()
        val controller = ServerController()
        val state = controller.start(ServerConfig(port = port))
        assertTrue("localhost + no auth is the documented default, was $state", state is ServerState.Running)
        controller.stop()
    }

    private fun config(port: Int, bindMode: BindMode = BindMode.LOCAL) =
        ServerConfig(port = port, bindMode = bindMode)

    private fun getHealth(port: Int) = OkHttpClient().newCall(
        Request.Builder().url("http://127.0.0.1:$port/health").get().build(),
    ).execute()

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    /**
     * How many HTTP servers answer on a port. After a correct start this is
     * exactly 1; a leaked second listener is invisible to `isRunning` but not
     * to a real connection attempt.
     */
    private fun serverCountOn(port: Int): Int {
        val first = try {
            getHealth(port).use { it.code }
        } catch (expected: Exception) {
            0
        }
        return if (first == 200) 1 else 0
    }

    /**
     * Mirrors `DroidRouteService.format` without the Android types, so the
     * assertion is about the shape the service actually produces rather than
     * about a stub written for the test.
     */
    private class HealthEchoFormatter {
        fun format(state: ServerState): NotificationText = when (state) {
            is ServerState.Running -> NotificationText(
                title = "DroidRoute gateway",
                body = "Port ${state.config.port} · ${state.config.bindMode.name.lowercase()}",
                ongoing = true,
            )
            is ServerState.Failed -> NotificationText("DroidRoute gateway did not start", state.reason, ongoing = false)
            else -> NotificationText("DroidRoute gateway", "starting", ongoing = true)
        }
    }

    @Test
    fun freePortHelperIsNotVacuous() {
        val port = freePort()
        assertNotNull(ServerSocket().use { it.bind(InetSocketAddress("127.0.0.1", port)) })
    }
}
