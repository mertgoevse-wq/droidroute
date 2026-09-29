package com.droidroute.logging

import kotlinx.serialization.Serializable

@Serializable
data class LogRecord(
    val ts: String, // ISO 8601
    val task: String, // T-0xx or "chain"
    val actor: String, // "main", "verify", "implementer", etc.
    val level: LogLevel,
    val action: String,
    val target: String,
    val result: String,
    val durMs: Long? = null,
    val extra: Map<String, JsonValue> = emptyMap()
)

enum class LogLevel {
    DEBUG, INFO, WARN, ERROR
}

@Serializable
data class TaskLog(
    val taskId: String,
    val records: List<LogRecord>,
    val startedAt: String,
    val finishedAt: String? = null,
    val status: TaskStatus = TaskStatus.RUNNING
)

enum class TaskStatus {
    RUNNING,
    PASSED,
    FAILED,
    BLOCKED
}

@Serializable
data class ChainLog(
    val records: List<LogRecord>
)

interface LogWriter {
    suspend fun write(record: LogRecord)
    suspend fun writeTask(task: TaskLog)
    suspend fun writeChain(record: LogRecord)
    suspend fun flush()
}

interface LogReader {
    suspend fun readTask(taskId: String): TaskLog?
    suspend fun readChain(): ChainLog?
    suspend fun readDaily(date: String): List<LogRecord>
}

object LogPaths {
    const val TASKS_DIR = "logs/tasks/"
    const val DAILY_DIR = "logs/daily/"
    const val CHAIN_FILE = "logs/chain.log"
    const val ARCHIVE_DIR = "logs/archive/"
}

/**
 * JSON value type for serialization - avoids Any type issues.
 */
@Serializable
sealed class JsonValue {
    @Serializable
    data class JsonString(val value: String) : JsonValue()
    @Serializable
    data class JsonNumber(val value: Double) : JsonValue()
    @Serializable
    data class JsonBoolean(val value: Boolean) : JsonValue()
    @Serializable
    object JsonNull : JsonValue()
    @Serializable
    data class JsonArray(val value: List<JsonValue>) : JsonValue()
    @Serializable
    data class JsonObject(val value: Map<String, JsonValue>) : JsonValue()

    companion object {
        fun string(s: String) = JsonString(s)
        fun number(n: Number) = JsonNumber(n.toDouble())
        fun boolean(b: Boolean) = JsonBoolean(b)
        fun nullValue() = JsonNull
        fun array(vararg values: JsonValue) = JsonArray(values.toList())
        fun objectOf(vararg pairs: Pair<String, JsonValue>) = JsonObject(pairs.toMap())
    }
}