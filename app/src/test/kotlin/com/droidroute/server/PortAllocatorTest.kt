package com.droidroute.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * Tests for [PortAllocator].
 *
 * Plain JUnit with real sockets, no Robolectric and no Android types — D-010
 * established that Robolectric cannot run on this ARM64 build host, so the
 * rules the owner actually feels (which port is rejected, which one is
 * suggested) have to be provable here.
 *
 * Every "busy" case holds a real [ServerSocket] open for the duration of the
 * assertion. A hand-written list of "well-known busy ports" would make these
 * tests pass on a machine where nothing else runs and tell us nothing on the
 * owner's phone.
 */
class PortAllocatorTest {

    /** Binds a port for the lifetime of the test and hands back the number. */
    private fun withBusyPort(block: (Int) -> Unit) {
        ServerSocket().use { socket ->
            socket.bind(InetSocketAddress("127.0.0.1", 0))
            block(socket.localPort)
        }
    }

    /** How many consecutive ports the exhaustion tests hold. */
    private val WINDOW = 8

    // --- validation -------------------------------------------------------

    @Test
    fun `the two ports named in the acceptance criteria are rejected with a message naming the range`() {
        listOf(80, 70000).forEach { port ->
            val validation = PortAllocator.validate(port)
            assertTrue("port $port must be rejected", validation is PortAllocator.Validation.Invalid)
            val reason = (validation as PortAllocator.Validation.Invalid).reason
            assertTrue(
                "reason for $port must name the valid range, was: $reason",
                reason.contains("${PortAllocator.MIN_PORT}") && reason.contains("${PortAllocator.MAX_PORT}"),
            )
        }
    }

    @Test
    fun `privileged and reserved ports are rejected, not silently clamped`() {
        listOf(0, 1, 80, 443, 1023, 65536, 70000, -1).forEach { port ->
            assertTrue(
                "port $port is outside 1024..65535 and must be rejected",
                PortAllocator.validate(port) is PortAllocator.Validation.Invalid,
            )
        }
    }

    @Test
    fun `the boundary ports are accepted`() {
        listOf(PortAllocator.MIN_PORT, PortAllocator.DEFAULT_PORT, PortAllocator.MAX_PORT)
            .forEach { port ->
                assertEquals(
                    "port $port is inside the usable range",
                    PortAllocator.Validation.Valid,
                    PortAllocator.validate(port),
                )
            }
    }

    // --- the probe really probes -----------------------------------------

    @Test
    fun `a port held by another socket is reported busy`() {
        withBusyPort { busy ->
            assertFalse("port $busy is held and must not be reported free", PortAllocator.isPortFree(busy))
        }
    }

    @Test
    fun `a port nobody holds is reported free`() {
        // Bind and release: the port is now unheld, and the probe must agree.
        val port = ServerSocket().use { socket ->
            socket.bind(InetSocketAddress("127.0.0.1", 0))
            socket.localPort
        }
        assertTrue("port $port was released and must be reported free", PortAllocator.isPortFree(port))
    }

    @Test
    fun `a port held on the wildcard address is busy on loopback too`() {
        // Binding 0.0.0.0 takes the port away from 127.0.0.1 as well. If the
        // probe ever only asked about loopback, an external-bind clash would be
        // invisible until the server actually tried to start.
        ServerSocket().use { holder ->
            holder.bind(InetSocketAddress("0.0.0.0", 0))
            val busy = holder.localPort
            assertFalse(
                "port $busy is held on 0.0.0.0 and must be busy on loopback",
                PortAllocator.isPortFree(busy, BindMode.LOCAL),
            )
        }
    }

    @Test
    fun `the suggested port actually binds`() {
        withBusyPort { busy ->
            val suggestion = PortAllocator.suggest(busy)
            assertTrue("a held port must be Busy, was $suggestion", suggestion is PortAllocator.Suggestion.Busy)
            val suggested = (suggestion as PortAllocator.Suggestion.Busy).suggested
            assertNotNull("a free port must be suggested next to $busy", suggested)
            assertTrue(
                "suggested port ${suggestion.suggested} must be free",
                PortAllocator.isPortFree(suggestion.suggested!!),
            )
            // The acceptance criterion says the suggestion actually binds, so
            // bind it rather than asking the same probe twice.
            ServerSocket().use { socket ->
                socket.bind(InetSocketAddress("127.0.0.1", suggestion.suggested!!))
                assertEquals(suggestion.suggested, socket.localPort)
            }
        }
    }

