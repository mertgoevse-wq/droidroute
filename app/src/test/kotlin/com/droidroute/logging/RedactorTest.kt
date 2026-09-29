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
