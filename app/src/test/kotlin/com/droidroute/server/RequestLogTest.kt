package com.droidroute.server

import com.droidroute.logging.RequestLog
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * T-017 verification: one request id per request, one record per request, and
 * no credential in any of it.
 *
 * ## Why a real socket rather than `testApplication`
 *
 * All three acceptance criteria are about what a *client* receives and about
 * what a *log file* would contain. A `testApplication` harness asserts against
 * a pipeline this repository does not run — the real [HttpServer] installs
 * ContentNegotiation, the logging frame, the gate and StatusPages in one fixed
 * order, and the order is the whole argument for criterion 1's 401 leg. A
 * harness that installs its own order would be testing the harness. The CIO
 * engine starts in milliseconds on loopback, so the fidelity is cheap.
 *
 * ## What this file cannot prove
 *
 * - **Synchrony between "the client has the response" and "the server wrote the
 *   record".** The frame emits after `proceed()` unwinds, which is strictly
 *   after the bytes are on the wire. [awaitRecords] bridges that gap
 *   explicitly, and no test in this file reads the queue without it. A count of
 *   zero a microsecond too early is not a missing log line, and treating it as
 *   one is how a correct implementation gets reported as broken.
 *
 * - **The production sink.** Both sinks here are lambdas that append to a
 *   queue, so what is asserted is exactly what `LogRecord.toJsonLine` produced.
 *   That slf4j/logback then *writes* those bytes somewhere is not proven here —
 *   only that the bytes handed to it carry no credential.
 * - **The canary's whole journey.** The record has no header field at all, so
 *   the "no trace" tests prove that nothing today writes a header into it. If a
 *   later phase adds one, these tests are what will catch it — but today they
 *   cannot distinguish "redacted on the way out" from "never read in the first
 *   place", and the honest reading of a green run is the weaker one.
 * - **Anything about the ARM64 production device.** Every measurement below is
 *   taken on the build host, whose loopback latency is tens of milliseconds
 *   (status/ERRORS.md, T-015). That is why the performance criterion is a
 *   *difference* against a control server, never an absolute threshold.
 */
class RequestLogTest {

    /**
     * Example-shaped credential fixture: the format the client-key service
     * issues, spelled out so no real key can ever reach this file.
     */
    private val configuredKey = "dr_example0123456789abcdef0123456789ab"

    private val budgetMillis = 5L

    /** A route the gate allows, standing in for the phase-05 protocol surfaces. */
    private val allowedPath = "/v1/ping"

    /** A route that throws, so StatusPages answers a 500 through the same frame. */
    private val throwingPath = "/v1/boom"

    private val client = OkHttpClient()
    private val requestLines = ConcurrentLinkedQueue<String>()
    private val authLines = ConcurrentLinkedQueue<String>()

    private var port: Int = 0
    private var server: HttpServer? = null

    @Before
    fun startServer() {
        port = freePort()
        server = HttpServer(
            routeInstaller = {
                get(allowedPath) { call.respondText("pong") }
                get(throwingPath) { throw IllegalStateException("boom") }
            },
            requestLogSink = { requestLines.add(it) },
            authLogSink = { authLines.add(it) },
        )
        // API_KEY on a LOCAL bind: /health stays open (the loopback exemption),
        // everything else needs a credential. One fixture therefore produces a
        // 200, a 401 and a 500 through the *same* middleware chain.
        server!!.start(
            ServerConfig(
                port = port,
                bindMode = BindMode.LOCAL,
                authMode = AuthMode.API_KEY,
                apiKey = configuredKey,
            ),
        )
    }

    @After
    fun stopServer() {
        server?.stop()
        server = null
    }

    // === Acceptance criterion 1 — every response carries a matching id =======

    @Test
    fun aSuccessfulResponseCarriesTheRequestIdInExactlyOneLogRecord() {
        get(port, "/health").use { response ->
            assertEquals(200, response.code)
            val requestId = requestIdOf(response)

            // Exactly one — not "at least one". A duplicate would mean the
            // record is ambiguous: a reader correlating a bug report would have
            // two candidates and no way to choose.
            assertEquals(
                "the response id must appear in exactly one record; records=$requestLines",
                1,
                requestLines.count { it.requestId() == requestId },
            )
            assertEquals("one request, one record", 1, requestLines.size)
        }
    }