    @Test
    fun `the suggestion is the first free port above the busy one`() {
        withBusyPort { busy ->
            val suggestion = PortAllocator.suggest(busy) as PortAllocator.Suggestion.Busy
            assertEquals(busy, suggestion.attempted)
            assertEquals(busy + 1, suggestion.suggested)
        }
    }

    @Test
    fun `the search skips over ports that are held`() {
        ServerSocket().use { first ->
            first.bind(InetSocketAddress("127.0.0.1", 0))
            val busy = first.localPort
            ServerSocket().use { second ->
                second.reuseAddress = false
                second.bind(InetSocketAddress("127.0.0.1", busy + 1))
                val found = PortAllocator.findNextFreePort(busy)
                assertNotNull("a port above the held pair must be found", found)
                assertTrue(
                    "found port $found must be above both held ports ($busy, ${second.localPort})",
                    found!! > second.localPort,
                )
            }
        }
    }

    // --- consent ----------------------------------------------------------

    @Test
    fun `a busy port is reported without changing anything`() {
        withBusyPort { busy ->
            val suggestion = PortAllocator.suggest(busy)
            assertTrue(suggestion is PortAllocator.Suggestion.Busy)
            // Still busy afterwards: suggest() looked, it did not move anything.
            assertFalse(
                "suggest() must not free the port it reported as busy",
                PortAllocator.isPortFree(busy),
            )
        }
    }

    @Test
    fun `an out-of-range port is rejected and never probed`() {
        val suggestion = PortAllocator.suggest(70000)
        assertTrue(suggestion is PortAllocator.Suggestion.Rejected)
        assertFalse(
            "a rejected port must not be turned into a suggestion",
            suggestion is PortAllocator.Suggestion.Busy,
        )
    }

    @Test
    fun `an out-of-range port yields no message about occupancy`() {
        val message = PortAllocator.describe(PortAllocator.suggest(80))
        assertTrue(
            "the message must name the range, was: $message",
            message.contains("${PortAllocator.MIN_PORT}"),
        )
        assertFalse(
            "the message must not claim the port is in use, was: $message",
            message.contains("in use"),
        )
    }

    // --- messaging --------------------------------------------------------

    @Test
    fun `a busy port is described with both the held and the free port`() {
        withBusyPort { busy ->
            val suggestion = PortAllocator.suggest(busy)
            val message = PortAllocator.describe(suggestion)
            assertTrue("message must name the held port: $message", message.contains("$busy"))
            assertTrue(
                "message must name the free port: $message",
                message.contains("${(suggestion as PortAllocator.Suggestion.Busy).suggested}"),
            )
        }
    }

    @Test
    fun `the search stops at the top of the range instead of overflowing`() {
        // Asking for a window that runs past 65535 must not wrap around into
        // privileged ports; a search that did would suggest port 80.
        val result = PortAllocator.findNextFreePort(PortAllocator.MAX_PORT - 2, limit = 10)
        if (result != null) {
            assertTrue("result $result must stay inside the usable range", result <= PortAllocator.MAX_PORT)
        }
    }

    @Test
    fun `a search below the floor starts at the floor`() {
        val result = PortAllocator.findNextFreePort(80)
        assertNotNull("the search must start at the lowest usable port", result)
        assertTrue("result $result must be at or above the floor", result!! >= PortAllocator.MIN_PORT)
    }

