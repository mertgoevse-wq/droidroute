package com.droidroute.server

import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * T-015 verification, in two workstreams.
 *
 * The [AuthGateDecideTests] section is the pure-JVM half: the whole decision
 * matrix without a socket, so it runs on this ARM64 host (D-010).
 *
 * The [AuthGateHttpTests] section drives a real [HttpServer] over localhost —
 * the criteria are about what a client actually receives, so a mocked
 * pipeline would test the mock.
 */
class AuthGateTest {

    // === Part 1 — the decision matrix, pure JVM ================================

    class AuthGateDecideTests {

        private val key = "dr_0123456789abcdef0123456789abcdef"

        private fun gate(
            authMode: AuthMode,
            bindMode: BindMode = BindMode.LOCAL,
            apiKey: String? = key,
        ) = AuthGate(ServerConfig(bindMode = bindMode, authMode = authMode, apiKey = apiKey))

        // --- Acceptance criterion 1: no key / wrong key → 401 in the right dialect

        @Test
        fun apiKeyModeDeniesAMissingKey() {
            val decision = gate(AuthMode.API_KEY).decide("/v1/chat/completions", authorization = null, xApiKey = null)
            assertTrue(decision is AuthGate.Decision.Deny)
            assertEquals(AuthGate.Cause.MISSING, (decision as AuthGate.Decision.Deny).cause)
        }

        @Test
        fun apiKeyModeDeniesAWrongBearerKey() {
            val decision = gate(AuthMode.API_KEY).decide("/v1/chat/completions", "Bearer dr_wrong", null)
            assertTrue(decision is AuthGate.Decision.Deny)
            assertEquals(AuthGate.Cause.INVALID, (decision as AuthGate.Decision.Deny).cause)
        }

        @Test
        fun apiKeyModeDeniesAWrongXApiKey() {
            val decision = gate(AuthMode.API_KEY).decide("/v1/chat/completions", null, "dr_wrong")
            assertTrue(decision is AuthGate.Decision.Deny)
        }

        @Test
        fun apiKeyModeAcceptsTheCorrectBearerKey() {
            assertEquals(AuthGate.Decision.Allow, gate(AuthMode.API_KEY).decide("/v1/chat/completions", "Bearer $key", null))
        }

        @Test
        fun apiKeyModeAcceptsTheCorrectXApiKey() {
            assertEquals(AuthGate.Decision.Allow, gate(AuthMode.API_KEY).decide("/v1/chat/completions", null, key))
        }

        @Test
        fun apiKeyModeRejectsABearerTokenWithTheWrongScheme() {
            // `Basic ...` is an attempt, not an absence — invalid, not missing.
            val decision = gate(AuthMode.API_KEY).decide("/v1/chat/completions", "Basic dXNlcjpwYXNz", null)
            assertEquals(AuthGate.Cause.INVALID, (decision as AuthGate.Decision.Deny).cause)
        }

        @Test
        fun anApiKeyConfigWithoutAStoredKeyDeniesEverything() {
            // Unreachable through ServerController (T-014 refuses it) but the
            // gate must fail closed if a server is ever constructed directly.
            val decision = gate(AuthMode.API_KEY, apiKey = null).decide("/v1/models", "Bearer $key", null)
            assertTrue(decision is AuthGate.Decision.Deny)
        }

        @Test
        fun noneModeAllowsEverythingOnEveryPath() {
            val g = gate(AuthMode.NONE)
            for (path in listOf("/health", "/v1/models", "/v1/messages", "/v1beta/models")) {
                assertEquals("path $path", AuthGate.Decision.Allow, g.decide(path, null, null))
            }
        }

        @Test
        fun oauthWithoutAnIssuerDeniesEverything() {
            // Fail-closed: BearerValidator.NONE accepts nothing.
            val g = AuthGate(ServerConfig(authMode = AuthMode.OAUTH, apiKey = key))
            assertTrue(g.decide("/v1/messages", "Bearer anything", null) is AuthGate.Decision.Deny)
            assertTrue(g.decide("/v1/messages", null, null) is AuthGate.Decision.Deny)
        }

        @Test
        fun oauthAcceptsATokenTheValidatorAccepts() {
            val g = AuthGate(
                ServerConfig(authMode = AuthMode.OAUTH, apiKey = key),
                bearerValidator = { token -> token == "valid-token" },
            )
            assertEquals(AuthGate.Decision.Allow, g.decide("/v1/messages", "Bearer valid-token", null))
            assertTrue(g.decide("/v1/messages", "Bearer other", null) is AuthGate.Decision.Deny)
        }

        // --- Exemptions: /health only in local mode, nothing at all otherwise

