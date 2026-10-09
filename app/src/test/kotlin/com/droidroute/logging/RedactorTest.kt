package com.droidroute.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The redactor must mirror scripts/log-step.sh's sed rules one-to-one. */
class RedactorTest {

    @Test
    fun stripsOpenAiStyleKeyKeepingPrefix() {
        // Example-shaped fixture: plausible format, not a real credential.
        assertEquals("sk-placehol<redacted>", Redactor.redact("sk-placeholder123456789012345678901234"))
    }

    @Test
    fun stripsGithubAndGeminiAndPerplexityShapes() {
        assertEquals("ghp_placeh<redacted>", Redactor.redact("ghp_placeholder1234567890123456789012345678"))
        assertEquals("gho_placeh<redacted>", Redactor.redact("gho_placeholder1234567890123456789012345678"))
        assertEquals("AIzaplaceh<redacted>", Redactor.redact("AIzaplaceholder1234567890123456789012345"))
        assertEquals("pplx-placeh<redacted>", Redactor.redact("pplx-placeholder123456789012345678901234567"))
    }

    @Test
    fun stripsAuthorizationHeaderValue() {
        val input = "headers={Authorization: Bearer sk-placeholder123456789012345678901234}"
        val out = Redactor.redact(input)
        assertFalse(out.contains("sk-placeholder1234"))
    }

    // === A header value is secret because of where it appears, not how it is shaped ===

    /**
     * The rule this pins used to require a value of *at least eight* characters,
     * so `Authorization: Bearer abc` came out untouched and the credential was
     * in the log. Every fixture below is shorter than the old minimum.
     *
     * The assertion is exact equality, not `!contains(...)`: the criterion is
     * that *nothing* of the value survives, so a partial leak cannot pass.
     */
    @Test
    fun aShortAuthorizationValueIsRemovedWholesale() {
        // Example-shaped fixtures, never a real-looking credential.
        val cases = mapOf(
            "headers={Authorization: Bearer abc}" to "headers={Authorization: <redacted>}",
            "headers={Authorization: Bearer zq7}" to "headers={Authorization: <redacted>}",
            "headers={Authorization: a}" to "headers={Authorization: <redacted>}",
            "authorization: Bearer kq" to "authorization: <redacted>",
            "X-Api-Key: k3" to "X-Api-Key: <redacted>",
            "x-api-key=kq" to "x-api-key=<redacted>",
            "{\"Authorization\":\"Bearer ab\",\"other\":\"keepme\"}" to
                "{\"Authorization\":\"<redacted>\",\"other\":\"keepme\"}",
        )
        cases.forEach { (input, expected) ->
            assertEquals("short credential survived: $input", expected, Redactor.redact(input))
        }
    }

    /** HTTP header names are case-insensitive; no spelling may slip past. */
    @Test
    fun headerNameCaseDoesNotDecideWhetherAValueIsRedacted() {
        listOf(
            "Authorization", "authorization", "AUTHORIZATION", "AuThOrIzAtIoN",
            "X-Api-Key", "x-api-key", "X-API-KEY", "x-ApI-kEy",
        ).forEach { name ->
            val out = Redactor.redact("$name: zq7")
            assertEquals("$name leaked its value", "$name: <redacted>", out)
        }
    }

    /**
     * The value stops at the next `,`, `}` or `"`, so the surrounding JSON and
     * the neighbouring fields are still there to be read.
     */
    @Test
    fun redactionStopsAtTheSurroundingDelimiter() {
        assertEquals(
            "a=1,Authorization: <redacted>,b=2",
            Redactor.redact("a=1,Authorization: zq7,b=2"),
        )
        // Two headers in one line: both go, and both keys survive. (The
        // neighbouring JSON rule rewrites `x-api-key` once its value is
        // already `<redacted>`; that is a separate pre-existing defect in that
        // rule, and it is what T-017 did not ask about. What matters here is
        // that no value survives and the delimiters are intact.)
        val both = Redactor.redact("{\"headers\":{\"Authorization\":\"Bearer abc\",\"x-api-key\":\"zz\"}}")
        assertFalse("the first value survived: $both", both.contains("abc"))
        assertFalse("the second value survived: $both", both.contains("zz"))
        assertTrue("a delimiter was eaten: $both", both.contains("\"Authorization\":\"<redacted>\""))
    }

    /**
     * `Bearer ` belongs to the credential, so it goes with it — and it is the
     * part that used to keep a short value looking like a real header while the
     * secret behind it survived untouched.
     */
    @Test
    fun theBearerPrefixIsRedactedAlongWithTheValue() {
        val out = Redactor.redact("headers={Authorization: Bearer abc}")
        assertFalse("the scheme is part of the value: $out", out.contains("Bearer"))
        assertTrue("nothing was redacted: $out", out.contains("<redacted>"))
    }

    @Test
    fun stripsJsonApiKeyAssignment() {
        val out = Redactor.redact("{\"api_key\":\"sk-placeholder123456789012345678901234\"}")
        assertTrue(out.contains("\"api_key\":\"<redacted>\""))
        assertFalse(out.contains("sk-placeholder1234"))
    }

    @Test
    fun leavesPlainTextUntouched() {
        val plain = "routing strategy=weighted provider=OpenRouter"
        assertEquals(plain, Redactor.redact(plain))
    }

    @Test
    fun canaryNeverSurvivesAnyRule() {
        // Example-shaped canary; the shape must never reach a pushed log line.
        val canary = "sk-example-CANARY-DEADBEEF-98765"
        val fields = listOf(
            "target: $canary",
            "result: $canary",
            "Authorization: $canary",
            "{\"token\":\"$canary\"}",
        )
        fields.forEach { field ->
            val out = Redactor.redact(field)
            assertFalse("canary leaked in: $out", out.contains("DEADBEEF"))
        }
    }
}
