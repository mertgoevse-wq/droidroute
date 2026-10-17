package com.droidroute.server

/** One provider row as read from storage, reduced to what startup needs. */
data class StoredProvider(val id: String, val enabled: Boolean)

/**
 * What the server starts with, and what startup had to repair to get there.
 *
 * [notes] is one sentence per repaired or disabled entry. The service writes
 * each as a warn record and the summary as the start record, so a restart that
 * changed something is never silent.
 */
data class StartupSnapshot(
    val config: ServerConfig,
    val providerCount: Int,
    val notes: List<String>,
) {
    companion object {
        /**
         * Resolves the stored state into a config, before any socket is opened.
         *
         * Repairs, never failures: a corrupted value is replaced by its safe
         * default and reported. The one thing this does not decide is whether
         * the combination is allowed — that stays with [BindPolicy] at start, so
         * the floor has a single definition.
         *
         * @param knownProviderIds ids the provider registry can actually serve.
         *   Enabled rows outside this set are disabled, not started. Until the
         *   registry exists (phase 02) the caller passes an empty set.
         */
        fun build(
            storedPort: Int?,
            storedBindMode: String?,
            storedAuthMode: String?,
            consent: Boolean,
            providers: List<StoredProvider>,
            knownProviderIds: Set<String>,
        ): StartupSnapshot {
            val notes = mutableListOf<String>()
            val defaults = ServerConfig()

            val port = when {
                storedPort == null -> defaults.port
                PortAllocator.validate(storedPort) is PortAllocator.Validation.Invalid -> {
                    notes += "stored port $storedPort is out of range; using ${defaults.port}"
                    defaults.port
                }
                else -> storedPort
            }

            val bindMode = parseName(storedBindMode, BindMode.entries, defaults.bindMode, "bind mode", notes)
            val authMode = parseName(storedAuthMode, AuthMode.entries, defaults.authMode, "auth mode", notes)

            var restored = 0
            for (row in providers) {
                if (!row.enabled) continue
                if (row.id in knownProviderIds) {
                    restored++
                } else {
                    notes += "provider ${row.id} is enabled but unknown to the registry; disabled"
                }
            }

            return StartupSnapshot(
                config = ServerConfig(
                    port = port,
                    bindMode = bindMode,
                    authMode = authMode,
                    externalConsent = consent,
                ),
                providerCount = restored,
                notes = notes,
            )
        }

        /** Maps a stored name to a value, or to [fallback] with a note when it is not one. */
        private fun <T : Enum<T>> parseName(
            raw: String?,
            values: List<T>,
            fallback: T,
            label: String,
            notes: MutableList<String>,
        ): T {
            if (raw == null) return fallback
            val parsed = values.firstOrNull { it.name == raw }
            if (parsed == null) notes += "stored $label '$raw' is not valid; using ${fallback.name}"
            return parsed ?: fallback
        }
    }
}