        @Test
        fun healthIsExemptOnlyInLocalMode() {
            assertEquals(AuthGate.Decision.Allow, gate(AuthMode.API_KEY).decide("/health", null, null))
        }

        @Test
        fun healthIsNotExemptOnLanOrExternal() {
            for (bindMode in listOf(BindMode.LAN, BindMode.EXTERNAL)) {
                val decision = gate(AuthMode.API_KEY, bindMode = bindMode).decide("/health", null, null)
                assertTrue("$bindMode must not exempt /health", decision is AuthGate.Decision.Deny)
            }
        }

        @Test
        fun nothingElseIsExemptEvenInLocalMode() {
            val g = gate(AuthMode.API_KEY)
            for (path in listOf("/health/", "/healthz", "/v1/health", "/Health", "//health")) {
                assertTrue("path $path must not be exempt", g.decide(path, null, null) is AuthGate.Decision.Deny)
            }
        }

        // --- Surface detection from the path

        @Test
        fun surfacesAreDetectedFromThePath() {
            assertEquals(ApiSurface.OPENAI, surfaceFor("/v1/chat/completions"))
            assertEquals(ApiSurface.OPENAI, surfaceFor("/v1/models"))
            assertEquals(ApiSurface.ANTHROPIC, surfaceFor("/v1/messages"))
            assertEquals(ApiSurface.ANTHROPIC, surfaceFor("/v1/messages/count_tokens"))
            assertEquals(ApiSurface.GEMINI, surfaceFor("/v1beta/models"))
            assertEquals(ApiSurface.GEMINI, surfaceFor("/v1beta/models/gemini-2.0:generateContent"))
            assertEquals(ApiSurface.NATIVE, surfaceFor("/health"))
            assertEquals(ApiSurface.NATIVE, surfaceFor("/v1/usage"))
        }

        // --- 401 bodies, pinned per surface

        @Test
        fun openAiDenialsSpeakTheOpenAiErrorShape() {
            val body = unauthorizedBody(ApiSurface.OPENAI, AuthGate.Cause.INVALID) as OpenAiAuthErrorBody
            assertEquals("authentication_error", body.error.type)
            assertEquals("invalid_api_key", body.error.code)
            assertTrue(body.error.message.isNotBlank())
        }

        @Test
        fun anthropicDenialsSpeakTheAnthropicErrorShape() {
            val body = unauthorizedBody(ApiSurface.ANTHROPIC, AuthGate.Cause.MISSING) as AnthropicAuthErrorBody
            assertEquals("error", body.type)
            assertEquals("authentication_error", body.error.type)
        }

        @Test
        fun geminiDenialsSpeakTheGeminiErrorShape() {
            val body = unauthorizedBody(ApiSurface.GEMINI, AuthGate.Cause.INVALID) as GeminiAuthErrorBody
            assertEquals(401, body.error.code)
            assertEquals("PERMISSION_DENIED", body.error.status)
        }

        @Test
        fun nativeDenialsUseTheGenericShape() {
            val body = unauthorizedBody(ApiSurface.NATIVE, AuthGate.Cause.MISSING) as NativeAuthErrorBody
            assertEquals("unauthorized", body.error)
        }

        // --- Acceptance criterion 3: no key material anywhere

        @Test
        fun noDenialCarriesAnyPartOfThePresentedKey() {
            val presented = "dr_SECRET_CANARY_0123456789abcdef"
            for (surface in ApiSurface.entries) {
                for (cause in AuthGate.Cause.entries) {
                    val rendered = unauthorizedBody(surface, cause).toString()
                    assertFalse(
                        "surface=$surface cause=$cause leaked the key: $rendered",
                        rendered.contains(presented),
                    )
                    assertFalse(rendered.contains("SECRET_CANARY"))
                }
            }
        }

        @Test
        fun aDeniedDecisionCarriesNoRequestContent() {
            val decision = gate(AuthMode.API_KEY).decide("/v1/messages", "Bearer dr_SECRET_CANARY_x", null)
            decision as AuthGate.Decision.Deny
            val rendered = decision.toString()
            assertFalse(rendered.contains("SECRET_CANARY"))
        }
    }

    // === Part 2 — the gate in front of a real server ===========================

    class AuthGateHttpTests {

        /**
         * The acceptance criterion's budget: 5 ms of overhead for a correct key.
         * Kept as a named constant so the two timing tests cannot drift apart and
         * so a reader does not have to count zeros.
         */
        private val budgetMillis = 5L

        private val key = "dr_0123456789abcdef0123456789abcdef"
        private var port: Int = 0
        private var server: HttpServer? = null
        private lateinit var handlerRan: AtomicBoolean
        private lateinit var authLogLines: ConcurrentLinkedQueue<String>

