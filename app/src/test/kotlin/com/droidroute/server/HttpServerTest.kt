package com.droidroute.server

import java.net.ServerSocket
import java.net.InetSocketAddress
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpServerTest {
    @Test
    fun healthRouteIncludesVersionUptimePortAndBindMode() {
        val port = freePort()
        val server = HttpServer()
        server.start(ServerConfig(port = port, bindMode = BindMode.LOCAL))

        try {
            val response = getHealth(port)
            assertEquals(200, response.code)
            val body = response.body?.string().orEmpty()
            assertTrue(body.contains("\"version\":\"0.1.0\""))
            assertTrue(body.contains("\"uptimeMs\":"))
            assertTrue(body.contains("\"port\":$port"))
            assertTrue(body.contains("\"bindMode\":\"local\""))
        } finally {
            server.stop()
        }
    }

    @Test
    fun stopReleasesTheListeningPortWithinOneSecond() {
        val port = freePort()
        val server = HttpServer()
        server.start(ServerConfig(port = port, bindMode = BindMode.LOCAL))

        getHealth(port).use { assertEquals(200, it.code) }
        server.stop()
        assertFalse(server.isRunning)

        ServerSocket().use { socket ->
            socket.reuseAddress = true
            socket.bind(InetSocketAddress("127.0.0.1", port))
            assertNotNull(socket.localSocketAddress)
        }
    }

    @Test
    fun bindFailureIsReportedAsTypedStartError() {
        val port = freePort()
        ServerSocket(port).use {
            val error = try {
                HttpServer().start(ServerConfig(port = port, bindMode = BindMode.LOCAL))
                null
            } catch (failure: ServerStartException) {
                failure
            }

            assertNotNull(error)
            assertEquals(port, error?.port?.value)
            assertEquals(BindMode.LOCAL, error?.bindMode)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun portRejectsValuesOutsideTcpRange() {
        Port(0)
    }

    @Test
    fun startingTwiceIsRejectedWhileRunning() {
        val port = freePort()
        val server = HttpServer()
        server.start(ServerConfig(port = port, bindMode = BindMode.LOCAL))

        try {
            val failure = try {
                server.start(ServerConfig(port = freePort(), bindMode = BindMode.LOCAL))
                null
            } catch (expected: IllegalStateException) {
                expected
            }

            assertNotNull(failure)
            assertTrue(failure?.message?.contains("already running") == true)
        } finally {
            server.stop()
        }
    }

    @Test
    fun stopIsIdempotentAndSafeBeforeStart() {
        val server = HttpServer()
        server.stop()
        assertFalse(server.isRunning)

        server.start(ServerConfig(port = freePort(), bindMode = BindMode.LOCAL))
        server.stop()
        server.stop()
        assertFalse(server.isRunning)
    }

    private fun getHealth(port: Int) = OkHttpClient().newCall(
        Request.Builder().url("http://127.0.0.1:$port/health").get().build(),
    ).execute()

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }
}
