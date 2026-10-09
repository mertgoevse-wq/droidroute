package com.droidroute.server

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * The request-time half of the auth floor (docs/05-security.md): one gate in
 * front of every route, reading the one definition of "auth is required" that
 * the start-time floor ([ServerConfig.requireAuth], via [BindPolicy]) also
 * reads. The matrix is **not** restated here — a second `if (authMode == NONE)`
 * would be the first place the two halves could drift apart.
 *
 * What the gate enforces, per mode:
 *
 * | Mode | What a request must carry |
 * |---|---|
 * | [AuthMode.NONE] | nothing — the gate is not installed at all |
 * | [AuthMode.API_KEY] | `Authorization: Bearer <key>` **or** `x-api-key: <key>` |
 * | [AuthMode.OAUTH] | `Authorization: Bearer <token>`, validated by [BearerValidator] |
 *
 * In [AuthMode.OAUTH] the gate is fail-closed by construction: no token
 * issuer exists until the accounts phase lands, so the default validator
 * accepts nothing and every request is denied with a shaped 401. That is the
 * honest answer — the alternative, accepting unverified tokens because the
 * issuer is missing, is the one failure a security gate must never have.
 *
 * Exemptions, exactly as the task states them: `/health` is open **only**
 * on a [BindMode.LOCAL] bind; on any non-local bind nothing is exempt, because
 * a socket reachable from beyond the loopback proves its credential on every
 * route including health.
 *
 * Error responses are shaped for the surface that was called (docs/02-protocols.md
 * error mapping), because a client that speaks Gemini cannot parse an OpenAI
 * error object and reports the gateway as broken instead of as unauthorised.
 *
 * The presented key is never echoed — not in a response body, not in a log
 * line, not in a message. The verifier hashes both sides and compares digests
 * with [MessageDigest.isEqual], which is constant-time for equal-length
 * inputs; because both sides are SHA-256, the inputs always are.
 */
