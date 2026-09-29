package com.droidroute.server.routes

import com.droidroute.server.BindMode
import com.droidroute.server.Port
import com.droidroute.app.BuildConfig
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.response.respond
import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(
    val version: String,
    val uptimeMs: Long,
    val port: Int,
    val bindMode: String,
)

fun Route.healthRoute(
    startedAtNanos: Long,
    port: Port,
    bindMode: BindMode,
) {
    get("/health") {
        val elapsedNanos = (System.nanoTime() - startedAtNanos).coerceAtLeast(0L)
        call.respond(
            HealthResponse(
                version = BuildConfig.VERSION_NAME,
                uptimeMs = elapsedNanos / NANOS_PER_MILLISECOND,
                port = port.value,
                bindMode = bindMode.name.lowercase(),
            ),
        )
    }
}

private const val NANOS_PER_MILLISECOND = 1_000_000L