        @Before
        fun startServer() {
            port = ServerSocket(0).use { it.localPort }
            handlerRan = AtomicBoolean(false)
            authLogLines = ConcurrentLinkedQueue()
            server = HttpServer(
                routeInstaller = {
                    // A marker route standing in for the protocol surfaces of
                    // phase 05: the gate must run ahead of it, and it must not
                    // run at all when the gate denies.
                    get("/v1/models") {
                        handlerRan.set(true)
                        call.respondText("""{"models":[]}""")
                    }
                },
                authLogSink = { authLogLines.add(it) },
            )
            server!!.start(config())
        }

        @After
        fun stopServer() {
            server?.stop()
            server = null
        }

        private fun config() = ServerConfig(
            port = port,
            bindMode = BindMode.LOCAL,
            authMode = AuthMode.API_KEY,
            apiKey = key,
        )

        private fun get(path: String, vararg headers: Pair<String, String>) = get(port, path, *headers)

        private fun get(port: Int, path: String, vararg headers: Pair<String, String>) =
            client().newCall(request(port, path, headers = headers).get().build()).execute()

        private fun post(path: String, body: String, vararg headers: Pair<String, String>) =
            client().newCall(
                request(port, path, headers = headers)
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build(),
            ).execute()

        private fun request(port: Int, path: String, headers: Array<out Pair<String, String>>): Request.Builder {
            val builder = Request.Builder().url("http://127.0.0.1:$port$path")
            headers.forEach { (name, value) -> builder.header(name, value) }
            return builder
        }

        private fun client() = OkHttpClient()

        // --- the gate answers before any route handler runs

        @Test
        fun aRequestWithoutAKeyIsDeniedAndTheHandlerNeverRuns() {
            get("/v1/models").use { response ->
                assertEquals(401, response.code)
            }
            assertFalse("a denied request must never reach a route handler", handlerRan.get())
        }

        @Test
        fun aRequestWithTheCorrectKeyReachesTheHandler() {
            get("/v1/models", "Authorization" to "Bearer $key").use { response ->
                assertEquals(200, response.code)
                assertTrue(response.body?.string().orEmpty().contains("models"))
            }
            assertTrue(handlerRan.get())
        }

        @Test
        fun xApiKeyIsAcceptedOnTheSameRoute() {
            get("/v1/models", "x-api-key" to key).use { response ->
                assertEquals(200, response.code)
            }
        }

        @Test
        fun healthStaysOpenOnALocalBindWithoutAKey() {
            get("/health").use { response ->
                assertEquals(200, response.code)
            }
        }

        // --- Acceptance criterion 1: the 401 is in the correct dialect

        @Test
        fun anOpenAiSurfaceDenialSpeaksOpenAi() {
            post("/v1/chat/completions", "{}").use { response ->
                assertEquals(401, response.code)
                val body = Json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                val error = body["error"]!!.jsonObject
                assertEquals("authentication_error", error["type"]!!.jsonPrimitive.content)
                assertEquals("invalid_api_key", error["code"]!!.jsonPrimitive.content)
            }
        }

        @Test
        fun anAnthropicSurfaceDenialSpeaksAnthropic() {
            post("/v1/messages", "{}").use { response ->
                assertEquals(401, response.code)
                val body = Json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                assertEquals("error", body["type"]!!.jsonPrimitive.content)
                assertEquals("authentication_error", body["error"]!!.jsonObject["type"]!!.jsonPrimitive.content)
            }
        }

        @Test
        fun aGeminiSurfaceDenialSpeaksGemini() {
            get("/v1beta/models").use { response ->
                assertEquals(401, response.code)
                val body = Json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                val error = body["error"]!!.jsonObject
                assertEquals(401, error["code"]!!.jsonPrimitive.content.toInt())
                assertEquals("PERMISSION_DENIED", error["status"]!!.jsonPrimitive.content)
            }
        }

        @Test
        fun theWwwAuthenticateChallengeIsPresent() {
            get("/v1/models").use { response ->
                assertEquals("Bearer", response.header("WWW-Authenticate"))
            }
        }

        @Test
        fun anAnthropicVersionHeaderIsEchoed() {
            post("/v1/messages", "{}", "anthropic-version" to "2023-06-01").use { response ->
                assertEquals(401, response.code)
                assertEquals("2023-06-01", response.header("anthropic-version"))
            }
        }

        // --- Acceptance criterion 2: a correct key costs < 5 ms overhead

