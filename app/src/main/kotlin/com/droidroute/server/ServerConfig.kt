package com.droidroute.server

import kotlinx.serialization.Serializable

@Serializable
data class ServerConfig(
    val port: Int = 8787,
    val bindMode: BindMode = BindMode.LOCAL,
    val apiKey: String? = null
) {
    fun requireAuth(): Boolean = apiKey != null && apiKey.isNotBlank()
}

enum class BindMode {
    LOCAL,      // 127.0.0.1 only
    EXTERNAL    // 0.0.0.0 (requires API key)
}

/**
 * Keys for DataStore preferences - actual DataStore integration in T-005.
 */
object ServerConfigKeys {
    const val PORT = "server_port"
    const val BIND_MODE = "server_bind_mode"
    const val API_KEY = "server_api_key"
}