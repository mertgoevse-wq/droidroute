package com.droidroute.server

import com.droidroute.logging.LogRecord
import io.ktor.server.application.call
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import java.net.ServerSocket
import java.util.Collections
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestIdPluginTest {

    private val canary = "dr_CANARY0123456789ABCDEFGHIJKLMNOPQRSTUV"
    private val client = OkHttpClient()

    @Test
    fun everyResponseCarriesAnIdThatMatchesItsLogRecord() {
        val records = Collections.synchronizedList(mutableListOf<LogRecord>())
        val authLines = Collections.synchronizedList(mutableListOf<String>())
        val port = freePort()
        val server = HttpServer(
            routeInstaller = { get("/v1/ping") { call.respondText("pong") } },
            authLogSink = { authLines.add(it) },
            requestLogSink = { records.add(it) },
        )
        server.start(ServerConfig(port = port, bindMode = BindMode.LOCAL, authMode = AuthMode.API_KEY, apiKey = canary))

        try {
            // 200 with a valid key
            val ok = get(port, "/v1/ping", "x-api-key" to canary)
            assertEquals(200, ok.code)
            val okId = ok.header(REQUEST_ID_HEADER) ?: error("200 response has no $REQUEST_ID_HEADER")

            // 401 without a key: the id must still be there
            val denied = get(port, "/v1/ping")
            assertEquals(401, denied.code)
            val deniedId = denied.header(REQUEST_ID_HEADER) ?: error("401 response has no $REQUEST_ID_HEADER")

            assertTrue("ids must differ per request", okId != deniedId)
            // Settle: ResponseSent logs after the body is written.
            waitFor { records.size >= 2 }

            val byId = records.associateBy { it.extra.toString().substringAfter("\"request_id\":\"").substringBefore("\"") }
            assertTrue("no log record for $okId", byId.containsKey(okId))
            assertTrue("no log record for $deniedId", byId.containsKey(deniedId))
            assertTrue(byId.getValue(deniedId).result == "status=401")
        } finally {
            server.stop()
        }
    }

    @Test
    fun thePresentedKeyNeverReachesAnyLogLine() {
        val recordLines = Collections.synchronizedList(mutableListOf<String>())
        val authLines = Collections.synchronizedList(mutableListOf<String>())
        val port = freePort()
        val server = HttpServer(
            routeInstaller = { get("/v1/ping") { call.respondText("pong") } },
            authLogSink = { authLines.add(it) },
            requestLogSink = { recordLines.add(it.toJsonLine()) },
        )
        server.start(ServerConfig(port = port, bindMode = BindMode.LOCAL, authMode = AuthMode.API_KEY, apiKey = canary))

        try {
            get(port, "/v1/ping", "x-api-key" to "wrong-$canary").close()
            get(port, "/v1/ping", "x-api-key" to canary).close()
            get(port, "/v1/ping", "Authorization" to "Bearer $canary").close()
            waitFor { recordLines.size >= 3 }

            val everything = recordLines + authLines
            assertTrue(everything.isNotEmpty())
            everything.forEach { line ->
                assertFalse("canary leaked: $line", line.contains(canary))
                assertFalse("canary prefix leaked: $line", line.contains("CANARY0123"))
            }
        } finally {
            server.stop()
        }
    }

    private fun get(port: Int, path: String, vararg headers: Pair<String, String>) =
        client.newCall(
            Request.Builder().url("http://127.0.0.1:$port$path").apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.build(),
        ).execute()

    private fun waitFor(timeoutMs: Long = 2_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(10)
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }
}
