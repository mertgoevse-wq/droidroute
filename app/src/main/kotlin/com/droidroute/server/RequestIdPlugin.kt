package com.droidroute.server

import com.droidroute.logging.RequestContext
import com.droidroute.logging.RequestLog
import com.droidroute.logging.RequestOutcome
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.util.AttributeKey
import org.slf4j.LoggerFactory

/**
 * The attribute key under which [RequestContext] lives for the duration of one
 * call.
 *
 * Public because the auth gate (and, from the routing phase on, the provider
 * clients) reads and writes the same context. There is exactly one key for one
 * concept: a second `AttributeKey` with the same name would be a *different*
 * key to [io.ktor.util.Attributes], and the gate would silently write into a
 * bucket the frame never reads.
 */
val RequestContextKey: AttributeKey<RequestContext> =
    AttributeKey("droidroute.RequestContext")

/**
 * This request's [RequestContext], created on first read.
 *
 * `computeIfAbsent` rather than `get`: the frame stores the context it built,
 * and any phase that reads it before the frame has written gets the *same*
 * instance back instead of an empty one of its own. That matters for the gate:
 * it may be reached in a test or an embedding that installed the gate without
 * the frame, and a `markDenied` into a throwaway object would be logged as an
 * ordinary allow.
 */
val ApplicationCall.requestContext: RequestContext
    get() = attributes.computeIfAbsent(RequestContextKey) { RequestContext() }

/**
 * Records that the auth gate refused this request and why.
 *
 * The one line the gate needs to call, immediately before it responds:
 *
 * ```kotlin
 * call.markDenied(denial.cause.name)
 * ```
 *
 * It exists because the gate finishes the pipeline right after answering a
 * denial, and the record the acceptance criterion demands — status, outcome and
 * cause for *every* request — is written by the frame that opened the request,
 * further up the pipeline. Without this call the frame can still see the 401 in
 * [io.ktor.server.application.ApplicationResponse.status] and would file it as
 * a plain client error, losing the one field that distinguishes "no credential"
 * from "wrong credential" in the log.
 *
 * [cause] is a name, never a value: pass [AuthGate.Cause]'s name and the
 * presented key still has no way into the record. The first writer wins, so a
 * gate that refines its cause later cannot overwrite the class of the refusal
 * that actually happened.
 */
fun ApplicationCall.markDenied(cause: String) {
    requestContext.markDenied(cause)
}

/**
 * Records that the request was answered — or refused — so the frame can log it
 * exactly once.
 *
 * Installed on the application *before* the auth gate in `HttpServer.start()`.
 * That order is the whole point of the class: interceptors on the same phase
 * run in installation order, so a frame installed after the gate would sit
 * *behind* it, and a 401 — answered by the gate, which finishes the pipeline —
 * would never reach it. Installed first, the frame's `proceed()` returns after
 * the gate has finished answering, and the record exists for denials as well as
 * for successes.
 *
 * ## What it costs
 *
 * One [RequestContext] allocation, one id, one header write and one
 * [System.nanoTime] pair per request, plus the record the sink writes. No
 * reading of the body, no touching the query parameters, no allocation beyond
 * the record and the id string, and nothing queued: the sink is called
 * synchronously and returns. That is the shape the "under 5 ms" criterion
 * needs — a buffering or batching scheme would be the natural way to cut the
 * per-request cost and would also add a queue that grows without bound if the
 * disk stalls, which is a worse failure than a slow log line.
 */
fun Application.installRequestIdPlugin(
    /**
     * Receives one line per request, in the shape `LogRecord.toJsonLine`
     * produces. Production passes none and gets slf4j; a test passes a
     * capturing lambda and asserts on exactly what a log file would see —
     * the same seam [HttpServer] already uses for `authLogSink`.
     */
    logLine: (String) -> Unit = ::defaultRequestLog,
) {
    // Phase: Plugins, alongside the gate, so the frame wraps the gate rather
    // than sitting inside the routing phase where a denial would skip it.
    intercept(ApplicationCallPipeline.Plugins) {
        // Ktor 3: the call arrives through the PipelineContext receiver, not
        // as a lambda parameter — the same shape the gate's interceptor uses.
        val call = this.call
        val context = RequestContext()
        call.attributes.put(RequestContextKey, context)

        // Path only. The query string is never read: a key can appear in any
        // parameter, and the redactor only knows the shapes it knows.
        val path = call.request.path()
        val method = call.request.local.method.value

        // Set before anything can answer, so it is on the wire for every
        // response — a 401 from the gate, a 200 from a route, a 500 from the
        // status pages handler. Headers are rejected after the response is
        // committed, so writing it late is the one thing that would break the
        // acceptance criterion.
        call.response.header(RequestLog.REQUEST_ID_HEADER, context.requestId)

        try {
            proceed()
        } catch (failure: Throwable) {
            // Marked, then rethrown: StatusPages turns the exception into a
            // 500 downstream of this frame, so swallowing it here would answer
            // nothing. Marking it first is what lets the record say `failed`
            // even in the case where the handler never produces a status.
            context.markFailed()
            throw failure
        }

        // Reached for every request that was answered or refused inside
        // `proceed()` — including a denial, where the gate called finish() and
        // the pipeline unwound back to here. Not reached only when something
        // above threw out of the frame, and that case is recorded below.
        emit(call, context, method, path, context.failed, logLine)
    }

    // The single completion path. A `CallFailed` hook fires for every call
    // regardless of how the pipeline ended, so it covers the throw that skipped
    // the emit above without the frame having to carry a flag across a coroutine
    // boundary. The guard is what keeps "log every request once" true when both
    // fire: the first one to arrive writes the record and flips the flag.
    //
    // Ktor 3.0.3: `CallFailed` is a `Hook`, installed with `install(pipeline,
    // handler)` — this version has no `on(CallFailed) { }` form. The handler is
    // a `suspend (ApplicationCall, Throwable) -> Unit`.
    io.ktor.server.application.hooks.CallFailed.install(this) { call, _ ->
        val context = call.attributes.getOrNull(RequestContextKey) ?: return@install
        if (context.logged) return@install
        emit(call, context, call.request.local.method.value, call.request.path(), failed = true, logLine = logLine)
    }
}

/**
 * Writes the request's one record, at most once.
 *
 * Returns whether it wrote, so the caller can flip [RequestContext.logged].
 * The double check is not redundant: the flag is read, then written across a
 * non-suspending straight-line body, but making the "already logged" decision
 * and the "am I logging it" decision the *same* decision is what stops a second
 * record when the hook and the frame both fire for one request.
 */
private fun emit(
    call: ApplicationCall,
    context: RequestContext,
    method: String,
    path: String,
    failed: Boolean,
    logLine: (String) -> Unit,
): Boolean {
    if (context.logged) return false
    context.markLogged()
    logLine(
        RequestLog.record(
            context = context,
            method = method,
            path = path,
            // The status a caller was answered with. On the failure path the
            // pipeline threw before answering, so there is no status to report
            // and the record says so rather than inventing a 500 the client
            // never saw.
            status = if (failed && !call.response.isCommitted) null else call.response.status()?.value,
        ).toJsonLine(),
    )
    return true
}

/** The production sink: one slf4j line at the level the record chose. */
internal fun defaultRequestLog(line: String) {
    LoggerFactory.getLogger("droidroute.request").info(line)
}