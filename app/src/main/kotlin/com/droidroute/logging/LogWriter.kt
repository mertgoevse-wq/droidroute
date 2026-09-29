package com.droidroute.logging

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Coroutine-safe appender producing the exact shell record shape
 * (handbooks/05-logging-standard.md). Callers hand records to a [Channel] and
 * return immediately; a single writer coroutine drains it in order, so records
 * never interleave and callers never block on disk.
 *
 * `flush()` works through an ordered ack: because the channel is FIFO, the ack
 * for the sync marker implies every earlier record is already on disk. Only the
 * sync marker acks — a record ack would be ambiguous.
 */
class LogWriter(
    private val tasksDir: File,
    private val dailyDir: File,
    private val chainFile: File? = null,
) : AutoCloseable {

    private sealed interface Msg
    private class Rec(val record: LogRecord) : Msg
    private class Sync(val ack: Channel<Unit>) : Msg

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Msg>(capacity = Channel.UNLIMITED)

    private val writerJob = scope.launch {
        for (msg in queue) {
            when (msg) {
                is Rec -> writeInternal(msg.record)
                is Sync -> msg.ack.trySend(Unit)
            }
        }
    }

    /** Enqueues [record]; returns immediately (non-blocking by design). */
    fun log(record: LogRecord) {
        queue.trySend(Rec(record))
    }

    /** Convenience factory using the current time. */
    fun log(
        task: String,
        action: String,
        target: String,
        result: String,
        actor: String = "main",
        level: LogLevel = LogLevel.INFO,
        durMs: Long? = null,
    ) {
        log(LogRecord.now(task, actor, level, action, target, result, durMs))
    }

    /**
     * Blocks until every record enqueued before this call is on disk, or
     * [timeoutMs] elapses. Tests and shutdown only; call sites never wait.
     */
    fun flush(timeoutMs: Long = 5_000) {
        val ack = Channel<Unit>(1)
        queue.trySend(Sync(ack))
        runBlocking {
            withTimeout(timeoutMs) { ack.receive() }
        }
    }

    private fun writeInternal(record: LogRecord) {
        val line = LogJson.line(record)
        tasksDir.mkdirs()
        dailyDir.mkdirs()
        File(tasksDir, "${record.task}.log").appendText(line + "\n")
        File(dailyDir, record.ts.substringBefore("T") + ".log").appendText(line + "\n")
        chainFile?.appendText(line + "\n")
    }

    override fun close() {
        queue.close()
        writerJob.cancel()
    }
}
