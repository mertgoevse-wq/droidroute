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
) : IllegalStateException("Unable to bind DroidRoute to port ${port.value} (${bindMode.name.lowercase()})", cause)

/** Embedded Ktor server lifecycle. Only the CIO server engine is used. */
class HttpServer {
    private var engine: EmbeddedServer<*, *>? = null

    @Synchronized
    fun start(port: Port, bindMode: BindMode) {
        check(engine == null) { "DroidRoute server is already running" }

        val startedAtNanos = System.nanoTime()
        val candidate = embeddedServer(
            factory = CIO,
            host = bindMode.host,
            port = port.value,
        ) {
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
                healthRoute(
                    startedAtNanos = startedAtNanos,
                    port = port,
                    bindMode = bindMode,
                )
            }
        }

        try {
            candidate.start(wait = false)
            engine = candidate
        } catch (cause: Throwable) {
            runCatching { candidate.stop(SHUTDOWN_GRACE_MS, SHUTDOWN_TIMEOUT_MS, TimeUnit.MILLISECONDS) }
            throw ServerStartException(port, bindMode, cause)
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

    private val BindMode.host: String
        get() = when (this) {
            BindMode.LOCAL -> LOCAL_HOST
            BindMode.EXTERNAL -> EXTERNAL_HOST
        }

    private companion object {
        const val LOCAL_HOST = "127.0.0.1"
        const val EXTERNAL_HOST = "0.0.0.0"
        const val SHUTDOWN_GRACE_MS = 250L
        const val SHUTDOWN_TIMEOUT_MS = 1_000L
    }
}
