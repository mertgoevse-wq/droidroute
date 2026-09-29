package com.droidroute.mcp

import kotlinx.serialization.Serializable

@Serializable
data class McpServerConfig(
    val id: String,
    val name: String,
    val transport: McpTransport,
    val command: String?, // for stdio
    val args: List<String>?, // for stdio
    val url: String?, // for http/sse
    val headers: Map<String, String>?, // for http/sse
    val env: Map<String, String>?,
    val enabled: Boolean = true,
    val source: String, // "claude", "freebuff", "cursor", "manual"
    val lastStatus: McpServerStatus = McpServerStatus.UNKNOWN,
    val tools: List<McpTool> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

enum class McpTransport {
    STDIO,
    HTTP,
    SSE
}

enum class McpServerStatus {
    UNKNOWN,
    CONNECTED,
    DISCONNECTED,
    ERROR,
    STARTING
}

@Serializable
data class McpTool(
    val name: String,
    val description: String?,
    val inputSchema: Map<String, JsonValue>,
    val serverId: String
)

@Serializable
data class McpRegistry(
    val servers: List<McpServerConfig>,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class JsonRpcRequest(
    val jsonrpc: String = "2.0",
    val id: JsonValue, // string | number | null
    val method: String,
    val params: JsonValue?
)

@Serializable
data class JsonRpcResponse(
    val jsonrpc: String = "2.0",
    val id: JsonValue,
    val result: JsonValue? = null,
    val error: JsonRpcError? = null
)

@Serializable
data class JsonRpcError(
    val code: Int,
    val message: String,
    val data: JsonValue? = null
)

interface McpClient {
    suspend fun initialize(): McpInitializeResult
    suspend fun listTools(): List<McpTool>
    suspend fun callTool(name: String, arguments: Map<String, JsonValue>): JsonValue
    suspend fun shutdown()
}

@Serializable
data class McpInitializeResult(
    val protocolVersion: String,
    val capabilities: Map<String, JsonValue>,
    val serverInfo: McpServerInfo
)

@Serializable
data class McpServerInfo(
    val name: String,
    val version: String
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

/**
 * MCP discovery sources.
 */
object McpDiscoverySources {
    const val CLAUDE_CODE = "~/.claude.json"
    const val CLAUDE_SETTINGS = "~/.claude/settings.json"
    const val FREEBUFF = "~/.config/freebuff/*.json"
    const val CURSOR = ".cursor/mcp.json"
    const val DROIDROUTE_MANUAL = "~/.droidroute/mcp.json"
    const val REGISTRY = "~/.droidroute/mcp.registry.json"
}