package com.droidroute.server

import com.droidroute.server.routes.healthRoute
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit

@JvmInline
value class Port(val value: Int) {
    init {
        require(value in MIN_VALUE..MAX_VALUE) { "Port must be between $MIN_VALUE and $MAX_VALUE" }
    }

    companion object {
        const val MIN_VALUE = 1
        const val MAX_VALUE = 65535
    }
}

class ServerStartException(
    val port: Port,
    val bindMode: BindMode,
    cause: Throwable,
) : IllegalStateException("Unable to bind DroidRoute to port ${port.value} (${bindMode.label})", cause)

/** Embedded Ktor server lifecycle. Only the CIO server engine is used. */
class HttpServer(
    /**
     * Extra routes beyond /health, installed after the auth gate. Production
     * passes none; a test uses it to stand in for the protocol surfaces and
     * to observe whether — and when — a route handler ran.
     */
    private val routeInstaller: (io.ktor.server.routing.Routing.() -> Unit)? = null,
    /**
     * Receives every log line the auth gate writes, in its place. Production
     * passes none; a test uses it to prove that no deny line carries key
     * material — the same thing a log file would see.
     */
    private val authLogSink: (String) -> Unit = { },
    /**
     * Receives every finished request record, in place of the slf4j sink.
     * Production passes none and gets slf4j; T-017's tests pass one to read
     * exactly what a log file would see — the same seam [authLogSink] uses.
     */
    private val requestLogSink: (String) -> Unit = ::defaultRequestLog,
) {
    private var engine: EmbeddedServer<*, *>? = null

    @Synchronized
    fun start(config: ServerConfig) {
        check(engine == null) { "DroidRoute server is already running" }

        val startedAtNanos = System.nanoTime()
        val candidate = embeddedServer(
            factory = CIO,
            host = config.bindMode.host,
            port = config.port,
        ) {
            install(ContentNegotiation) {
                json(Json { encodeDefaults = true })
            }
            // T-017: the request id and the one log line per request. Installed
            // **before** the gate so it wraps it: interceptors on the same phase
            // run in installation order, and a frame behind the gate would never
            // see the 401 that the gate answers by finishing the pipeline.
            installRequestIdPlugin(logLine = requestLogSink)
            // T-015: the request-time half of the auth floor, installed ahead of
            // routing so a denial is answered before any handler runs. Reads the
            // same ServerConfig the start-time floor (BindPolicy) evaluated.
            installAuthGate(config, logLine = authLogSink)
            install(StatusPages) {
                exception<Throwable> { call, _ ->
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        mapOf("error" to "internal_server_error"),
                    )
                }
            }
            routing {
                healthRoute(
                    startedAtNanos = startedAtNanos,
                    port = Port(config.port),
                    bindMode = config.bindMode,
                )
                routeInstaller?.invoke(this)
            }
        }

        try {
            candidate.start(wait = false)
            engine = candidate
        } catch (cause: Throwable) {
            runCatching { candidate.stop(SHUTDOWN_GRACE_MS, SHUTDOWN_TIMEOUT_MS, TimeUnit.MILLISECONDS) }
            throw ServerStartException(Port(config.port), config.bindMode, cause)
        }
    }

    @Synchronized
    fun stop() {
        val running = engine ?: return
        engine = null
        running.stop(SHUTDOWN_GRACE_MS, SHUTDOWN_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    val isRunning: Boolean
        @Synchronized get() = engine != null

    private companion object {
        // The address per bind mode moved onto BindMode itself in T-014
        // (`BindMode.host`), because the auth floor has to name the address in
        // its refusal sentence and duplicating the mapping in two places is how
        // LAN and EXTERNAL would drift apart.
        const val SHUTDOWN_GRACE_MS = 250L
        const val SHUTDOWN_TIMEOUT_MS = 1_000L
    }
}
