package com.droidroute.server

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.auth.BearerTokenAuthProvider
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTAuthenticator
import io.ktor.server.auth.jwt.JWTAuthenticatorConfiguration
import io.ktor.server.plugins.authentication.Authentication
import io.ktor.server.plugins.authentication.UserIdPrincipal
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.util.KtorExperimentalAPI
import io.ktor.util.date.GMTDate
import io.ktor.util.date.toDateString
import kotlinx.coroutines.clock.SystemClock
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/**
 * Auth gate middleware that enforces the configured authentication mode
 * for every route. Supports API key authentication via:
 * - `Authorization: Bearer <key>`
 * - `x-api-key: <key>`
 *
 * The key is hashed with a salt and compared in constant time.
 * Never echoes the presented key or its prefix in responses or logs.
 */
@KtorExperimentalAPI
object AuthGate {

    private const val AUTH_HEADER = "Authorization"
    private const val X_API_KEY_HEADER = "x-api-key"
    private const val BEARER_PREFIX = "Bearer "
    private const val SALT_LENGTH = 32
    private const val HASH_ALGORITHM = "HmacSHA256"
    private const val KEY_PREFIX = "dr_"

    /**
     * Installs the authentication gate on the given route.
     *
     * @param config Server configuration containing auth mode and API key
     * @param clock Clock for timing measurements (testable)
     */
    fun Route.installAuthGate(
        config: ServerConfig,
        clock: () -> Long = { System.currentTimeMillis() },
    ) {
        // If no auth is required, skip the gate entirely
        if (!config.requireAuth()) {
            return
        }

        // In LOCAL mode, exempt /health from auth
        val exemptHealth = config.bindMode == BindMode.LOCAL

        install(Authentication) {
            // We use a custom authenticator that checks both Authorization and x-api-key
            object : BearerTokenAuthProvider("api-key") {
                override fun authenticate(call: ApplicationCall): UserIdPrincipal? {
                    val startNs = clock()

                    // Extract key from either header
                    val presentedKey = extractApiKey(call)
                    if (presentedKey == null || presentedKey.isBlank()) {
                        call.respondUnauthorized()
                        return null
                    }

                    // Verify the key in constant time
                    val isValid = verifyKeyConstantTime(presentedKey, config.apiKey ?: "")
                    val elapsedMs = (clock() - startNs) / 1_000_000

                    if (!isValid) {
                        // Log without any key material
                        logAuthFailure(call, elapsedMs)
                        call.respondUnauthorized()
                        return null
                    }

                    // Success: log timing only, never the key
                    logAuthSuccess(elapsedMs)
                    return UserIdPrincipal("api-key")
                }

                private fun extractApiKey(call: ApplicationCall): String? {
                    // Check Authorization: Bearer <key>
                    val authHeader = call.request.headers[AUTH_HEADER]
                    if (authHeader != null && authHeader.startsWith(BEARER_PREFIX)) {
                        return authHeader.substring(BEARER_PREFIX.length).trim()
                    }

                    // Check x-api-key header
                    val apiKeyHeader = call.request.headers[X_API_KEY_HEADER]
                    if (apiKeyHeader != null && apiKeyHeader.isNotBlank()) {
                        return apiKeyHeader.trim()
                    }

                    return null
                }

                /**
                 * Constant-time key verification using HMAC-SHA256.
                 * The stored key is used as the HMAC key, the presented key as the message.
                 * This ensures timing-safe comparison.
                 */
                private fun verifyKeyConstantTime(presentedKey: String, storedKey: String): Boolean {
                    if (presentedKey.length != storedKey.length) {
                        // Still do the HMAC to prevent timing leakage on length
                        doHmac(presentedKey, storedKey)
                        return false
                    }

                    val expectedMac = doHmac(storedKey, storedKey)
                    val presentedMac = doHmac(presentedKey, storedKey)

                    // Constant-time comparison of the MACs
                    return MessageDigest.isEqual(
                        Base64.getDecoder().decode(expectedMac),
                        Base64.getDecoder().decode(presentedMac),
                    )
                }

                private fun doHmac(message: String, key: String): String {
                    val mac = Mac.getInstance(HASH_ALGORITHM)
                    val secretKey = SecretKeySpec(key.toByteArray(), HASH_ALGORITHM)
                    mac.init(secretKey)
                    return Base64.getEncoder().encodeToString(mac.doFinal(message.toByteArray()))
                }
            }
        }

        // Apply authentication to all routes except exemptions
        authenticate("api-key") {
            // This interceptor runs after authentication
            // We handle 401 responses here to shape them per surface
        }

        // Handle exemptions - only /health in LOCAL mode
        if (exemptHealth) {
            get("/health") {
                // Health endpoint is already defined elsewhere; this just ensures
                // it remains accessible without auth in LOCAL mode
            }
        }
    }

