package com.droidroute.server

/**
 * The auth floor from docs/05-security.md, in code.
 *
 * **The one rule: a non-local bind may never serve without a credential.**
 * Everything else here exists to make that rule impossible to lower by
 * accident — an enum-to-enum matrix instead of a conditional somebody can
 * reorder, one refusal path instead of one per call site, and a refusal that
 * is a value (so a caller cannot start a server and *then* discover the
 * problem) rather than a log line nobody reads.
 *
 * Like [ServerController] this class holds no Android types, so the whole
 * matrix runs as a plain JVM test on the build host (D-010/D-012: Robolectric
 * cannot run on this ARM64 device, so anything that has to be *proved* has to
 * be free of `android.*`).
 *
 * What this deliberately does **not** do: it does not decide whether a
 * presented key is valid. That is the request-time gate (T-015). This is the
 * start-time floor, and the two are complementary — a server that passed here
 * still answers nothing without a valid credential once T-015 lands.
 */
object BindPolicy {

    /**
     * Decides whether [config] may start.
     *
     * The order of the checks is the order the owner needs them in: first the
     * thing that would expose the port, then the key that would close it, and
     * only then the confirmation. A refusal therefore names the *first* thing
     * the owner has to fix, instead of burying the missing key under a consent
     * dialog for a mode they are not even allowed to run yet.
     */
    fun evaluate(config: ServerConfig): BindDecision {
        if (config.bindMode.isNonLocal && config.authMode == AuthMode.NONE) {
            return BindDecision.Refused(
                BindRefusal(
                    bindMode = config.bindMode,
                    authMode = config.authMode,
                    code = RefusalCode.NO_CREDENTIAL_FOR_NON_LOCAL_BIND,
                    reason = "DroidRoute will not bind to ${config.bindMode.host} " +
                        "(${config.bindMode.label}) without authentication. Pick an API key or " +
                        "OAuth in Settings, or switch the bind mode back to local only.",
                ),
            )
        }

        // A key that is configured but absent is not "no auth" — it is a
        // configuration that cannot work, and starting anyway would produce a
        // port that answers 401 to everything including its owner. Refused for
        // every bind mode, including local: nothing about a missing key is
        // specific to a non-local exposure.
        if (config.authMode == AuthMode.API_KEY && !config.hasApiKey) {
            return BindDecision.Refused(
                BindRefusal(
                    bindMode = config.bindMode,
                    authMode = config.authMode,
                    code = RefusalCode.MISSING_API_KEY,
                    reason = "DroidRoute is set to require an API key but no key is stored. " +
                        "Add a key in Settings, or switch the auth mode to none while the bind " +
                        "mode stays local.",
                ),
            )
        }

        // Consent last, and only for EXTERNAL. LAN is the same socket but a
        // different promise: a device on the owner's own wifi, which is why
        // docs/05-security.md asks for a confirmation screen there and not here.
        if (config.bindMode == BindMode.EXTERNAL && !config.externalConsent) {
            return BindDecision.Refused(
                BindRefusal(
                    bindMode = config.bindMode,
                    authMode = config.authMode,
                    code = RefusalCode.EXTERNAL_CONSENT_MISSING,
                    reason = "External access was not confirmed. Read the warning in Settings " +
                        "and tick the confirmation, then DroidRoute will start on " +
                        "${config.bindMode.host}.",
                ),
            )
        }

        return BindDecision.Allowed
    }
}

/**
 * The outcome of [BindPolicy.evaluate].
 *
 * A sealed type rather than a boolean so the *refusal* is a value the caller
 * has to handle: `if (policy.ok)` cannot be written, and the compiler is what
 * keeps a start path from quietly ignoring the floor.
 */
sealed interface BindDecision {
    data object Allowed : BindDecision

    data class Refused(val refusal: BindRefusal) : BindDecision
}

/**
 * A refusal, carrying enough to be logged, shown and asserted on: which pair
 * was rejected, a stable [code] for tests and log greps, and a [reason] the
 * owner can act on.
 *
 * [reason] is English prose rather than a resource id because it is produced
 * by the same pure-Kotlin layer as the state machine (T-012 made the same call
 * for bind failures) and the service can only add Android strings around it.
 * It never contains a key, a port or a header value.
 */
data class BindRefusal(
    val bindMode: BindMode,
    val authMode: AuthMode,
    val code: RefusalCode,
    val reason: String,
)

/** Stable identifiers for the refusals. Never renumber or repurpose one. */
enum class RefusalCode {
    /** A non-local bind was requested with [AuthMode.NONE]. */
    NO_CREDENTIAL_FOR_NON_LOCAL_BIND,

    /** [AuthMode.API_KEY] was selected but no key is stored. */
    MISSING_API_KEY,

    /** [BindMode.EXTERNAL] was selected without a recorded confirmation. */
    EXTERNAL_CONSENT_MISSING,
}

/**
 * Where a refusal goes.
 *
 * A `fun interface` taking the refusal value, rather than a `LogWriter`, is
 * what keeps [ServerController] free of the logging component: the app hands
 * it an adapter that writes through the app logger, a test hands it a list.
 * The default is a no-op so a caller that does not care about the log does not
 * have to know this type exists.
 */
fun interface RefusalRecorder {
    fun record(refusal: BindRefusal)

    companion object {
        /** Discards every refusal. The default for a controller under test. */
        val NONE: RefusalRecorder = RefusalRecorder { }
    }
}

/** Lowercase name for logs and `/health`; never the address itself. */
val BindMode.label: String get() = name.lowercase()