class AuthGate(
    private val config: ServerConfig,
    private val bearerValidator: BearerValidator = BearerValidator.NONE,
    /** Where deny lines go. Injectable so a test can prove what is logged. */
    private val logLine: (String) -> Unit = ::defaultAuthLog,
) {

    /**
     * Decides a request from its path and the two credential headers. Pure —
     * no Ktor types — so the whole matrix runs as a plain JVM test (D-010).
     */
    fun decide(
        path: String,
        authorization: String?,
        xApiKey: String?,
    ): Decision {
        if (!config.requireAuth()) return Decision.Allow

        // The one exemption: liveness on the loopback, where /health is how a
        // local agent discovers the gateway. On any non-local bind this line
        // does not exist — the branch above is what makes that true.
        if (config.bindMode == BindMode.LOCAL && path == HEALTH_PATH) return Decision.Allow

        val surface = surfaceFor(path)

        return when (config.authMode) {
            AuthMode.NONE -> Decision.Allow

            AuthMode.API_KEY -> {
                // A config that reached here with no stored key denies
                // everything: the start-time floor refuses this combination
                // (T-014), so the gate only ever sees it from a directly
                // constructed server — and must fail closed, not open.
                val expected = config.apiKey
                if (expected.isNullOrBlank()) return Decision.Deny(surface, Cause.INVALID)

                when (val presented = presentedKey(authorization, xApiKey)) {
                    // No credential header at all.
                    null -> Decision.Deny(surface, Cause.MISSING)

                    // A header arrived but carries nothing usable — wrong scheme,
                    // blank value. That is an *attempt* with a bad shape, not an
                    // absence, and the two must not collapse into one cause: the
                    // response body tells the client which of its two mistakes to
                    // fix.
                    is Presented.Unusable -> Decision.Deny(surface, Cause.INVALID)

                    is Presented.Value -> if (ApiKeyVerifier.verify(presented.text, expected)) {
                        Decision.Allow
                    } else {
                        Decision.Deny(surface, Cause.INVALID)
                    }
                }
            }

            AuthMode.OAUTH -> {
                val token = bearerToken(authorization)
                if (token != null && bearerValidator.isValid(token)) {
                    Decision.Allow
                } else {
                    // Missing and invalid look identical from the outside: an
                    // attacker probing header shapes learns nothing.
                    Decision.Deny(surface, Cause.INVALID)
                }
            }
        }
    }

    /**
     * The presented API key, from `Authorization: Bearer` first and then
     * `x-api-key` — the order docs/05-security.md lists them in.
     *
     * Returns `null` when neither header is present, [Presented.Unusable] when
     * a header arrived but cannot be a credential (wrong scheme, empty bearer
     * value, blank `x-api-key`), and [Presented.Value] when one did. Keeping
     * the three apart is what lets [Cause.MISSING] mean "you sent nothing".
     */
    private fun presentedKey(authorization: String?, xApiKey: String?): Presented? {
        if (authorization != null) {
            val token = bearerToken(authorization) ?: return Presented.Unusable
            return Presented.Value(token)
        }
        if (xApiKey == null) return null
        return if (xApiKey.isBlank()) Presented.Unusable else Presented.Value(xApiKey)
    }

    /** A credential header that did arrive, and what it yielded. */
    private sealed interface Presented {
        /** A non-blank key, ready to verify. */
        data class Value(val text: String) : Presented

        /** A header was sent but holds nothing that could be a key. */
        data object Unusable : Presented
    }

    private fun bearerToken(authorization: String?): String? {
        if (authorization == null) return null
        if (!authorization.startsWith(BEARER_SCHEME, ignoreCase = true)) return null
        return authorization.substring(BEARER_SCHEME.length).trim().takeIf { it.isNotEmpty() }
    }

    /** The outcome for one request. A sealed type so a caller cannot ignore a denial. */
    sealed interface Decision {
        data object Allow : Decision

        /** [cause] names the failure class, never the presented value. */
        data class Deny(val surface: ApiSurface, val cause: Cause) : Decision
    }

    /** Why a request was denied. Carries no request content by type. */
    enum class Cause {
        /** No credential header at all. */
        MISSING,

        /** A credential was presented and did not verify. */
        INVALID,
    }

    companion object {
        const val HEALTH_PATH = "/health"
        private const val BEARER_SCHEME = "Bearer "

        /**
         * True when [config] needs the gate installed. Read from the same
         * definition [BindPolicy] enforces at start time — this file contains
         * no second opinion about when auth is required.
         */
        fun required(config: ServerConfig): Boolean = config.requireAuth()

        /** The production sink: slf4j at warn level, no request content. */
        internal fun defaultAuthLog(line: String) {
            LoggerFactory.getLogger("droidroute.auth").warn(line)
        }
    }
}

/**
 * Validates an OAuth bearer token. The accounts phase supplies the real
 * implementation against issued tokens; until one is installed the gate runs
 * with [NONE] and denies everything (fail-closed), because a validator that
 * guesses is worse than a validator that refuses.
 */
fun interface BearerValidator {
    fun isValid(token: String): Boolean

    companion object {
        /** Accepts nothing. The default until a token issuer exists. */
        val NONE: BearerValidator = BearerValidator { _ -> false }
    }
}

/**
 * Constant-time API key verification.
 *
 * Both sides are hashed with SHA-256 and the digests are compared with
 * [MessageDigest.isEqual]. Hashing first means the comparison inputs always
 * have the same length, which closes the length leak a raw comparison would
 * have; [MessageDigest.isEqual] itself is constant-time by contract.
 *
 * Two things keep the cost of a *correct* key — the hot path, the one that must
 * add under 5 ms of overhead — off the critical path:
 *
 * 1. The [MessageDigest] instance is held per thread and reset, not looked up
 *    per call. `getInstance` walks the provider list and re-allocates.
 * 2. The expected side is memoised against the configured key. The stored key
 *    is a [ServerConfig] field that changes only when the owner rotates it, so
 *    re-hashing an unchanging string on every request is pure waste. A rotation
 *    cannot leave a stale key accepted: [digestOf] compares the key string
 *    before returning anything, and the entry that matches is the only one it
 *    can return.
 *
 * The memo is a speed device only, not a trust boundary — the comparison below
 * still hashes the *presented* key on every call, and nothing but the presented
 * key is ever taken from the cache.
 */
object ApiKeyVerifier {

    private const val DIGEST_ALGORITHM = "SHA-256"

