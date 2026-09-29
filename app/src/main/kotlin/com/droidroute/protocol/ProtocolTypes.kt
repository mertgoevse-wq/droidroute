package com.droidroute.protocol

import kotlinx.serialization.Serializable

/**
 * Wire format dialects supported by DroidRoute.
 */
enum class WireFormat {
    OPENAI,
    ANTHROPIC,
    GEMINI,
    DROIDROUTE_NATIVE
}

/**
 * Base request envelope - implemented by format-specific types.
 */
sealed interface RequestEnvelope {
    val format: WireFormat
    val requestId: String
}

/**
 * Base response envelope - implemented by format-specific types.
 */
sealed interface ResponseEnvelope {
    val format: WireFormat
    val requestId: String
}

/**
 * Streaming chunk for SSE responses.
 */
@Serializable
data class StreamChunk(
    val format: WireFormat,
    val requestId: String,
    val chunkIndex: Int,
    val content: String,
    val isFinal: Boolean = false,
    val usage: Usage? = null
)

/**
 * Token usage information.
 */
@Serializable
data class Usage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val cacheReadTokens: Int = 0,
    val cacheWriteTokens: Int = 0
)

/**
 * Error response structure.
 */
@Serializable
data class ErrorResponse(
    val format: WireFormat,
    val requestId: String,
    val code: String,
    val message: String,
    val statusCode: Int,
    val provider: String? = null,
    val retryAfterSeconds: Int? = null
)

/**
 * Model identifier used across formats.
 */
@Serializable
data class ModelId(
    val providerId: String,
    val modelName: String
) {
    override fun toString() = "$providerId/$modelName"
}

/**
 * Provider identifier.
 */
@Serializable
data class ProviderId(val value: String) {
    override fun toString() = value
}

/**
 * Request identifier for tracing.
 */
@Serializable
data class RequestId(val value: String) {
    companion object {
        fun generate(): RequestId = RequestId(java.util.UUID.randomUUID().toString())
    }
    override fun toString() = value
}

/**
 * Capability flags for models/providers.
 */
@Serializable
data class Capability(
    val streaming: Boolean = false,
    val tools: Boolean = false,
    val vision: Boolean = false,
    val audio: Boolean = false,
    val jsonMode: Boolean = false,
    val parallelToolCalls: Boolean = false
)

/**
 * Model metadata discovered from providers.
 */
@Serializable
data class ModelInfo(
    val id: ModelId,
    val displayName: String,
    val capabilities: Capability,
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null,
    val pricing: Pricing? = null
)

/**
 * Pricing information (USD per 1M tokens).
 */
@Serializable
data class Pricing(
    val inputPerMillion: Double,
    val outputPerMillion: Double,
    val cacheReadPerMillion: Double? = null,
    val cacheWritePerMillion: Double? = null
)