        @Test
        fun aCorrectKeyIsVerifiedWithinFiveMillisOverhead() {
            // The criterion is about the *gate's* overhead, so this measures the
            // gate and not the host: the same request is timed against a server
            // with the gate installed and against an identical server in NONE
            // mode where the gate is not installed at all. The difference is
            // what the gate costs; the loopback socket, the OkHttp client and
            // the handler cancel out.
            //
            // Timing the gated request alone would measure this machine — a
            // loopback round trip on a phone-sized ARM64 box under proot runs
            // tens of milliseconds and has nothing to do with authentication.
            //
            // The two are measured **paired and alternating**, not in two
            // separate blocks. A single loopback request on this host varies by
            // tens of milliseconds between neighbouring calls; running all the
            // gated samples first and all the ungated ones afterwards lets any
            // drift in machine load land entirely on one side of the
            // subtraction. Interleaving each pair puts the drift in both.
            val openPort = ServerSocket(0).use { it.localPort }
            val openServer = HttpServer(routeInstaller = {
                get("/v1/models") {
                    handlerRan.set(true)
                    call.respondText("""{"models":[]}""")
                }
            })
            openServer.start(ServerConfig(port = openPort, bindMode = BindMode.LOCAL, authMode = AuthMode.NONE))

            try {
                // Warm-up both servers: the first calls pay class-loading and
                // JIT, which is startup cost, not per-request overhead.
                repeat(5) {
                    get(port, "/v1/models", "Authorization" to "Bearer $key").use { assertEquals(200, it.code) }
                    get(openPort, "/v1/models").use { assertEquals(200, it.code) }
                }

                val pairs = 40
                var gatedNanos = 0L
                var ungatedNanos = 0L
                repeat(pairs) {
                    var start = System.nanoTime()
                    get(port, "/v1/models", "Authorization" to "Bearer $key").use { assertEquals(200, it.code) }
                    gatedNanos += System.nanoTime() - start

                    start = System.nanoTime()
                    get(openPort, "/v1/models").use { assertEquals(200, it.code) }
                    ungatedNanos += System.nanoTime() - start
                }
                assertTrue("handler must have run", handlerRan.get())

                // The difference of the two sums — not the difference of two
                // rounded means, so the sub-millisecond part of the gate is not
                // rounded away before it is compared.
                val overheadMillis = (gatedNanos - ungatedNanos) / pairs / 1_000_000
                assertTrue(
                    "gate added ${overheadMillis}ms per request over $pairs paired samples " +
                        "(gated ${gatedNanos / pairs / 1_000_000}ms, " +
                        "ungated baseline ${ungatedNanos / pairs / 1_000_000}ms), " +
                        "budget is ${budgetMillis}ms",
                    overheadMillis < budgetMillis,
                )
            } finally {
                openServer.stop()
            }
        }

        @Test
        fun theVerifierItselfStaysWellUnderFiveMillis() {
            // Direct measurement of the criterion: verify() alone, after warm-up.
            //
            // The criterion is 5 ms of *overhead per call*, so the elapsed
            // nanoseconds are divided by the iteration count **and** by 1_000 to
            // get microseconds per call. Dividing by the iteration count alone
            // yields the total in microseconds — a number a thousand times too
            // large, which reads as a 100x budget overrun when nothing is wrong.
            val iterations = 1_000
            repeat(iterations) { ApiKeyVerifier.verify(key, key) } // warm up the JIT

            val start = System.nanoTime()
            repeat(iterations) { ApiKeyVerifier.verify("dr_$it", key) }
            val perCallMicros = (System.nanoTime() - start) / iterations / 1_000

            assertTrue(
                "verify averaged ${perCallMicros}µs per call, budget is ${budgetMillis * 1_000}µs",
                perCallMicros < budgetMillis * 1_000,
            )
        }

        // --- Acceptance criterion 3: nothing of the key is ever visible

        @Test
        fun noResponseOrProbeLineContainsThePresentedKey() {
            val canary = "dr_SECRET_CANARY_0123456789"
            val responses = mutableListOf<String>()

            get("/v1/models").use { responses += it.body?.string().orEmpty() }
            get("/v1/models", "Authorization" to "Bearer $canary").use { responses += it.body?.string().orEmpty() }
            get("/v1/models", "x-api-key" to canary).use { responses += it.body?.string().orEmpty() }
            post("/v1/messages", "{}", "Authorization" to "Bearer $canary").use { responses += it.body?.string().orEmpty() }

            responses.forEachIndexed { index, body ->
                assertFalse("response #$index leaked the key: $body", body.contains("SECRET_CANARY"))
            }
            authLogLines.forEach { line ->
                assertFalse("deny log line leaked the key: $line", line.contains("SECRET_CANARY"))
            }
            assertTrue("expected deny log lines to be produced", authLogLines.isNotEmpty())
        }
    }
}