    /**
     * Bounded so a caller cycling through many distinct keys cannot grow it
     * without limit. A live server has one key; the headroom is for tests and
     * for a future multi-tenant mode.
     */
    private const val EXPECTED_CACHE_SIZE = 32

    private val threadDigest = ThreadLocal.withInitial {
        MessageDigest.getInstance(DIGEST_ALGORITHM)
    }

    /** Configured key → its digest. Synchronised: a server has many request threads. */
    private val expectedCache = object {
        private val keys = ArrayDeque<String>()
        private val digests = ArrayDeque<ByteArray>()

        @Synchronized
        fun digestOf(key: String): ByteArray {
            val index = keys.indexOf(key)
            if (index >= 0) {
                // Move to the end so the key in use stays furthest from eviction.
                val cached = digests.removeAt(index)
                keys.removeAt(index)
                keys.addLast(key)
                digests.addLast(cached)
                return cached
            }
            val fresh = ApiKeyVerifier.digest(key)
            if (keys.size >= EXPECTED_CACHE_SIZE) {
                keys.removeFirst()
                digests.removeFirst()
            }
            keys.addLast(key)
            digests.addLast(fresh)
            return fresh
        }
    }

    fun verify(presented: String, expected: String): Boolean {
        val presentedDigest = digest(presented)
        val expectedDigest = expectedCache.digestOf(expected)
        return MessageDigest.isEqual(presentedDigest, expectedDigest)
    }

    private fun digest(value: String): ByteArray {
        val md = threadDigest.get()
        md.reset()
        return md.digest(value.toByteArray(StandardCharsets.UTF_8))
    }
}

/**
 * Which wire format the caller is speaking, decided from the request path —
 * deterministic and header-independent, because sniffing `User-Agent` would
 * make the error dialect depend on what the client calls itself.
 *
 * `anthropic-version` is deliberately not used for detection: docs/02 says the
 * header is *accepted*, not that it is how the surface is recognised, and the
 * paths already separate the surfaces cleanly.
 */
enum class ApiSurface {
    /** `/v1/chat/completions`, `/v1/models`, `/v1/embeddings`, … */
    OPENAI,

    /** `/v1/messages` and its sub-resources. */
    ANTHROPIC,

    /** The Gemini namespace: every path under the v1beta prefix. */
    GEMINI,

    /** Everything else, including DroidRoute-native helpers. */
    NATIVE,
}

/**
 * Maps a request path to its surface. Kept in one function so adding a surface
 * later touches exactly one place and one test.
 *
 * The DroidRoute-native helpers that live *under* `/v1/` are listed explicitly,
 * because "starts with /v1/" alone would claim them for OpenAI. The list is the
 * one in docs/02-protocols.md "DroidRoute-native"; an unknown `/v1/…` path
 * still resolves to [ApiSurface.OPENAI] on purpose — an unrecognised OpenAI
 * route deserves an OpenAI-shaped 401, while a wrong-shaped error on a route
 * nobody has built yet is a worse failure than the other way round.
 */
fun surfaceFor(path: String): ApiSurface = when {
    path == "/v1/messages" || path.startsWith("/v1/messages/") -> ApiSurface.ANTHROPIC
    path.startsWith("/v1beta") -> ApiSurface.GEMINI
    NATIVE_V1_PATHS.any { path == it || path.startsWith("$it/") } -> ApiSurface.NATIVE
    path.startsWith("/v1/") -> ApiSurface.OPENAI
    else -> ApiSurface.NATIVE
}

/** The native endpoints that sit inside the OpenAI namespace (docs/02-protocols.md). */
private val NATIVE_V1_PATHS = listOf(
    "/v1/usage",
    "/v1/providers",
    "/v1/routing",
    "/v1/search",
)

// --- 401 bodies, one per surface ------------------------------------------------
//
// Shapes follow docs/02-protocols.md ("Error mapping": 401 → authentication_error
// on OpenAI and Anthropic, PERMISSION_DENIED on Gemini). Serializable data
// classes rather than maps so ContentNegotiation serializes them without
// runtime type reflection and a test can pin every field.

@Serializable
data class OpenAiAuthErrorBody(val error: OpenAiAuthError)

@Serializable
data class OpenAiAuthError(
    val message: String,
    val type: String,
    val code: String,
)