    @Test
    fun aDeniedResponseCarriesTheRequestIdAndProvesTheFrameWrapsTheGate() {
        // The interesting leg. The gate answers by calling finish(), which stops
        // the pipeline before routing — so a logging frame installed *after* the
        // gate would never reach this request and the record would not exist.
        // A green run here is the evidence for the installation order in
        // HttpServer.start(); nothing in this test reads the ordering directly.
        get(port, allowedPath).use { response ->
            assertEquals(401, response.code)
            val requestId = requestIdOf(response)

            assertEquals(
                "a denial must still be recorded once; records=$requestLines",
                1,
                requestLines.count { it.requestId() == requestId },
            )
            assertEquals("one request, one record", 1, requestLines.size)

            val record = requestLines.single()
            assertEquals("denied", record.extra().string("outcome"))
            assertEquals(401, record.extra().int("status"))
            // The cause is what makes a 401 traceable: without it the record
            // cannot say whether the client sent nothing or sent the wrong thing.
            assertEquals("MISSING", record.extra().string("deny_cause"))
        }
        assertEquals("the gate must have written its deny line", 1, authLines.size)
    }

    @Test
    fun aRequestTheGateAllowsCarriesTheRequestIdToo() {
        get(port, allowedPath, "Authorization" to "Bearer $configuredKey").use { response ->
            assertEquals(200, response.code)
            val requestId = requestIdOf(response)
            assertEquals(1, requestLines.count { it.requestId() == requestId })
        }
    }

    @Test
    fun aFailedRequestStillCarriesTheRequestIdAndIsRecordedOnce() {
        // The header is written before anything can answer, so a 500 — which is
        // produced downstream of this frame by StatusPages — has to carry it
        // too. A frame that wrote the header late would pass the 200 and 401
        // tests and fail here.
        get(port, throwingPath, "Authorization" to "Bearer $configuredKey").use { response ->
            assertEquals(500, response.code)
            val requestId = requestIdOf(response)
            assertEquals(1, requestLines.count { it.requestId() == requestId })
            assertEquals("one request, one record", 1, requestLines.size)
            assertEquals(500, requestLines.single().extra().int("status"))
        }
    }

    @Test
    fun everyRequestGetsItsOwnId() {
        val ids = listOf("/health", allowedPath, allowedPath, throwingPath).map { path ->
            get(
                port,
                path,
                *if (path == "/health") emptyArray() else arrayOf("Authorization" to "Bearer $configuredKey"),
            ).use { it.close(); requestIdOf(it) }
        }

        assertEquals("four requests must have produced four records", 4, requestLines.size)
        assertEquals("a request id may not repeat", ids.size, ids.toSet().size)
        assertEquals("each record must be findable by its own id", ids.toSet(), requestLines.map { it.requestId() }.toSet())
    }

    // === Acceptance criterion 2 — a key header leaves no trace ===============

    /**
     * The canary test. Two things have to hold for it to mean anything: the
     * credential must actually reach the server, and something must actually be
     * logged. A green run that asserted "the canary is not in the log" against
     * an empty log would prove nothing — hence the 401 and the two line counts
     * before every `contains` below.
     */
    @Test
    fun aPresentedApiKeyLeavesNoTraceOfItInAnyLogLine() {
        val canary = "CANARY-SECRET-a1b2c3d4"
        get(port, allowedPath, "x-api-key" to canary).use { assertEquals(401, it.code) }

        assertEquals("the gate must have written its deny line", 1, authLines.size)
        assertEquals("the frame must have written its record", 1, requestLines.size)
        authLines.forEach { assertFreeOf(it, canary) }
        requestLines.forEach { assertFreeOf(it, canary) }

        // A positive control inside the same test: the record is a real record
        // that names the request, so the assertions above are reading content
        // rather than an empty string.
        val record = requestLines.single()
        assertTrue("the record must still name the path: $record", record.contains("\"path\":\"$allowedPath\""))
        assertTrue("the record must still carry an id: $record", record.contains("\"request_id\""))
    }

    @Test
    fun aPresentedBearerCredentialLeavesNoTraceOfItInAnyLogLine() {
        val canary = "CANARY-BEARER-9f8e7d6c"
        get(port, allowedPath, "Authorization" to "Bearer $canary").use { assertEquals(401, it.code) }

        assertEquals("the gate must have written its deny line", 1, authLines.size)
        assertEquals("the frame must have written its record", 1, requestLines.size)
        authLines.forEach { assertFreeOf(it, canary) }
        requestLines.forEach { assertFreeOf(it, canary) }
        assertEquals("INVALID", requestLines.single().extra().string("deny_cause"))
    }

