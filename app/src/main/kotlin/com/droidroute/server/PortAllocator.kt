package com.droidroute.server

import java.io.IOException
import java.net.BindException
import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * Decides whether a port is acceptable and, when it is not, which one to
 * suggest instead.
 *
 * No Android types on purpose (D-012): the owner-facing validation rules and
 * the free-port search are the parts worth testing, and they must run as plain
 * JVM tests on a host where Robolectric cannot (D-010).
 *
 * Every "is this port free?" answer here comes from actually binding a socket
 * and immediately releasing it — never from a hardcoded list of "well-known"
 * ports. A static list is wrong on exactly the day it matters: the port is
 * free on the developer's machine and taken by something else on the owner's
 * phone.
 */
object PortAllocator {

    /** D-003: 8787 by default, editable by the owner. */
    const val DEFAULT_PORT = 8787

    /**
     * Ports below 1024 are privileged on Unix and are owned by well-known
     * services; an ordinary app cannot bind them without root, and a gateway
     * that silently failed to start would be worse than a clear rejection.
     */
    const val MIN_PORT = 1024

    const val MAX_PORT = 65535

    /**
     * How far the search walks upward from a busy port before giving up.
     * Bounded so a genuinely full range produces a clear failure instead of
     * scanning 64512 sockets.
     */
    const val SEARCH_LIMIT = 512

    /**
     * The outcome of validating an owner-entered port. [reason] is a sentence
     * shown in the UI, so it names the valid range rather than saying
     * "invalid".
     */
    sealed interface Validation {
        data object Valid : Validation

        /** [reason] is user-facing and must not contain a stack trace. */
        data class Invalid(val reason: String) : Validation
    }

    /**
     * Checks a port without touching the network. Range problems are reported
     * here; occupancy is a separate question answered by [isPortFree], because
     * "80 is privileged" and "8787 is taken" need different messages and
     * different reactions from the owner.
     */
    fun validate(port: Int): Validation = when {
        port < MIN_PORT || port > MAX_PORT -> Validation.Invalid(
            "Port $port is outside the usable range $MIN_PORT–$MAX_PORT. " +
                "Ports below $MIN_PORT are reserved by the system.",
        )
        else -> Validation.Valid
    }

    /**
     * Binds [port] on the loopback address and releases it again.
     *
     * `reuseAddress` is deliberately **not** set: with SO_REUSEADDR a probe can
     * succeed against a port another socket is still holding on Linux, which
     * would report a busy port as free and move the failure to the moment the
     * server actually starts.
     */
    fun isPortFree(port: Int, bindMode: BindMode = BindMode.LOCAL): Boolean =
        try {
            ServerSocket().use { socket ->
                socket.bind(InetSocketAddress(bindMode.probeHost, port))
                true
            }
        } catch (expected: IOException) {
            // BindException is the ordinary "taken" answer. Anything else
            // (e.g. the sandbox denying socket creation) is not evidence that
            // the port is free, so it is reported as not-free rather than
            // optimistically as available.
            false
        }

    /**
     * Finds the first free port at or above [from].
     *
     * Returns `null` when nothing within [SEARCH_LIMIT] is free, which the UI
     * shows as "no port available nearby — pick one yourself" instead of
     * inventing a port that will not bind.
     */
    fun findNextFreePort(
        from: Int = DEFAULT_PORT,
        bindMode: BindMode = BindMode.LOCAL,
        limit: Int = SEARCH_LIMIT,
    ): Int? {
        val first = maxOf(from, MIN_PORT)
        val last = minOf(first + limit - 1, MAX_PORT)
        for (candidate in first..last) {
            if (isPortFree(candidate, bindMode)) return candidate
        }
        return null
    }

    /**
     * Validates [port] and, when it is valid but busy, looks for a
     * replacement.
     *
     * The suggestion is only ever a suggestion: this method does not change
     * the stored setting, because silently moving the port would invalidate
     * every client URL the owner has already configured. The caller shows the
     * suggestion and the owner accepts it.
     */
    fun suggest(port: Int, bindMode: BindMode = BindMode.LOCAL): Suggestion =
        when (val validation = validate(port)) {
            is Validation.Invalid -> Suggestion.Rejected(validation.reason)
            is Validation.Valid ->
                if (isPortFree(port, bindMode)) {
                    Suggestion.Accepted(port)
                } else {
                    Suggestion.Busy(port, findNextFreePort(port + 1, bindMode))
                }
        }

    /**
     * The result of asking about a port. [Busy] carries the suggestion even
     * when it is `null`, because "port 8787 is taken and nothing nearby is
     * free" is a different message than "port 8787 is taken, try 8788".
     */
    sealed interface Suggestion {
        data class Accepted(val port: Int) : Suggestion

        data class Rejected(val reason: String) : Suggestion

        data class Busy(val attempted: Int, val suggested: Int?) : Suggestion
    }

    /**
     * A sentence for the notification and the settings screen. Kept next to
     * the rules so the message cannot drift from the logic that produced it.
     */
    fun describe(suggestion: Suggestion): String = when (suggestion) {
        is Suggestion.Accepted -> "Port ${suggestion.port} is free."
        is Suggestion.Rejected -> suggestion.reason
        is Suggestion.Busy -> if (suggestion.suggested != null) {
            "Port ${suggestion.attempted} is already in use. Port ${suggestion.suggested} is free — " +
                "use it to keep the clients you already configured working."
        } else {
            "Port ${suggestion.attempted} is already in use, and no free port was found nearby. " +
                "Choose a port between $MIN_PORT and $MAX_PORT."
        }
    }
}

/** The address a bind probe should use; mirrors how the server will bind. */
private val BindMode.probeHost: String
    get() = when (this) {
        BindMode.LOCAL -> "127.0.0.1"
        BindMode.EXTERNAL -> "0.0.0.0"
    }
