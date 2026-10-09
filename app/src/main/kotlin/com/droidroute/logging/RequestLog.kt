package com.droidroute.logging

import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The per-call state the request-logging frame keeps in the Ktor call
 * attributes for the lifetime of one request (server/RequestIdPlugin.kt).
 *
 * Everything a later phase needs to *contribute* to the one request record
 * accumulates here — the correlation id, the provider-attempt count, the
 * auth denial cause, whether the pipeline threw — so that the record can still
 * be written exactly once, by the frame that opened it. A second writer would
 * mean two records for one request, which is the one thing the acceptance
 * criterion forbids.
 *
 * ## Why the fields are plain and not atomic
 *
 * A Ktor call runs its pipeline sequentially inside a single coroutine: the
 * frame that creates this object is still on the stack when the gate, a route
 * handler and a provider client all write to it. Synchronisation would cost an
 * uncontended CAS per field on the hot path to defend against a race that the
 * execution model does not have. If a future phase ever moves a write onto
 * another thread, the field that moved is the one that has to become
 * volatile — not this class.
 *
 * ## Why nothing here holds request content
 *
 * The type carries ids, counts and a status. A key, a header value, a body or
 * a query string has no field to live in, so it cannot be logged by accident
 * from here — the same "not a parameter, therefore cannot leak" argument
 * [com.droidroute.server.AuthGate] makes about [com.droidroute.server.AuthGate.Decision.Deny].
 */
class RequestContext(
    /** Correlation id; echoed in the response header and written to the record. */
    val requestId: String = RequestLog.newRequestId(),
    private val startedAtNanos: Long = System.nanoTime(),
) {
    /**
     * Provider calls attempted for this request. Zero on a request that never
     * reached a provider, which is every request until the routing phase
     * installs its retry loop — the field exists now so the record schema does
     * not have to change when the retry loop does.
     */
    var providerAttempts: Int = 0
        private set

    /**
     * Why the auth gate refused this request, or `null` when it did not refuse
     * it. A name from [com.droidroute.server.AuthGate.Cause] and nothing else —
     * the presented credential is not an input to this class.
     */
    var denyCause: String? = null
        private set

    /** True when the pipeline threw out of the frame instead of answering. */
    var failed: Boolean = false
        private set

    /**
     * True once this request's single record has been written.
     *
     * Two completion paths can fire for one request — the frame after
     * `proceed()` returns, and the `CallFailed` hook — and "log every request
     * exactly once" is an acceptance criterion, so the decision to log and the
     * fact of having logged are made together and never as two steps.
     */
    var logged: Boolean = false
        private set

    /** Marks the record as written. The write decision and the flag are one step. */
    fun markLogged() {
        logged = true
    }

    /**
     * Counts one provider attempt and returns the new total, so a caller that
     * wants to branch on "first try or not" does not have to read the field and
     * increment it as two steps.
     */
    fun recordProviderAttempt(): Int {
        providerAttempts += 1
        return providerAttempts
    }

    /** Records the refusal class for this request. First writer wins. */
    fun markDenied(cause: String) {
        if (denyCause == null) denyCause = cause
    }

    /** Records that the pipeline threw out of the frame. */
    fun markFailed() {
        failed = true
    }

    /**
     * Wall-clock time since this context was created, in nanoseconds.
     *
     * Measured from [System.nanoTime] rather than from a wall clock because the
     * only thing asked of it is a duration: a monotonic reading cannot jump
     * backwards when the device clock is corrected mid-request, which would
     * make a request look like it took negative time.
     */
    val latencyNanos: Long
        get() = (System.nanoTime() - startedAtNanos).coerceAtLeast(0L)
}

/** How a request ended, as one word on the wire. */
enum class RequestOutcome(
    val wire: String,
    /**
     * The level the record is written at.
     *
     * A denial is [LogLevel.INFO], not a warning: a client with a missing or
     * stale key is the single most common event on an authenticated gateway,
     * and the gate already writes its own deny line at warn. Logging every one
     * of them twice at warn would train the owner to ignore the line that
     * matters. A 5xx is [LogLevel.ERROR] because a server-side failure is
     * exactly what that level is for.
     */
    val level: LogLevel,
) {
    /** 2xx — the request was served. */
    OK("ok", LogLevel.INFO),

    /** Refused by the auth gate; `deny_cause` carries the class. */
    DENIED("denied", LogLevel.INFO),

    /** 4xx other than a gate denial. */
    CLIENT_ERROR("client_error", LogLevel.INFO),

    /** 5xx answered by the status pages handler. */
    SERVER_ERROR("server_error", LogLevel.ERROR),

    /** The pipeline threw out of the frame, or never produced a status. */
    FAILED("failed", LogLevel.ERROR),
}

/**
 * Builds the one log record a request produces (T-017), as a [LogRecord] in
 * the shell's shape.
 *
 * This is deliberately a pure function of plain values: no Ktor types, no
 * clock, no logger. Everything request-shaped is passed in by the frame, so
 * the record can be built and asserted in a plain JVM test without a socket.
 *
 * ## Why this is not a second log format
 *
 * `status/NEXT.md` ("Was T-017 nicht wiederholen darf") rules out a second
 * record type and a second redaction path. The record is built as a
 * [LogRecord] and serialised through [LogRecord.toJsonLine], which is the same
 * [Redactor] pass over the same [LogJson] writer every other DroidRoute log
 * line already goes through. There is nothing here that could log a credential
 * without [Redactor] seeing it, and no field that could diverge from
 * handbooks/05-logging-standard.md.
 */
object RequestLog {

