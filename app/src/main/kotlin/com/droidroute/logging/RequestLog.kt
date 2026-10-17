package com.droidroute.logging

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject

/**
 * Builds the one log record each request produces (T-017).
 *
 * Privacy by construction, not by redaction alone:
 * - Only [LOGGED_HEADERS] are copied. `Authorization` and `x-api-key` are never
 *   in the allowlist, so a credential cannot enter the record at all. The
 *   [Redactor] still runs over every field as a second line of defence.
 * - Only the path is logged, never the query string: a query can carry a key.
 *
 * `attempts` is optional because provider attempts do not exist until routing
 * lands (phase 06). A missing value is omitted from the line, never invented.
 */
object RequestLog {
    const val TASK = "chain"
    const val ACTION = "request"

    private val LOGGED_HEADERS = setOf("content-type", "accept", "user-agent")

    fun record(
        requestId: String,
        method: String,
        path: String,
        status: Int,
        durMs: Long,
        headers: Map<String, String>,
        attempts: Int? = null,
    ): LogRecord {
        val safeHeaders = headers
            .filterKeys { it.lowercase() in LOGGED_HEADERS }
            .mapKeys { it.key.lowercase() }
        val extra = buildJsonObject {
            put("request_id", JsonPrimitive(requestId))
            attempts?.let { put("attempts", JsonPrimitive(it)) }
            put("headers", buildJsonObject {
                safeHeaders.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
            })
        }
        return LogRecord.now(
            task = TASK,
            actor = "main",
            level = if (status >= 500) LogLevel.ERROR else LogLevel.INFO,
            action = ACTION,
            target = "$method ${path.substringBefore('?')}",
            result = "status=$status",
            durMs = durMs,
            extra = extra,
        )
    }
}
