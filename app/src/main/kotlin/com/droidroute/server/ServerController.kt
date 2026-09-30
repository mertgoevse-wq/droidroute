package com.droidroute.server

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The single source of truth for "is DroidRoute running, and how did it get
 * there". Everything else — the notification, the dashboard, the admin
 * endpoints — observes this flow and never keeps its own copy of the truth.
 *
 * The state is deliberately modelled as a sealed type rather than a pair of
 * booleans: `isRunning` and `isStarting` are not independent, and the one
 * combination a pair gets wrong (both false, with a failure reason pending) is
 * exactly the case the owner needs to see.
 *
 * This class owns no Android types, which is what makes the lifecycle testable
 * as a plain JVM test rather than a Robolectric one (see D-010: Robolectric
 * cannot run on this ARM64 build host). The service supplies the notification
 * through [NotificationText] and formats the Android strings itself.
 */
sealed interface ServerState {
    /** Nothing is listening; the service may or may not still be alive. */
    data object Stopped : ServerState

    /** A bind is in flight. A concurrent start() is a no-op, not a second bind. */
    data object Starting : ServerState

    /** Serving. [config] is exactly what `/health` reports. */
    data class Running(val config: ServerConfig, val startedAtMillis: Long) : ServerState

    /** A stop is in flight. The server is already closed to new work. */
    data object Stopping : ServerState

    /**
     * The bind failed. [reason] is a sentence the owner can act on — it is
     * shown verbatim in the notification, so it must not be a stack trace or a
     * bare exception class name.
     */
    data class Failed(val reason: String, val attempted: ServerConfig?) : ServerState
}

/**
 * The notification's content, expressed without any Android type. The service
 * turns this into a [android.app.Notification]; the controller never builds one.
 *
 * [port] and [bindMode] mirror `/health` on purpose: the acceptance criterion
 * for T-012 is that the notification text matches the health endpoint while
 * running, and the only durable way to hold that is to derive both from the
 * same [ServerConfig].
 */
data class NotificationText(
    val title: String,
    val body: String,
    /** False for a failure state, where an ongoing "running" notification would lie. */
    val ongoing: Boolean,
)

/**
 * Owns the gateway server and its lifecycle.
 *
 * The single invariant everything else depends on: **at most one [HttpServer] is
 * alive at any time, and every transition is serialised through one lock.**
 * Repeated start/stop — which is exactly what a user does when they toggle the
 * switch, and what the sticky service restart does on its own — converges on
 * that invariant instead of leaking a second listener onto a port that is
 * already bound.
 *
 * T-014 adds the auth floor on top: [start] asks [BindPolicy] first and, on a
 * refusal, fails without ever calling the factory. The floor is therefore
 * checked in exactly one place — there is no second entry point that skips it —
 * and the refusal is handed to [refusalRecorder] so "the app refused to start"
 * is an auditable log line, not a silent no-op.
 *
 * @param serverFactory creates the server instance; injected so tests can drive
 *   the failure path without racing for a real port. A test can also assert
 *   that it was *not* called, which is how "refused to start" is proved rather
 *   than inferred from a state.
 * @param clock supplies [System.currentTimeMillis] equivalent timestamps.
 * @param refusalRecorder receives every [BindRefusal] the floor produces.
 */
