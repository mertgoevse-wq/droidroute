package com.droidroute.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestLogTest {

    private val canary = "dr_CANARY0123456789ABCDEFGHIJKLMNOPQRSTUV"

    @Test
    fun lineHasTheShellRecordShapeAndRequestId() {
        val line = RequestLog.record(
            requestId = "req-1",
            method = "GET",
            path = "/health",
            status = 200,
            durMs = 3,
            headers = mapOf("Accept" to "application/json"),
        ).toJsonLine()

        assertTrue(line.contains("\"task\":\"chain\""))
        assertTrue(line.contains("\"action\":\"request\""))
        assertTrue(line.contains("\"target\":\"GET /health\""))
        assertTrue(line.contains("\"result\":\"status=200\""))
        assertTrue(line.contains("\"dur_ms\":3"))
        assertTrue(line.contains("\"request_id\":\"req-1\""))
    }

    @Test
    fun aCredentialSentAsAHeaderNeverReachesTheLine() {
        val line = RequestLog.record(
            requestId = "req-2",
            method = "POST",
            path = "/v1/chat/completions",
            status = 401,
            durMs = 1,
            headers = mapOf(
                "x-api-key" to canary,
                "Authorization" to "Bearer $canary",
                "Content-Type" to "application/json",
            ),
        ).toJsonLine()

        assertFalse("canary leaked into log line", line.contains(canary))
        assertFalse(line.contains("x-api-key"))
        assertFalse(line.contains("authorization", ignoreCase = true))
        assertTrue("allowlisted header must still be logged", line.contains("application/json"))
    }

    @Test
    fun aCredentialInTheQueryStringIsNotLogged() {
        val line = RequestLog.record(
            requestId = "req-3",
            method = "GET",
            path = "/v1/models?key=$canary",
            status = 200,
            durMs = 1,
            headers = emptyMap(),
        ).toJsonLine()

        assertFalse(line.contains(canary))
        assertTrue(line.contains("\"target\":\"GET /v1/models\""))
    }

    @Test
    fun attemptsAreOmittedUntilRoutingExists() {
        val line = RequestLog.record("req-4", "GET", "/health", 200, 1, emptyMap()).toJsonLine()
        assertFalse("attempts must not be invented before routing (phase 06)", line.contains("attempts"))
    }

    @Test
    fun serverErrorsAreLoggedAtErrorLevel() {
        val record = RequestLog.record("req-5", "GET", "/x", 503, 1, emptyMap())
        assertEquals(LogLevel.ERROR, record.level)
    }

    @Test
    fun buildingAndSerialisingOneRecordStaysUnderTheFiveMillisecondBudget() {
        val headers = mapOf("Accept" to "application/json", "User-Agent" to "test", "x-api-key" to canary)
        // Warm up the JIT so the measurement reflects steady state, not class loading.
        repeat(200) { RequestLog.record("warm", "GET", "/health", 200, 1, headers).toJsonLine() }

        val runs = 1_000
        val started = System.nanoTime()
        repeat(runs) { RequestLog.record("req-$it", "GET", "/health", 200, 1, headers).toJsonLine() }
        val perCallMs = (System.nanoTime() - started) / runs / 1_000_000.0

        println("RequestLog build+serialise: %.4f ms per request (%d runs)".format(perCallMs, runs))
        assertTrue("logging adds ${"%.4f".format(perCallMs)} ms, budget is 5 ms", perCallMs < 5.0)
    }
}
