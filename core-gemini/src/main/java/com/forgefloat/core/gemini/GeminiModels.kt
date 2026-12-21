package com.forgefloat.core.gemini

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

data class ApiKeySlot(
    val slotName: String,       // e.g. "primary" | "backup_project"
    val projectLabel: String,   // Different Google Cloud projects have separate quotas!
    val apiKey: String
)

enum class GeminiErrorKind {
    // 400 BadRequest sub-causes
    BAD_REQUEST_MISSING_THOUGHT_SIG,
    BAD_REQUEST_PROMPT_TOO_LARGE,
    BAD_REQUEST_INVALID_PARAM,
    BAD_REQUEST_EXPIRED_CACHE,
    BAD_REQUEST_FUNCTION_MISMATCH,
    BAD_REQUEST_BILLING_OR_REGION,
    BAD_REQUEST_OTHER,

    // 403 Forbidden
    FORBIDDEN_KEY_OR_PERMISSION,

    // 404 NotFound
    NOT_FOUND_CACHE_RESOURCE,
    NOT_FOUND_MODEL_OR_ENDPOINT,

    // 429 TooManyRequests sub-causes
    RATE_LIMIT_RPM_OR_TPM,
    RATE_LIMIT_DAILY_RPD,
    RATE_LIMIT_ZERO_QUOTA,
    RATE_LIMIT_SPEND_CAP,

    // 499 Cancelled / mid-stream drop
    CANCELLED_499_TRANSIENT,
    NETWORK_DISCONNECT,

    // 503 / 500 / 504
    SERVICE_UNAVAILABLE_503,
    SERVER_INTERNAL_OR_TIMEOUT,

    // HTTP 200 finishReason / content problems
    MALFORMED_FUNCTION_CALL,
    MAX_TOKENS_TRUNCATED,
    SAFETY_OR_RECITATION_BLOCK,
    EMPTY_RESPONSE,

    UNKNOWN
}

data class ParsedGeminiError(
    val httpCode: Int?,
    val status: String?,
    val message: String,
    val kind: GeminiErrorKind,
    val retryDelayMs: Long? = null,
    val finishMessage: String? = null,
    val quotaMetric: String? = null
)

data class GeminiUsage(
    val promptTokens: Long = 0L,
    val cachedContentTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val thoughtsTokens: Long = 0L
)

data class GeminiFunctionCall(
    val id: String?,
    val name: String,
    val args: JsonObject
)

data class GeminiStreamResult(
    val text: String,
    val rawParts: JsonArray,           // Preserves EXACT thoughtSignature + thought + functionCall parts!
    val functionCalls: List<GeminiFunctionCall>,
    val finishReason: String?,
    val finishMessage: String?,
    val modelServed: String?,
    val usage: GeminiUsage,
    val inStreamError: ParsedGeminiError? = null
)

sealed class GeminiRunEvent {
    data class TextDelta(val delta: String, val fullTextSoFar: String) : GeminiRunEvent()
    data class ModelChanged(val modelId: String, val keySlot: String, val reason: String) : GeminiRunEvent()
    data class Recovering(val statusText: String, val errorCode: Int?, val waitMs: Long = 0L) : GeminiRunEvent()
    data class RequestCompaction(val aggressive: Boolean, val reason: String) : GeminiRunEvent()
    data class Completed(val result: GeminiStreamResult, val modelId: String, val keySlot: String) : GeminiRunEvent()
    data class WaitingForNetwork(val savedPartialChars: Int) : GeminiRunEvent()
    data class FailedNeedUser(
        val errorCode: Int?,
        val kind: GeminiErrorKind,
        val userMessage: String,
        val partialText: String,
        val canResume: Boolean
    ) : GeminiRunEvent()
}

sealed class RecoveryAction {
    data class RetrySameModel(
        val delayMs: Long,
        val reason: String,
        val nudgeUserText: String? = null,
        val forceToolModeAny: Boolean = false
    ) : RecoveryAction()

    data class PatchPayloadAndRetry(
        val patch: PayloadPatch,
        val reason: String
    ) : RecoveryAction()

    data class AutoContinueStream(
        val delayMs: Long,
        val anchorTail: String,
        val reason: String
    ) : RecoveryAction()

    data class CompactAndRetry(
        val aggressive: Boolean,
        val reason: String
    ) : RecoveryAction()

    data class FailoverModel(
        val cooldownMs: Long,
        val reason: String
    ) : RecoveryAction()

    data class RotateApiKey(
        val cooldownMs: Long,
        val reason: String
    ) : RecoveryAction()

    data class WaitForNetwork(val reason: String) : RecoveryAction()

    data class PauseForUser(
        val userMessage: String,
        val canResume: Boolean = true
    ) : RecoveryAction()
}

enum class PayloadPatch {
    STRIP_UNSUPPORTED_PARAMS,
    DROP_CACHED_CONTENT_ID,
    FOLD_ORPHAN_FUNCTION_TURNS,
    REPAIR_FUNCTION_RESPONSE_IDS
}

data class ReliabilityConfig(
    val modelChain: List<String> = ModelCapabilityProfile.DEFAULT_CHAIN,
    val maxRetriesPerModel: Int = 3,
    val max499Retries: Int = 3,
    val maxMalformedRetries: Int = 2,
    val maxMaxTokenContinuations: Int = 4,
    val maxSafetyRetries: Int = 1,
    val autoResumeOnNetworkReturn: Boolean = true,
    val baseBackoffMs: Long = 1_500L,
    val maxBackoffMs: Long = 20_000L
)