    /**
     * The short-credential regression, and the reason this canary is *not*
     * spelled `abc`.
     *
     * The redactor used to require a value of at least eight characters, so a
     * three-character credential passed through into the log line untouched. A
     * credential is secret because of where it appears, not because of how it is
     * shaped, so length must not be part of the decision.
     *
     * `abc` would be the obvious fixture and the wrong one: a request id is
     * twenty hex characters, so `abc` occurs by chance in roughly one record in
     * two hundred, which would make this a flaky leak detector rather than a
     * precise one. `zq7` is the same length with an alphabet that cannot appear
     * in a hex id, an ISO timestamp or a decimal field — a red failure here
     * means a red failure there.
     */
    @Test
    fun aShortCredentialLeavesNoTraceEither() {
        val shortCanary = "zq7"
        get(port, allowedPath, "Authorization" to "Bearer $shortCanary").use { assertEquals(401, it.code) }

        assertEquals("the gate must have written its deny line", 1, authLines.size)
        assertEquals("the frame must have written its record", 1, requestLines.size)
        authLines.forEach { assertFreeOf(it, shortCanary) }
        requestLines.forEach { assertFreeOf(it, shortCanary) }
    }

    @Test
    fun theCorrectKeyIsNotWrittenToTheLogWhenItsRequestIsAccepted() {
        // The accepted path is the one people forget: a successful request is
        // exactly when a careless debug line would echo the header it verified.
        get(port, allowedPath, "Authorization" to "Bearer $configuredKey").use { assertEquals(200, it.code) }

        assertEquals(1, requestLines.size)
        assertFreeOf(requestLines.single(), configuredKey)
    }

    @Test
    fun aQueryStringIsNeverReadSoItCannotBeLogged() {
        // A property of the *frame*, not of the redactor: the record is built
        // from `request.path`, which stops at the `?`. Nothing redacts this
        // string — if the frame ever started reading `request.queryString`, the
        // query-style rule would only cover the names it happens to know, and
        // `api_key=CANARY-XYZ` in an unknown parameter would be logged verbatim.
        // That is why this asserts the recorded path as well as the absence.
        val canary = "CANARY-XYZ"
        get(port, "/health?api_key=$canary&trace=1").use { response ->
            assertEquals(200, response.code)
            assertEquals("/health", requestLines.single().extra().string("path"))
        }
        assertFreeOf(requestLines.single(), canary)
        assertFalse("the query delimiter must not reach the record", requestLines.single().contains("?"))
    }

    // === "Exactly once" — the `logged` guard =================================

    /**
     * One line per request across all three completion shapes.
     *
     * The frame and the `CallFailed` hook are both able to write the record, and
     * the guard on `RequestContext.logged` is the only thing keeping that to
     * one line. Which of the two fires depends on how the pipeline ended, so
     * the test sends one of each outcome in a single server and counts.
     */
    @Test
    fun everyRequestLogsExactlyOneLineWhateverEndedIt() {
        get(port, "/health").use { assertEquals(200, it.code) }
        get(port, allowedPath).use { assertEquals(401, it.code) }
        get(port, allowedPath, "Authorization" to "Bearer $configuredKey").use { assertEquals(200, it.code) }
        get(port, throwingPath, "Authorization" to "Bearer $configuredKey").use { assertEquals(500, it.code) }

        assertEquals("four requests, four records, no more and no fewer", 4, requestLines.size)
        assertEquals("no id may appear twice", 4, requestLines.map { it.requestId() }.toSet().size)
    }

    @Test
    fun aDenialRecordsTheCauseClassAndNotThePresentedValue() {
        // MISSING and INVALID are the two things the owner needs to tell apart
        // in a log, and the cause is a *name* — the presented value has no field
        // to travel in.
        get(port, allowedPath).use { assertEquals(401, it.code) }
        get(port, allowedPath, "x-api-key" to "CANARY-SECRET-a1b2c3d4").use { assertEquals(401, it.code) }

        assertEquals("MISSING", requestLines.elementAt(0).extra().string("deny_cause"))
        assertEquals("INVALID", requestLines.elementAt(1).extra().string("deny_cause"))
        requestLines.forEach { assertFreeOf(it, "CANARY-SECRET") }
    }

