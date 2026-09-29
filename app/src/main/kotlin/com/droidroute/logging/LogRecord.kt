package com.droidroute.logging

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/**
 * One structured log record, byte-for-byte the shape that scripts/log-step.sh
 * writes (handbooks/05-logging-standard.md):
 *
 * `{"ts":...,"task":...,"actor":...,"level":...,"action":...,"target":...,"result":...[,"dur_ms":...],"extra":{}}`
 *
 * Serialisation is manual ([toJsonLine]) on purpose: field order matches the
 * shell record exactly and the shape is pinned by LogWriterTest against a
 * golden line. [extra] is a plain JsonObject — keys must never contain secret
 * values, and every free-text field is redacted in [LogJson.line] before
 * serialisation, never after.
 */
data class LogRecord(
    /** ISO-8601 with UTC offset, local timezone (`date -Iseconds` equivalent). */
    val ts: String,
    /** `T-0xx` or `chain`. */
    val task: String,
    /** `main` or the workstream name (`implement`, `verify`, `docs`). */
    val actor: String,
    val level: LogLevel,
    /** `read` | `write` | `edit` | `run` | `test` | `commit` | `push` | `decide` | `error`. */
    val action: String,
    /** File path, command, or endpoint. */
    val target: String,
    /** Short outcome (`created`, `pass`, `fail: timeout`, `skipped: no credentials`). */
    val result: String,
    /** Duration when meaningful, else omitted from the line entirely. */
    val durMs: Long? = null,
    /** Free-form object; keys must never contain secret values. */
    val extra: JsonObject = JsonObject(emptyMap()),
) {
    fun toJsonLine(): String = LogJson.line(this)

    companion object {
        /** Factory with the current time in the documented format. */
        fun now(
            task: String,
            actor: String = "main",
            level: LogLevel = LogLevel.INFO,
            action: String,
            target: String,
            result: String,
            durMs: Long? = null,
            extra: JsonObject = JsonObject(emptyMap()),
        ): LogRecord = LogRecord(
            ts = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            task = task,
            actor = actor,
            level = level,
            action = action,
            target = target,
            result = result,
            durMs = durMs,
            extra = extra,
        )
    }
}

/** Lowercase on the wire, matching the shell records. */
enum class LogLevel(val wire: String) {
    DEBUG("debug"),
    INFO("info"),
    WARN("warn"),
    ERROR("error"),
}

/**
 * Serialises [LogRecord]s to the exact shell line shape, applying the shared
 * [Redactor] to every free-text field before serialisation — never after.
 */
internal object LogJson {
    fun line(record: LogRecord): String = buildJsonObject {
        put("ts", record.ts)
        put("task", record.task)
        put("actor", record.actor)
        put("level", record.level.wire)
        put("action", record.action)
        put("target", Redactor.redact(record.target))
        put("result", Redactor.redact(record.result))
        record.durMs?.let { put("dur_ms", it) }
        put("extra", Redactor.redact(record.extra.toString()).let {
            Json.parseToJsonElement(it)
        })
    }.toString()

    private val Json = kotlinx.serialization.json.Json
}