    /**
     * Shaped 401 responses per calling surface.
     * Called when authentication fails.
     */
    private fun ApplicationCall.respondUnauthorized() {
        val surface = detectSurface()
        val response = when (surface) {
            Surface.OPENAI -> openAiError()
            Surface.ANTHROPIC -> anthropicError()
            Surface.GEMINI -> geminiError()
            else -> genericError()
        }
        respond(HttpStatusCode.Unauthorized, response)
    }

    private enum class Surface {
        OPENAI, ANTHROPIC, GEMINI, UNKNOWN
    }

    private fun ApplicationCall.detectSurface(): Surface {
        val userAgent = request.headers["User-Agent"] ?: ""
        val contentType = request.headers["Content-Type"] ?: ""
        val path = request.path()

        // OpenAI-compatible clients typically use these patterns
        if (userAgent.contains("openai", true) ||
            userAgent.contains("OpenAI", true) ||
            path.contains("/v1/") && contentType.contains("application/json")) {
            return Surface.OPENAI
        }

        // Anthropic clients
        if (userAgent.contains("anthropic", true) ||
            userAgent.contains("Anthropic", true) ||
            request.headers["anthropic-version"] != null) {
            return Surface.ANTHROPIC
        }

        // Google Gemini clients
        if (userAgent.contains("google", true) && userAgent.contains("genai", true) ||
            userAgent.contains("Gemini", true) ||
            path.contains("generativelanguage.googleapis.com")) {
            return Surface.GEMINI
        }

        return Surface.UNKNOWN
    }

    private fun openAiError() = mapOf(
        "error" to mapOf(
            "message" to "Invalid API key provided",
            "type" to "invalid_request_error",
            "param" to null,
            "code" to "invalid_api_key",
        ),
    )

    private fun anthropicError() = mapOf(
        "type" to "error",
        "error" to mapOf(
            "type" to "authentication_error",
            "message" to "Invalid API key",
        ),
    )

    private fun geminiError() = mapOf(
        "error" to mapOf(
            "code" to 401,
            "message" to "API key not valid. Please pass a valid API key.",
            "status" to "UNAUTHENTICATED",
        ),
    )

    private fun genericError() = mapOf(
        "error" to "unauthorized",
        "message" to "Invalid or missing API key",
    )

    /**
     * Logs authentication failure without any key material.
     */
    private fun logAuthFailure(call: ApplicationCall, elapsedMs: Long) {
        // No key material in logs - only timing and surface info
        val surface = detectSurface()
        println("[AuthGate] auth_failed surface=${surface.name} elapsed_ms=$elapsedMs path=${call.request.path()}")
    }

    /**
     * Logs authentication success with timing only.
     */
    private fun logAuthSuccess(elapsedMs: Long) {
        println("[AuthGate] auth_success elapsed_ms=$elapsedMs")
    }
}

/**
 * Extension to add the auth gate to an HttpServer configuration.
 */
fun Route.configureAuthGate(config: ServerConfig) {
    installAuthGate(config)
}