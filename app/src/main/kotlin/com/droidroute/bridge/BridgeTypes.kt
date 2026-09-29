package com.droidroute.bridge

import kotlinx.serialization.Serializable

@Serializable
data class TermuxCommand(
    val id: String,
    val command: String,
    val args: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val workingDir: String? = null,
    val timeoutMs: Long = 30000
)

@Serializable
data class TermuxResult(
    val id: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val durationMs: Long,
    val success: Boolean
)

@Serializable
data class BridgeConfig(
    val termuxPackage: String = "com.termux",
    val debianPath: String = "/data/data/com.termux/files/home/debian",
    val intentAction: String = "com.termux.RUN_COMMAND",
    val httpFallbackUrl: String = "http://127.0.0.1:8788",
    val defaultTimeoutMs: Long = 60000
)

interface TermuxBridge {
    suspend fun execute(command: TermuxCommand): TermuxResult
    suspend fun isAvailable(): Boolean
    suspend fun getVersion(): String
}

interface DebianBridge {
    suspend fun execute(command: String): TermuxResult
    suspend fun startLlamaCpp(config: LlamaCppConfig): BridgeResult
    suspend fun stopProcess(pid: Int): Boolean
    suspend fun isRunning(pid: Int): Boolean
}

@Serializable
data class LlamaCppConfig(
    val modelPath: String,
    val host: String = "127.0.0.1",
    val port: Int = 0,
    val ctxSize: Int = 4096,
    val nGpuLayers: Int = -1,
    val nThreads: Int = 4,
    val mlock: Boolean = false,
    val extraArgs: List<String> = emptyList()
)

@Serializable
data class BridgeResult(
    val success: Boolean,
    val port: Int?,
    val pid: Int?,
    val error: String?
)

/**
 * Intent extras for Termux RUN_COMMAND.
 */
object TermuxIntent {
    const val EXTRA_COMMAND = "com.termux.RUN_COMMAND_COMMAND"
    const val EXTRA_ARGS = "com.termux.RUN_COMMAND_ARGS"
    const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    const val EXTRA_ENV = "com.termux.RUN_COMMAND_ENV"
    const val EXTRA_TIMEOUT = "com.termux.RUN_COMMAND_TIMEOUT"
    const val EXTRA_CALLBACK = "com.termux.RUN_COMMAND_CALLBACK"
}