package com.droidroute.vault

/**
 * Fixed mask format from docs/05-security.md:
 *
 * - Longer than 12 characters: first 5 + `••••` + last 5 (`first5••••last5`).
 * - 12 characters or fewer: first 3 + `••••` — the bullet run is fixed, never
 *   length-proportional, so a short key cannot be reconstructed from its mask.
 */
object Masking {
    const val BULLET_RUN: String = "••••"
    private const val LONG_KEY_THRESHOLD = 12
    private const val VISIBLE_ENDS = 5
    private const val VISIBLE_SHORT_START = 3

    fun mask(key: String): String = when {
        key.isEmpty() -> BULLET_RUN
        key.length > LONG_KEY_THRESHOLD ->
            key.take(VISIBLE_ENDS) + BULLET_RUN + key.takeLast(VISIBLE_ENDS)
        else -> key.take(VISIBLE_SHORT_START) + BULLET_RUN
    }
}
