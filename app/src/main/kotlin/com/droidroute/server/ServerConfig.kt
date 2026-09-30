package com.droidroute.server

/**
 * How the gateway is reachable. The distinction is not cosmetic: only [LOCAL]
 * binds a loopback address, and every other mode is an exposure decision the
 * owner has to be able to see.
 *
 * docs/05-security.md names three modes and T-014 encodes them:
 *
 * | Mode | Address | Auth floor | Consent |
 * |---|---|---|---|
 * | [LOCAL] | `127.0.0.1` | any auth mode | not needed |
 * | [LAN] | `0.0.0.0` | API key or OAuth | not needed |
 * | [EXTERNAL] | `0.0.0.0` | API key or OAuth | required, recorded |
 *
 * [LAN] and [EXTERNAL] share an address; they differ in what the owner is
 * promising. LAN is the laptop on the same wifi, external is a tunnel or
 * tailnet and is the mode that can be reached from outside the house. Keeping
 * them as two enum values (rather than one "network" flag) is what lets the UI
 * ask for consent only where consent means something, and what lets `/health`
 * tell the owner which of the two is live.
 */
enum class BindMode(val host: String) {
    LOCAL("127.0.0.1"),
    LAN("0.0.0.0"),
    EXTERNAL("0.0.0.0"),
    ;

    /** True for every mode that puts a listening socket on a routable address. */
    val isNonLocal: Boolean get() = this != LOCAL

    companion object {
        const val LOCAL_HOST = "127.0.0.1"
        const val ANY_HOST = "0.0.0.0"
    }
}

/**
 * How a client proves who it is, from docs/05-security.md.
 *
 * [NONE] is only reachable on a [BindMode.LOCAL] bind — that combination is
 * the whole point of the auth floor, and it is the default for a fresh install.
 */
enum class AuthMode {
    /** No header required. Localhost only. */
    NONE,

    /** `Authorization: Bearer <key>` or `x-api-key: <key>`, generated in-app. */
    API_KEY,

    /** Short-lived tokens from a device/browser flow, default 24 h. */
    OAUTH,
}

/**
 * Everything needed to bring the gateway up, and the complete input to
 * [BindPolicy.evaluate] — the floor is decided from this value alone, so there
 * is no way to start a server that was not fully described here.
 *
 * [externalConsent] is the owner's recorded confirmation (the checkbox from
 * docs/05-security.md). It is a field of the *config* rather than a UI
 * concern on purpose: consent that is not part of what the server is asked to
 * do is consent a later refactor can drop. It is persisted by
 * `ExternalConsentStore` and read back before every start.
 */
data class ServerConfig(
    val port: Int = 8787,
    val bindMode: BindMode = BindMode.LOCAL,
    val authMode: AuthMode = AuthMode.NONE,
    /** The bearer value for [AuthMode.API_KEY]. Never logged, never persisted in plain text. */
    val apiKey: String? = null,
    /** Only meaningful for [BindMode.EXTERNAL]; see [BindPolicy]. */
    val externalConsent: Boolean = false,
) {
    /**
     * True when every request has to carry a credential. This is the
     * request-time half of the floor; T-015 implements the gate that enforces
     * it, and it reads this one definition rather than re-deriving it from the
     * key's presence — an [AuthMode.API_KEY] bind with a missing key is
     * refused at start (T-014) and therefore never reaches the gate.
     */
    fun requireAuth(): Boolean = authMode != AuthMode.NONE

    /** True when [AuthMode.API_KEY] has an actual key to check against. */
    val hasApiKey: Boolean get() = !apiKey.isNullOrBlank()
}

/**
 * Keys for DataStore preferences - actual DataStore integration in T-005.
 */
object ServerConfigKeys {
    const val PORT = "server_port"
    const val BIND_MODE = "server_bind_mode"
    const val API_KEY = "server_api_key"
    const val AUTH_MODE = "server_auth_mode"
    const val EXTERNAL_CONSENT = "server_external_consent"
}
