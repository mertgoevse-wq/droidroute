package com.droidroute.local

import kotlinx.serialization.Serializable

@Serializable
data class LocalModel(
    val id: String,
    val name: String,
    val path: String,
    val format: ModelFormat,
    val quantization: String,
    val sizeBytes: Long,
    val contextWindow: Int,
    val capabilities: LocalCapabilities,
    val license: String,
    val checksum: String,
    val deviceFitScore: Int, // 0-100
    val source: ModelSource
)

enum class ModelFormat {
    GGUF,
    ONNX,
    SAFETENSORS
}

@Serializable
data class LocalCapabilities(
    val chat: Boolean = true,
    val completion: Boolean = true,
    val embedding: Boolean = false,
    val vision: Boolean = false,
    val audio: Boolean = false
)

enum class ModelSource {
    TERMUX_PACKAGE,
    DEBIAN_BUILD,
    UPSTREAM_PREBUILT,
    MANUAL
}

@Serializable
data class LlamaCppConfig(
    val modelPath: String,
    val host: String = "127.0.0.1",
    val port: Int = 0, // 0 = auto-assign
    val ctxSize: Int = 4096,
    val nGpuLayers: Int = -1, // -1 = all
    val nThreads: Int = 4,
    val mlock: Boolean = false,
    val noMmap: Boolean = false,
    val extraArgs: List<String> = emptyList()
)

@Serializable
data class RuntimeProcess(
    val modelId: String,
    val processId: Int,
    val port: Int,
    val pid: Int,
    val startTimeMs: Long,
    val memoryMb: Long,
    val status: ProcessStatus
)

enum class ProcessStatus {
    STARTING,
    RUNNING,
    STOPPING,
    STOPPED,
    CRASHED
}

interface LocalModelManager {
    suspend fun startModel(config: LlamaCppConfig): RuntimeProcess
    suspend fun stopModel(modelId: String): Boolean
    suspend fun getStatus(modelId: String): RuntimeProcess?
    suspend fun listRunning(): List<RuntimeProcess>
    suspend fun discoverModels(): List<LocalModel>
    suspend fun estimateMemory(model: LocalModel): Long // bytes
}