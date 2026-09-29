package com.droidroute.provider

import com.droidroute.protocol.Capability
import com.droidroute.protocol.ModelId
import com.droidroute.protocol.ModelInfo
import com.droidroute.protocol.ProviderId
import kotlinx.serialization.Serializable

@Serializable
data class ProviderManifest(
    val id: ProviderId,
    val name: String,
    val baseUrl: String,
    val format: String, // "openai", "anthropic", "gemini", "custom"
    val authType: AuthType,
    val models: List<ModelInfo>,
    val capabilities: Capability,
    val tier: ProviderTier = ProviderTier.CUSTOM,
    val version: String = "1.0"
)

enum class AuthType {
    BEARER_TOKEN,
    API_KEY_HEADER,
    OAUTH2,
    NONE
}

enum class ProviderTier {
    TIER_1_FREE,
    TIER_2_MAJOR,
    TIER_3_CUSTOM,
    CUSTOM
}

interface ProviderAdapter {
    val manifest: ProviderManifest
    suspend fun chat(request: ChatRequest): ChatResponse
    suspend fun stream(request: ChatRequest): kotlinx.coroutines.flow.Flow<StreamChunk>
    suspend fun healthCheck(): HealthStatus
}

@Serializable
data class ChatRequest(
    val model: String,
    val messages: List<Message>,
    val temperature: Double? = null,
    val maxTokens: Int? = null,
    val stream: Boolean = false,
    val tools: List<Tool>? = null,
    val toolChoice: ToolChoice? = null,
    val responseFormat: ResponseFormat? = null
)

@Serializable
data class Message(
    val role: String,
    val content: JsonValue,
    val name: String? = null,
    val toolCalls: List<ToolCall>? = null,
    val toolCallId: String? = null
)

@Serializable
data class ChatResponse(
    val id: String,
    val model: String,
    val choices: List<Choice>,
    val usage: com.droidroute.protocol.Usage? = null
)

@Serializable
data class Choice(
    val index: Int,
    val message: Message,
    val finishReason: String? = null
)

@Serializable
data class Tool(
    val `type`: String = "function",
    val function: Function
)

@Serializable
data class Function(
    val name: String,
    val description: String? = null,
    val parameters: JsonValue
)

enum class ToolChoice {
    AUTO, NONE, REQUIRED
}

@Serializable
data class ResponseFormat(
    val `type`: String = "text",
    val jsonSchema: JsonValue? = null
)

@Serializable
data class ToolCall(
    val id: String,
    val `type`: String = "function",
    val function: FunctionCall
)

@Serializable
data class FunctionCall(
    val name: String,
    val arguments: String
)

@Serializable
data class StreamChunk(
    val format: String,
    val requestId: String,
    val chunkIndex: Int,
    val content: String,
    val isFinal: Boolean = false,
    val usage: com.droidroute.protocol.Usage? = null
)

@Serializable
data class HealthStatus(
    val healthy: Boolean,
    val latencyMs: Long,
    val error: String? = null
)

/**
 * Key pool entry for a provider.
 */
@Serializable
data class KeyPoolEntry(
    val providerId: ProviderId,
    val keyId: String,
    val keyHash: String, // first5••••last5 for display
    val isActive: Boolean = true,
    val quotaUsed: Long = 0,
    val quotaLimit: Long = Long.MAX_VALUE,
    val resetTimeMs: Long = 0,
    val consecutiveErrors: Int = 0,
    val lastUsedMs: Long = 0
)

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