    /**
     * Response header carrying [RequestContext.requestId]. Echoing the id back
     * is what lets a client quote it in a bug report, and it is what the
     * acceptance criterion "every response carries an id matching a log record"
     * is checked against.
     *
     * Defined here, once: the frame that writes it, the gate that reads it and
     * the tests that assert it all resolve the same constant, so a rename
     * cannot update the writer and miss the reader.
     */
    const val REQUEST_ID_HEADER = "x-droidroute-request-id"

    private const val NANOS_PER_MICROSECOND = 1_000L

    /**
     * A fresh correlation id.
     *
     * Shape is an 8-hex-digit process prefix plus a 12-hex-digit sequence:
     * `a3f10c9d0000000000021`. Two properties matter and they are different:
     *
     * - **Within one process the id is unique by construction.** The sequence
     *   is a single [AtomicLong], so no two calls can ever receive the same
     *   value regardless of how many request threads run.
     * - **Across processes the prefix separates them**, so two gateway
     *   instances writing to one log file cannot be mistaken for each other.
     *
     * The rejected alternative is [java.util.UUID.randomUUID], which would also
     * be collision-free but draws 16 bytes from [SecureRandom] on *every*
     * request. That is a syscall-backed entropy read in the hot path of a
     * budget measured in microseconds, for an id whose only job is to be
     * unique among ids this process already made. The prefix is drawn from
     * [SecureRandom] exactly once, at class initialisation, which is where a
     * one-time cost belongs.
     *
     * The 12 digits hold 2^48 ≈ 2.8e11 requests. Past that the counter would
     * truncate and two ids could collide; at one request per microsecond that
     * is thirty-one years of uptime, so the guard would cost more to maintain
     * than the failure it prevents.
     */
    fun newRequestId(): String {
        val counter = sequence.incrementAndGet()
        val chars = CharArray(PROCESS_PREFIX_CHARS + SEQUENCE_CHARS)
        for (index in 0 until PROCESS_PREFIX_CHARS) {
            chars[index] = processPrefix[index]
        }
        var remaining = counter
        for (index in SEQUENCE_CHARS - 1 downTo 0) {
            chars[PROCESS_PREFIX_CHARS + index] = HEX_DIGITS[(remaining and 0xFL).toInt()]
            remaining = remaining ushr 4
        }
        return String(chars)
    }

    /**
     * The one record for a finished request.
     *
     * @param method the request method, e.g. `POST`.
     * @param path the request path **without** its query string. Callers must
     *   pass [io.ktor.server.request.path]; a query string can carry a key in
     *   any parameter the owner's tooling invents, and the redactor only knows
     *   the shapes it knows.
     * @param status the response status, or `null` when the pipeline threw
     *   before one was set.
     */
    fun record(
        context: RequestContext,
        method: String,
        path: String,
        status: Int?,
    ): LogRecord {
        val outcome = outcomeOf(
            status = status,
            denied = context.denyCause != null,
            failed = context.failed,
        )
        return LogRecord.now(
            // Runtime records are not a task's work: they belong to the chain
            // that is running, logged by the server itself.
            task = "chain",
            actor = "server",
            level = outcome.level,
            action = "run",
            // handbooks/05 names the endpoint as the target. The path is
            // redacted like every other field on the way out.
            target = path,
            result = outcome.wire,
            // durMs stays null on purpose. A gateway request is frequently
            // sub-millisecond, and dur_ms:0 reads as "no time at all" rather
            // than "340 microseconds"; latency_us in extra carries the exact
            // figure instead. Emitting both would also mean rounding one number
            // twice.
            durMs = null,
            extra = buildJsonObject {
                put("request_id", context.requestId)
                put("method", method)
                put("path", path)
                // Present even when null: a key that appears in some records
                // and not in others is a key a reader has to know to be absent.
                if (status != null) put("status", status) else put("status", JsonNull)
                put("latency_us", context.latencyNanos / NANOS_PER_MICROSECOND)
                put("attempts", context.providerAttempts)
                put("outcome", outcome.wire)
                context.denyCause?.let { put("deny_cause", it) }
            },
        )
    }

    /**
     * Classifies a finished request.
     *
     * [denied] is tested before [failed] because a marked denial is a
     * deliberate, explicit fact about the request, while `failed` is the
     * absence of an answer — and a request that was refused *and* then failed
     * on the way out is still, first and foremost, a refused request.
     *
     * A denial is a classification, not a status code: a request the gate
     * refuses but that some later middleware answered 403 would otherwise be
     * filed as a client error and lose the reason. It is also the failure mode
     * when the gate forgets to call `markDenied` — the status is still right in
     * the record, only the cause is missing, which is the correct amount of
     * damage for a missing annotation.
     */
    fun outcomeOf(status: Int?, denied: Boolean, failed: Boolean): RequestOutcome = when {
        denied -> RequestOutcome.DENIED
        failed || status == null -> RequestOutcome.FAILED
        status < 400 -> RequestOutcome.OK
        status < 500 -> RequestOutcome.CLIENT_ERROR
        else -> RequestOutcome.SERVER_ERROR
    }

    private val sequence = AtomicLong()

    /**
     * Four random bytes, hex-encoded. Drawn once per process: it exists to
     * tell two gateway instances apart in a shared log file, which is a
     * per-process fact and would be wrong to re-roll per request.
     */
    private val processPrefix: String = run {
        val bytes = ByteArray(PROCESS_PREFIX_CHARS / 2)
        SecureRandom().nextBytes(bytes)
        val chars = CharArray(PROCESS_PREFIX_CHARS)
        for (index in bytes.indices) {
            val value = bytes[index].toInt() and 0xFF
            chars[index * 2] = HEX_DIGITS[value ushr 4]
            chars[index * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        String(chars)
    }

    private const val PROCESS_PREFIX_CHARS = 8
    private const val SEQUENCE_CHARS = 12
    private const val HEX_DIGITS = "0123456789abcdef"
}