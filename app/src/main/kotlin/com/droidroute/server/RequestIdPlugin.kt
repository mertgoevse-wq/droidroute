package com.droidroute.server

import com.droidroute.logging.LogRecord
import com.droidroute.logging.RequestLog
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.request.path
import io.ktor.util.AttributeKey
import java.util.UUID

/** Response header that carries the id of the request, matching its log record. */
const val REQUEST_ID_HEADER = "x-droidroute-request-id"

private val RequestIdKey = AttributeKey<String>("droidroute.requestId")
private val StartedNanosKey = AttributeKey<Long>("droidroute.startedNanos")

/**
 * Assigns a request id at the first pipeline phase, so auth denials carry one
 * too, and logs exactly one record per response through [sink]. Install it
 * before the auth gate so a 401 is traceable like any other answer.
 */
fun requestIdPlugin(sink: (LogRecord) -> Unit) = createApplicationPlugin(name = "DroidRouteRequestId") {
    onCall { call ->
        val id = UUID.randomUUID().toString()
        call.attributes.put(RequestIdKey, id)
        call.attributes.put(StartedNanosKey, System.nanoTime())
        call.response.headers.append(REQUEST_ID_HEADER, id)
    }
    on(ResponseSent) { call ->
        val id = call.attributes.getOrNull(RequestIdKey) ?: return@on
        val started = call.attributes.getOrNull(StartedNanosKey) ?: return@on
        val headers = call.request.headers.entries().associate { it.key to it.value.joinToString(",") }
        sink(
            RequestLog.record(
                requestId = id,
                method = call.request.local.method.value,
                path = call.request.path(),
                status = call.response.status()?.value ?: 0,
                durMs = (System.nanoTime() - started) / 1_000_000,
                headers = headers,
            ),
        )
    }
}
