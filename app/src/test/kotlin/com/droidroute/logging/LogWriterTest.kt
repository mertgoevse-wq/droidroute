package com.droidroute.logging

import java.io.File
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Verification workstream for T-008: format conformance against the shell
 * golden record, redaction of a planted key, non-blocking writes, ordering.
 */
class LogWriterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun newWriter(): LogWriter =
        LogWriter(tmp.newFolder("tasks"), tmp.newFolder("daily"))

    /**
     * Golden record exactly as scripts/log-step.sh would emit it
     * (handbooks/05-logging-standard.md, field order and value shapes included).
     */
    private fun shellGoldenLine(): String =
        "{\"ts\":\"2026-09-28T16:41:07+02:00\",\"task\":\"T-042\",\"actor\":\"implement\"," +
            "\"level\":\"info\",\"action\":\"write\"," +
            "\"target\":\"app/src/main/kotlin/com/droidroute/routing/QuotaLedger.kt\"," +
            "\"result\":\"created\",\"dur_ms\":812,\"extra\":{}}"

    @Test
    fun appRecordHasIdenticalKeysAndValueShapesAsShellRecord() {
        val app = LogRecord(
            ts = "2026-09-28T16:41:07+02:00",
            task = "T-042",
            actor = "implement",
            level = LogLevel.INFO,
            action = "write",
            target = "app/src/main/kotlin/com/droidroute/routing/QuotaLedger.kt",
            result = "created",
            durMs = 812,
        ).toJsonLine()

        val goldenKeys = shellGoldenLine().split(",").map { it.substringBefore(":").trim('"', '{') }
        val appKeys = app.split(",").map { it.substringBefore(":").trim('"', '{') }

        assertEquals("key sequence differs from shell record", goldenKeys, appKeys)

        // Value shapes: booleans absent, dur_ms numeric, level lowercase, extra object.
        assertTrue(app.contains("\"dur_ms\":812"))
        assertFalse(app.contains("\"durMs\""))
        assertTrue(app.contains("\"level\":\"info\""))
        assertTrue(app.endsWith("\"extra\":{}}"))
    }

    @Test
    fun plantedKeyIsStrippedFromEveryField() = runBlocking {
        val writer = newWriter()
        writer.log(
            LogRecord.now(
                task = "T-042",
                actor = "implement",
                level = LogLevel.INFO,
                action = "run",
                target = "curl -H \"Authorization: sk-placeholder123456789012345678901234\" https://example.invalid",
                result = "pass",
            ),
        )
        writer.flush()
        val line = File(tmp.root, "tasks/T-042.log").readText()

        // The criterion: the planted key value must not survive in any field.
        // Both shell and app keep a short debug prefix and may compose artifacts
        // when rules overlap (ordered sed semantics) — the full value never does.
        assertFalse("planted key leaked: $line", line.contains("sk-placeholder123456789012345678901234"))
        assertTrue("nothing was redacted: $line", line.contains("<redacted>"))
        writer.close()
    }

    /**
     * T-017 regression: a *short* credential planted in an `Authorization`
     * header must leave no trace in a serialised log line.
     *
     * The redactor used to require eight characters, so `Bearer abc` — which
     * is a perfectly ordinary, and perfectly secret, header value — survived
     * into the file. The criterion is checked against the whole line, field by
     * field, rather than by a substring spot check.
     */
    @Test
    fun aShortCredentialIsAbsentFromTheSerialisedLine() = runBlocking {
        val writer = newWriter()
        // Example-shaped fixture: plausible header, no real credential.
        val secret = "abc"
        writer.log(
            LogRecord.now(
                task = "T-042",
                actor = "implement",
                level = LogLevel.INFO,
                action = "run",
                target = "curl -H \"Authorization: Bearer $secret\" https://example.invalid",
                result = "Authorization: Bearer $secret rejected",
            ),
        )
        writer.flush()
        val line = File(tmp.root, "tasks/T-042.log").readText()

        // The credential itself is gone from every field…
        assertFalse("short credential leaked: $line", line.contains("Bearer $secret"))
        assertFalse("short credential leaked: $line", line.contains(":$secret"))
        // The surrounding structure is still intact, so the record still
        // reads as the record it claims to be. (trimEnd: the file ends the line
        // with a newline, which is not part of the record.)
        assertTrue("the line lost its shape: $line", line.trimEnd().endsWith("\"extra\":{}}"))
        assertTrue("nothing was redacted: $line", line.contains("<redacted>"))
        assertTrue("the target was lost: $line", line.contains("https://example.invalid"))
        writer.close()
    }

    /** The same criterion for the `x-api-key` header shape. */
    @Test
    fun aShortApiKeyHeaderIsAbsentFromTheSerialisedLine() = runBlocking {
        val writer = newWriter()
        val secret = "zq7"
        writer.log(
            LogRecord.now(
                task = "T-042",
                actor = "implement",
                level = LogLevel.INFO,
                action = "run",
                target = "headers={x-api-key: $secret, accept: json}",
                result = "pass",
            ),
        )
        writer.flush()
        val line = File(tmp.root, "tasks/T-042.log").readText()

        assertFalse("short api key leaked: $line", line.contains(secret))
        // The neighbouring field survives — redaction stops at the delimiter.
        assertTrue("redaction ate the delimiter: $line", line.contains("accept: json"))
        assertTrue("nothing was redacted: $line", line.contains("<redacted>"))
        writer.close()
    }

    @Test
    fun writesDoNotBlockTheCaller() = runBlocking {
        val writer = newWriter()
        // Warm-up outside the measurement window: first-call JIT/coroutine-machinery
        // cost is not what the non-blocking guarantee is about.
        repeat(50) { i -> writer.log(LogRecord.now("T-042", "main", LogLevel.INFO, "write", "warmup-$i", "created")) }
        writer.flush()

        val start = System.nanoTime()
        repeat(1_000) { i ->
            writer.log(LogRecord.now("T-042", "main", LogLevel.INFO, "write", "file-$i", "created"))
        }
        val enqueueNanos = System.nanoTime() - start
        writer.flush()
        writer.close()

        // Enqueueing must stay in the in-memory range (tens of µs/call on this
        // device). A synchronous disk write per call would jump to milliseconds —
        // far beyond the threshold — so the assertion still trips on real blocking.
        val perCallNanos = enqueueNanos / 1_000
        assertTrue("log() blocked the caller: $perCallNanos ns/call", perCallNanos < 250_000)

        val lines = File(tmp.root, "tasks/T-042.log").readLines()
        assertEquals("all records must be written after flush", 1_050, lines.size)
    }

    @Test
    fun recordsKeepTheirOrder() = runBlocking {
        val writer = newWriter()
        repeat(50) { i -> writer.log(LogRecord.now("T-042", "main", LogLevel.INFO, "write", "seq-$i", "created")) }
        writer.flush()
        writer.close()

        val targets = File(tmp.root, "tasks/T-042.log").readLines()
            .map { it.substringAfter("\"target\":\"").substringBefore("\"") }
        assertEquals((0..49).map { "seq-$it" }, targets)
    }

    @Test
    fun dailyAndTaskFilesAreBothWritten() = runBlocking {
        val writer = newWriter()
        writer.log(LogRecord.now("T-042", "main", LogLevel.INFO, "test", "daily-check", "pass"))
        writer.flush()
        writer.close()

        val taskFile = File(tmp.root, "tasks/T-042.log")
        val daily = File(tmp.root, "daily").listFiles()?.firstOrNull()
        assertTrue(taskFile.exists())
        assertTrue(daily != null && daily.length() > 0)
        // Same record, same shape, in both files.
        assertEquals(taskFile.readText(), daily!!.readText())
    }

    @Test
    fun extraObjectSurvivesRoundTrip() {
        val record = LogRecord.now(
            task = "chain", actor = "main", level = LogLevel.INFO,
            action = "decide", target = "strategy", result = "chosen",
        ).copy(extra = kotlinx.serialization.json.JsonObject(mapOf("why" to JsonPrimitive("latency"))))
        val line = record.toJsonLine()
        assertTrue(line.contains("\"extra\":{\"why\":\"latency\"}"))
    }
}