@Serializable
data class AnthropicAuthErrorBody(val error: AnthropicAuthError, val type: String)

@Serializable
data class AnthropicAuthError(val type: String, val message: String)

@Serializable
data class GeminiAuthErrorBody(val error: GeminiAuthError)

@Serializable
data class GeminiAuthError(
    val code: Int,
    val message: String,
    val status: String,
)

@Serializable
data class NativeAuthErrorBody(val error: String, val message: String)

/**
 * The 401 body for [surface]. Every message names the *class* of the problem
 * ("missing", "invalid") and no message can ever carry the presented value,
 * because the value is not an input to this function.
 */
fun unauthorizedBody(surface: ApiSurface, cause: AuthGate.Cause): Any = when (surface) {
    ApiSurface.OPENAI -> OpenAiAuthErrorBody(
        OpenAiAuthError(
            message = message(cause),
            type = "authentication_error",
            code = "invalid_api_key",
        ),
    )

    ApiSurface.ANTHROPIC -> AnthropicAuthErrorBody(
        error = AnthropicAuthError(type = "authentication_error", message = message(cause)),
        type = "error",
    )

    ApiSurface.GEMINI -> GeminiAuthErrorBody(
        GeminiAuthError(
            code = 401,
            message = message(cause),
            // docs/02-protocols.md maps 401 to PERMISSION_DENIED on the Gemini surface.
            status = "PERMISSION_DENIED",
        ),
    )

    ApiSurface.NATIVE -> NativeAuthErrorBody(
        error = "unauthorized",
        message = message(cause),
    )
}

private fun message(cause: AuthGate.Cause): String = when (cause) {
    AuthGate.Cause.MISSING -> "Missing API key. Provide it as 'Authorization: Bearer <key>' or 'x-api-key: <key>'."
    AuthGate.Cause.INVALID -> "The API key was rejected. Generate a key in DroidRoute settings and try again."
}

/**
 * Installs the gate on the application, in front of every route.
 *
 * The interceptor sits in the [ApplicationCallPipeline.Plugins] phase and is
 * installed **before** `routing { }` runs, so a denial is answered before any
 * handler executes — the integration test asserts the handler never ran on a
 * 401. After responding the pipeline is finished, which is what stops routing
 * from answering a second time on the same call.
 */
fun Application.installAuthGate(
    config: ServerConfig,
    bearerValidator: BearerValidator = BearerValidator.NONE,
    logLine: (String) -> Unit = AuthGate::defaultAuthLog,
) {
    if (!AuthGate.required(config)) return

    val gate = AuthGate(config, bearerValidator, logLine)

    intercept(ApplicationCallPipeline.Plugins) {
        // Ktor 3: the call arrives through the PipelineContext receiver, not
        // as the lambda parameter.
        val call = this.call
        val path = call.request.path()
        val decision = gate.decide(
            path = path,
            authorization = call.request.header("Authorization"),
            xApiKey = call.request.header("x-api-key"),
        )

        val denial = decision as? AuthGate.Decision.Deny ?: return@intercept

        // T-017: leave the cause where the request-log frame will find it. That
        // frame finishes after this one and cannot see anything else — without
        // this the record would say only "401" and lose the one field that
        // separates "no credential" from "wrong credential".
        //
        // A *name* is passed, never the presented key: `Decision.Deny` does not
        // carry it, so it has no path into this call.
        call.markDenied(denial.cause.name)

        // Log before responding, and log the *class* of the failure only. The
        // presented key never reaches this line — it is not a parameter of
        // Decision.Deny, so it cannot leak here by accident either.
        logLine("auth deny surface=${denial.surface} cause=${denial.cause} path=$path")

        // docs/02-protocols.md: anthropic-version is echoed in errors.
        call.request.header("anthropic-version")?.let { version ->
            call.response.header("anthropic-version", version)
        }
        // RFC 7235: a 401 that accepts bearer credentials carries the challenge.
        call.response.header("WWW-Authenticate", "Bearer")

        call.respond(HttpStatusCode.Unauthorized, unauthorizedBody(denial.surface, denial.cause))
        // PipelineContext.finish() — stops routing from answering a second time.
        finish()
    }
}