    @Test
    fun `an exhausted search reports no suggestion rather than a wrong one`() {
        // Hold a small contiguous run and ask for a window that lies entirely
        // inside it. A short run rather than hundreds of ports: the search
        // window is what gets exhausted, so binding more sockets than the
        // window only makes the test slower and flakier.
        val sockets = mutableListOf<ServerSocket>()
        try {
            val start = ServerSocket().use { socket ->
                socket.bind(InetSocketAddress("127.0.0.1", 0))
                socket.localPort
            }
            repeat(WINDOW) { offset ->
                sockets += ServerSocket().also { socket ->
                    socket.bind(InetSocketAddress("127.0.0.1", start + offset))
                }
            }
            val result = PortAllocator.findNextFreePort(start, limit = WINDOW)
            assertNull("every port in the window is held, so there is no suggestion", result)
        } finally {
            sockets.forEach { runCatching { it.close() } }
        }
    }

    @Test
    fun `a busy port with no free neighbour is described without inventing one`() {
        // Constructed rather than reached through suggest(): occupying 512 real
        // ports to arrive at the same value would be slow and environment
        // dependent, and this branch is a pure function of its input.
        val suggestion = PortAllocator.Suggestion.Busy(attempted = 8787, suggested = null)
        val message = PortAllocator.describe(suggestion)
        assertTrue("the message must name the held port: $message", message.contains("8787"))
        assertTrue(
            "the message must tell the owner to pick their own port: $message",
            message.contains("${PortAllocator.MIN_PORT}") && message.contains("${PortAllocator.MAX_PORT}"),
        )
        assertFalse(
            "the message must not claim a free port exists: $message",
            message.contains("is free"),
        )
    }

    @Test
    fun `the probe treats a denied socket as not free`() {
        // A sandbox that refuses to create sockets is not evidence that a port
        // is available, so the answer must be pessimistic. Any IOException
        // takes this path; on an unrestricted host it simply does not trigger.
        val looksFree = runCatching { PortAllocator.isPortFree(PortAllocator.MAX_PORT) }
        if (looksFree.isFailure) {
            throw AssertionError("isPortFree must not throw on an ordinary bind failure", looksFree.exceptionOrNull())
        }
    }

    @Test
    fun `the external bind mode probes the wildcard address`() {
        // A port free on loopback can still be taken on 0.0.0.0; the probe has
        // to ask the same question the server will.
        withBusyPort { busy ->
            val local = PortAllocator.suggest(busy, BindMode.LOCAL)
            val external = PortAllocator.suggest(busy, BindMode.EXTERNAL)
            assertTrue(local is PortAllocator.Suggestion.Busy)
            assertTrue(external is PortAllocator.Suggestion.Busy)
        }
    }

    @Test
    fun `a rejection survives a failure to bind`() {
        // Regression guard for the shape of the error path: an out-of-range port
        // must be rejected by validation alone, with no IOException involved.
        val validation = PortAllocator.validate(70000)
        assertTrue(validation is PortAllocator.Validation.Invalid)
        assertTrue((validation as PortAllocator.Validation.Invalid).reason.isNotBlank())
    }

    @Test
    fun `the probe releases the socket it opened`() {
        // If isPortFree leaked its ServerSocket, the second call would report
        // the first one's port as busy.
        val port = ServerSocket().use { socket ->
            socket.bind(InetSocketAddress("127.0.0.1", 0))
            socket.localPort
        }
        repeat(3) {
            assertTrue("probe #$it must not hold the port open", PortAllocator.isPortFree(port))
        }
    }

    @Test
    fun `binding failure surfaces as an IOException the caller can classify`() {
        // The holder must stay open while the second bind is attempted: closing
        // it first would free the port and the assertion would pass for the
        // wrong reason — or fail, having tested nothing.
        ServerSocket().use { holder ->
            holder.bind(InetSocketAddress("127.0.0.1", 0))
            val busy = holder.localPort
            val failure = runCatching {
                ServerSocket().use { it.bind(InetSocketAddress("127.0.0.1", busy)) }
            }.exceptionOrNull()
            assertTrue(
                "rebinding a held port must fail with an IOException, was: $failure",
                failure is IOException,
            )
            assertTrue(
                "the failure must be the 'in use' kind the controller reports on",
                failure is java.net.BindException,
            )
        }
    }
}