class ServerController(
    private val serverFactory: () -> HttpServer = ::HttpServer,
    private val clock: () -> Long = System::currentTimeMillis,
    private val refusalRecorder: RefusalRecorder = RefusalRecorder.NONE,
) {
    private val lock = Any()

    /**
     * Guards the *operation*, not just the field. Without it, two threads
     * entering start() concurrently would both read `server == null` before
     * either assigned it, and the loser would overwrite the winner — orphaning a
     * live listener that nothing can ever stop.
     */
    private val startInFlight = AtomicBoolean(false)

    private var server: HttpServer? = null

    private val _state = MutableStateFlow<ServerState>(ServerState.Stopped)
    val state: StateFlow<ServerState> = _state.asStateFlow()

    /** True only while a bind is in flight or a server is serving. */
    val isActive: Boolean
        get() = when (state.value) {
            is ServerState.Starting, is ServerState.Running, is ServerState.Stopping -> true
            is ServerState.Stopped, is ServerState.Failed -> false
        }

    /**
     * Starts the gateway, or does nothing if it is already starting or running.
     *
     * Returns the resulting state. Idempotency is the contract, not an
     * optimisation: `onStartCommand` can be delivered more than once for a
     * sticky service, and a second bind on the same port would fail for a
     * reason that has nothing to do with the user's intent.
     */
    fun start(config: ServerConfig): ServerState = synchronized(lock) {
        when (val current = state.value) {
            is ServerState.Starting -> return current
            is ServerState.Running -> return current
            is ServerState.Stopping -> {
                // A start that races a stop would bind a port the closing
                // server still holds. Report the stop; the caller retries.
                return current
            }
            is ServerState.Stopped, is ServerState.Failed -> Unit
        }

        if (!startInFlight.compareAndSet(false, true)) {
            return state.value
        }

        try {
            // The floor runs before the factory: a refused start must not touch
            // a socket, a port or a file. Anything that creates a server for
            // this controller afterwards would have to re-ask the policy, which
            // is exactly the duplication that lets a floor rot.
            val decision = BindPolicy.evaluate(config)
            if (decision is BindDecision.Refused) {
                refusalRecorder.record(decision.refusal)
                _state.value = ServerState.Failed(
                    reason = decision.refusal.reason,
                    attempted = config,
                )
                return state.value
            }

            val candidate = serverFactory()
            candidate.start(Port(config.port), config.bindMode)
            server = candidate
            _state.value = ServerState.Running(config, clock())
        } catch (failure: ServerStartException) {
            // Nothing was left listening: HttpServer already released the
            // half-started engine, and `candidate` is discarded. Only the reason
            // survives, and it is the owner's answer to "why is it not running".
            _state.value = ServerState.Failed(
                reason = describe(failure),
                attempted = config,
            )
        } catch (failure: Throwable) {
            _state.value = ServerState.Failed(
                reason = "DroidRoute could not start: ${failure.readableReason()}",
                attempted = config,
            )
        } finally {
            startInFlight.set(false)
        }

        state.value
    }

    /**
     * Stops the gateway, or does nothing if it is not running.
     *
     * Safe to call repeatedly and safe to call on a fresh controller: the
     * notification's stop action, the service's own teardown, and a sticky
     * restart can all reach this, and none of them should be able to throw.
     */
    fun stop(): ServerState = synchronized(lock) {
        val current = state.value
        if (current !is ServerState.Running) {
            // Already stopped, stopping, or failed — nothing owns a listener.
            return if (current is ServerState.Starting || current is ServerState.Stopping) {
                current
            } else {
                _state.value = ServerState.Stopped
                ServerState.Stopped
            }
        }

        _state.value = ServerState.Stopping
        val running = server
        server = null
        if (running != null) {
            // stop() releases the listening socket; a failure here means the
            // engine is wedged, which is worth showing rather than swallowing.
            val failure = runCatching { running.stop() }.exceptionOrNull()
            _state.value = if (failure == null) {
                ServerState.Stopped
            } else {
                ServerState.Failed(
                    reason = "DroidRoute could not stop cleanly: ${failure.readableReason()}",
                    attempted = current.config,
                )
            }
        } else {
            _state.value = ServerState.Stopped
        }

        state.value
    }

    /**
     * Turns a bind failure into a sentence an owner can act on. The port is
     * named because "address already in use" without the port sends people
     * looking at the wrong thing; the common cause is a stale listener.
     */
    private fun describe(failure: ServerStartException): String {
        val port = failure.port.value
        val bindMode = failure.bindMode.name.lowercase()
        if (failure.hasCause<java.net.BindException>(isInUse = true)) {
            return "Port $port is already in use ($bindMode) — another app or a previous DroidRoute is " +
                "still listening. Stop it or choose a different port in Settings."
        }
        return "DroidRoute could not bind to port $port ($bindMode): ${failure.readableReason()}"
    }

    /**
     * Walks the whole cause chain, because Ktor buries the real failure deep:
     * a port clash surfaces as `ServerStartException` -> `JobCancellationException`
     * ("LazyStandaloneCoroutine is cancelling") -> `BindException`
     * ("Address already in use"). Reading only the top cause showed the owner a
     * coroutine-internals sentence for a problem they can fix in Settings.
     */
    private inline fun <reified T : Throwable> Throwable.hasCause(isInUse: Boolean = false): Boolean {
        var current: Throwable? = this
        val seen = HashSet<Throwable>()
        while (current != null && seen.add(current)) {
            if (current is T && (!isInUse || current.message?.contains("in use") == true)) {
                return true
            }
            current = current.cause
        }
        return false
    }

    /**
     * The most specific message in the cause chain, with the exception class
     * name used only when there is no useful message at all. Never a stack
     * trace: this string is rendered in a notification.
     *
     * "Most specific" means the deepest cause that carries a message, because
     * the outer messages are Ktor's generic "Failed to start server" and the
     * root is "Address already in use".
     */
    private fun Throwable.readableReason(): String {
        var deepest: String? = null
        var current: Throwable? = this
        val seen = HashSet<Throwable>()
        while (current != null && seen.add(current)) {
            val message = current.message?.takeIf { it.isNotBlank() }
            if (message != null) {
                // Coroutine plumbing, not information for the owner.
                if (!current.isCoroutineCancellation()) {
                    deepest = message
                }
            }
            current = current.cause
        }
        return deepest ?: this.javaClass.simpleName
    }

    /**
     * True for the cancellation exceptions Ktor uses to unwind a failed
     * start. Their messages ("LazyStandaloneCoroutine is cancelling") are
     * internal detail and must never reach a notification.
     */
    private fun Throwable.isCoroutineCancellation(): Boolean {
        var current: Throwable? = this
        val seen = HashSet<Throwable>()
        while (current != null && seen.add(current)) {
            // kotlinx.coroutines.JobCancellationException extends
            // java.util.concurrent.CancellationException, so this one check
            // covers both; JobCancellationException itself is internal and
            // cannot be named here.
            if (current is java.util.concurrent.CancellationException) return true
            current = current.cause
        }
        return false
    }
}
