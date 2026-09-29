package com.droidroute.routing

import com.droidroute.protocol.Capability
import com.droidroute.protocol.ModelId
import com.droidroute.protocol.ProviderId
import com.droidroute.protocol.RequestId
import com.droidroute.provider.KeyPoolEntry
import kotlinx.serialization.Serializable

@Serializable
data class RoutingCandidate(
    val providerId: ProviderId,
    val modelId: ModelId,
    val keyEntry: KeyPoolEntry,
    val health: HealthStatus,
    val score: Double = 0.0
)

@Serializable
data class HealthStatus(
    val healthy: Boolean,
    val latencyMs: Long,
    val lastCheckMs: Long,
    val error: String? = null
)

enum class RoutingStrategy {
    PRIORITY,
    FILL_FIRST,
    WEIGHTED,
    ROUND_ROBIN,
    P2C,
    LEAST_USED,
    RANDOM,
    STRICT_RANDOM,
    COST_OPTIMIZED,
    HEADROOM,
    RESET_WINDOW,
    RESET_AWARE,
    CONTEXT_RELAY,
    CONTEXT_OPTIMIZED,
    CACHE_OPTIMIZED,
    LKGP,
    AUTO,
    FUSION,
    PIPELINE
}

@Serializable
data class RoutingRequest(
    val requestId: RequestId,
    val modelHint: ModelId?,
    val strategy: RoutingStrategy,
    val capabilities: Capability,
    val maxCandidates: Int = 10
)

@Serializable
data class RoutingDecision(
    val requestId: RequestId,
    val candidate: RoutingCandidate,
    val strategy: RoutingStrategy,
    val fallbackChain: List<RoutingCandidate>,
    val explanation: String
)

@Serializable
data class QuotaState(
    val providerId: ProviderId,
    val modelId: ModelId,
    val used: Long,
    val limit: Long,
    val resetTimeMs: Long,
    val isExhausted: Boolean
)

@Serializable
data class FailoverEvent(
    val requestId: RequestId,
    val fromCandidate: RoutingCandidate,
    val toCandidate: RoutingCandidate?,
    val reason: FailoverReason,
    val timestampMs: Long
)

enum class FailoverReason {
    TIMEOUT,
    ERROR_4XX,
    ERROR_5XX,
    QUOTA_EXHAUSTED,
    KEY_PARKED,
    BREAKER_OPEN,
    NETWORK_ERROR
}