package com.droidroute.logging

/**
 * Mirrors scripts/log-step.sh's sed redaction rules exactly (same keep-prefixes,
 * same `<redacted>` marker), so app and shell produce indistinguishable log lines.
 * Applied to every field before serialisation, never after.
 */
object Redactor {

    private val rules: List<Pair<Regex, String>> = listOf(
        // Key shapes: keep a short prefix for debugging, redact the rest.
        Regex("(sk-[A-Za-z0-9_-]{8})[A-Za-z0-9_-]+") to "$1<redacted>",
        Regex("(ghp_[A-Za-z0-9]{6})[A-Za-z0-9]+") to "$1<redacted>",
        Regex("(gho_[A-Za-z0-9]{6})[A-Za-z0-9]+") to "$1<redacted>",
        Regex("(AIza[A-Za-z0-9]{6})[A-Za-z0-9_-]+") to "$1<redacted>",
        Regex("(pplx-[A-Za-z0-9]{6})[A-Za-z0-9]+") to "$1<redacted>",
        // Authorization / x-api-key header values.
        Regex("((?:Authorization|authorization|x-api-key)[^,}]{0,20}:?[ \\t]*)[^\"\\s]{8,}") to "$1<redacted>",
        // JSON / query style assignments of secret-ish fields.
        Regex("\"?(api[_-]?key|token|password|secret)\"?[ :]*[:=][ :]*\"[^\"]{8,}\"") to "\"$1\":\"<redacted>\"",
    )

    /** Returns [text] with every credential-shaped value replaced by `<redacted>`. */
    fun redact(text: String): String {
        var out = text
        for ((pattern, replacement) in rules) {
            out = pattern.replace(out, replacement)
        }
        return out
    }
}