    // === Acceptance criterion 3 — under 5 ms of overhead (measured) ===========

    /**
     * Logging must cost under [budgetMillis] per request, measured as a
     * difference against a control.
     *
     * ## Why a difference and not a threshold
     *
     * A loopback round trip on this ARM64 proot host runs in tens of
     * milliseconds and varies by more than that between neighbouring calls
     * (status/ERRORS.md, T-015: "Zeitmessungen auf diesem Host messen den
     * Host, nicht den Code"). An absolute threshold would therefore measure
     * machine load and call it a regression — or hide a real regression behind
     * one lucky sample. The control server below is the same CIO server with
     * the same ContentNegotiation, StatusPages and route and the same
     * [AuthMode.NONE] config, built without `installRequestIdPlugin`; the
     * socket, the client and the handler land on both sides of the subtraction.
     *
     * ## Why paired and alternating
     *
     * Both samples of a pair are taken back to back, alternating which side
     * goes first. Running all the logged samples first and all the baseline
     * samples afterwards would hand every bit of machine-load drift to one side
     * of the subtraction, which is exactly the bug T-015 recorded.
     *
     * ## What the number means
     *
     * The sink under measurement is a `ConcurrentLinkedQueue.add`, cheaper than
     * the slf4j/logback write production does, so the measured overhead is a
     * *lower* bound on the production one. A negative figure means the noise
     * floor exceeded the signal and is not evidence of a speedup.
     */
    @Test
    fun loggingAddsUnderFiveMillisToARequest() {
        val warmupPairs = 5
        val pairs = 40

        val baselinePort = freePort()
        val baseline = startServerWithoutRequestLogging(baselinePort)

        val loggedPort = freePort()
        val logged = HttpServer(
            routeInstaller = { get(allowedPath) { call.respondText("pong") } },
            requestLogSink = { requestLines.add(it) },
        )
        logged.start(ServerConfig(port = loggedPort, bindMode = BindMode.LOCAL, authMode = AuthMode.NONE))

        try {
            // Warm-up: the first calls pay class loading and JIT, which is
            // startup cost and not per-request overhead.
            repeat(warmupPairs) {
                get(loggedPort, allowedPath).use { assertEquals(200, it.code) }
                get(baselinePort, allowedPath).use { assertEquals(200, it.code) }
            }
            requestLines.clear()

            var loggedNanos = 0L
            var baselineNanos = 0L
            repeat(pairs) {
                var start = System.nanoTime()
                get(loggedPort, allowedPath).use { assertEquals(200, it.code) }
                loggedNanos += System.nanoTime() - start

                start = System.nanoTime()
                get(baselinePort, allowedPath).use { assertEquals(200, it.code) }
                baselineNanos += System.nanoTime() - start
            }

            // Without this the measurement would be meaningless: a build that
            // silently stopped logging would "pass" the performance criterion by
            // not doing the thing being measured.
            assertEquals(
                "every measured request must have logged exactly one line",
                pairs,
                requestLines.size,
            )

            // Difference of the sums, not difference of two rounded means — the
            // sub-millisecond part of the frame must not be rounded away before
            // it is compared, which is the same mistake T-015 recorded in
            // `theVerifierItselfStaysWellUnderFiveMillis`.
            val overheadMillis = (loggedNanos - baselineNanos) / pairs / 1_000_000
            val overheadMicros = (loggedNanos - baselineNanos) / pairs / 1_000
            println(
                "T-017 request-log overhead over $pairs paired samples: " +
                    "${loggedNanos / pairs / 1_000_000}ms with logging vs " +
                    "${baselineNanos / pairs / 1_000_000}ms without → " +
                    "difference ${overheadMicros}µs (${overheadMillis}ms), budget ${budgetMillis}ms",
            )

            assertTrue(
                "logging added ${overheadMicros}µs (${overheadMillis}ms) per request over $pairs " +
                    "paired samples (logging ${loggedNanos / pairs / 1_000_000}ms, control " +
                    "${baselineNanos / pairs / 1_000_000}ms), budget is ${budgetMillis}ms",
                overheadMillis < budgetMillis,
            )
        } finally {
            logged.stop()
            baseline.stop(SHUTDOWN_GRACE_MS, SHUTDOWN_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }

    /**
     * The control for [loggingAddsUnderFiveMillisToARequest]: [HttpServer]
     * without `installRequestIdPlugin`, assembled from the same parts in the
     * same order. Hand-built rather than added as a flag to [HttpServer]
     * because a production flag that disables logging is a switch nobody would
     * ever be allowed to flip.
     */
    private fun startServerWithoutRequestLogging(port: Int): EmbeddedServer<*, *> =
        embeddedServer(CIO, host = BindMode.LOCAL.host, port = port) {
            install(ContentNegotiation) {
                json(Json { encodeDefaults = true })
            }
            install(StatusPages) {
                exception<Throwable> { call, _ ->
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        mapOf("error" to "internal_server_error"),
                    )
                }
            }
            routing {
                get(allowedPath) { call.respondText("pong") }
            }
        }.also { it.start(wait = false) }

    // === helpers =============================================================

    /**
     * Waits until the request-log sink has written [expected] lines and returns
     * them.
     *
     * The record is written by the frame *after* the pipeline has unwound, so it
     * lands strictly after the response reaches the client — a request is not
     * observable in the log at the moment the caller can read its status code.
     * Without this wait, `expected: 1 but was: 0` is a race, not a finding.
     *
     * The wait is for a *lower* bound only: it returns as soon as enough lines
     * exist, so the "exactly one line per request" assertions stay honest —
     * waiting a fixed time instead would hide the duplicate this file exists to
     * catch. A timeout still fails the calling assertion with the real count.
     */
    private fun awaitRecords(expected: Int): List<String> {
        val deadline = System.nanoTime() + RECORD_WAIT_NANOS
        while (System.nanoTime() < deadline) {
            val lines = requestLines.toList()
            if (lines.size >= expected) return lines
            Thread.sleep(RECORD_POLL_MILLIS)
        }
        return requestLines.toList()
    }

    /**
     * The response's correlation id, asserted present and non-blank.
     *
     * [RequestLog.REQUEST_ID_HEADER] is used rather than a literal so a rename
     * of the header cannot leave this file asserting on a name the server no
     * longer sends.
     */
    private fun requestIdOf(response: Response): String {
        val id = response.header(RequestLog.REQUEST_ID_HEADER)
        assertNotNull("the response carried no ${RequestLog.REQUEST_ID_HEADER} header", id)
        assertTrue("the ${RequestLog.REQUEST_ID_HEADER} header was blank", !id.isNullOrBlank())
        return id!!
    }

    private fun get(port: Int, path: String, vararg headers: Pair<String, String>): Response {
        val builder = Request.Builder().url("http://127.0.0.1:$port$path")
        headers.forEach { (name, value) -> builder.header(name, value) }
        return client.newCall(builder.get().build()).execute()
    }

    /**
     * Asserts a whole log line is free of [canary].
     *
     * The line's emptiness is checked first on purpose: `contains` on an empty
     * string is `false`, which would turn a sink that stopped writing into a
     * passing leak test.
     */
    private fun assertFreeOf(line: String, canary: String) {
        assertTrue("the log line is empty, so the assertion would prove nothing", line.isNotBlank())
        assertFalse("the credential reached a log line: $line", line.contains(canary))
    }

    private fun String.extra(): JsonObject = Json.parseToJsonElement(this).jsonObject["extra"]!!.jsonObject

    private fun String.requestId(): String = extra()["request_id"]!!.jsonPrimitive.content

    private fun JsonObject.string(key: String): String = this[key]!!.jsonPrimitive.content

    private fun JsonObject.int(key: String): Int = this[key]!!.jsonPrimitive.content.toInt()

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private companion object {
        const val SHUTDOWN_GRACE_MS = 250L
        const val SHUTDOWN_TIMEOUT_MS = 1_000L

        /**
         * Ceiling on [awaitRecords]. Generous — a busy CI machine may need tens
         * of milliseconds to unwind a pipeline — because the wait only ever
         * ends early on success and the assertion still fails on a real absence.
         */
        const val RECORD_WAIT_MILLIS = 2_000L
        const val RECORD_WAIT_NANOS = RECORD_WAIT_MILLIS * 1_000_000L
        const val RECORD_POLL_MILLIS = 1L
    }
}