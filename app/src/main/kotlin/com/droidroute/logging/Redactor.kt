package com.droidroute.logging

/**
 * Mirrors scripts/log-step.sh's sed redaction rules exactly (same keep-prefixes,
 * same `<redacted>` marker), so app and shell produce indistinguishable log lines.
 * Applied to every field before serialisation, never after.
 */
object Redactor {

    /**
     * Header names the auth rules match, case-insensitively.
     *
     * HTTP header names are case-insensitive and clients send them in whatever
     * case they like — `AUTHORIZATION:` must not slip past. Kotlin has
     * `RegexOption.IGNORE_CASE`, but the mirror rule in scripts/log-step.sh is
     * POSIX ERE, which has no inline flag, so the spelling is spelled out here
     * instead. Both engines then match the same set.
     */
    private const val AUTH_HEADER_NAME =
        "[Aa][Uu][Tt][Hh][Oo][Rr][Ii][Zz][Aa][Tt][Ii][Oo][Nn]|[Xx]-[Aa][Pp][Ii]-[Kk][Ee][Yy]"

    private val rules: List<Pair<Regex, String>> = listOf(
        // Key shapes: keep a short prefix for debugging, redact the rest.
        Regex("(sk-[A-Za-z0-9_-]{8})[A-Za-z0-9_-]+") to "$1<redacted>",
        Regex("(ghp_[A-Za-z0-9]{6})[A-Za-z0-9]+") to "$1<redacted>",
        Regex("(gho_[A-Za-z0-9]{6})[A-Za-z0-9]+") to "$1<redacted>",
        Regex("(AIza[A-Za-z0-9]{6})[A-Za-z0-9_-]+") to "$1<redacted>",
        Regex("(pplx-[A-Za-z0-9]{6})[A-Za-z0-9]+") to "$1<redacted>",
        // Authorization / x-api-key header values.
        //
        // The value is an arbitrary string: it is not guaranteed to match a
        // provider key shape, and it is not guaranteed to be long. A `{8,}`
        // minimum (the old rule) let a short credential straight through — an
        // `Authorization` value is secret because of *where* it appears, not
        // because of how it is shaped, so the whole value goes, `Bearer `
        // prefix included, whatever its length.
        //
        // The separator is required. Without it the rule matched the word
        // "Authorization" in ordinary prose ("checked Authorization header
        // present") and ate the rest of the sentence, which is not a value,
        // and in doing so it hides the very line it was meant to protect.
        //
        // The value runs up to the next `,`, `}` or newline so the
        // surrounding JSON and delimiters survive. Quotes and backslashes
        // are skipped after the separator because the shell mirror runs over
        // the *assembled* record, where a field's quotes are escaped.
        Regex("""(($AUTH_HEADER_NAME)["\\]*[ \t]*[:=][ \t]*["\\]*)[^",}\n]+""") to "$1<redacted>",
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
