package com.forgefloat.core.gemini

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GeminiErrorParser @Inject constructor(
    private val json: Json
) {
    fun parseHttpError(
        httpCode: Int,
        rawBody: String,
        retryAfterHeader: String? = null
    ): ParsedGeminiError {
        val errorObj = runCatching {
            val root = json.parseToJsonElement(rawBody).jsonObject
            root["error"]?.jsonObject ?: root
        }.getOrNull()

        return parseErrorObject(httpCode, errorObj, rawBody.take(500), retryAfterHeader)
    }

    fun parseErrorObject(
        httpCode: Int?,
        errorObj: JsonObject?,
        fallbackMessage: String,
        retryAfterHeader: String? = null
    ): ParsedGeminiError {
        val code = httpCode ?: errorObj?.get("code")?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        val status = errorObj?.get("status")?.jsonPrimitive?.contentOrNull
        val message = errorObj?.get("message")?.jsonPrimitive?.contentOrNull ?: fallbackMessage
        val lower = message.lowercase()

        var retryDelayMs = parseRetryAfterMs(retryAfterHeader)
        var quotaMetric: String? = null
        var quotaValueZero = false

        errorObj?.get("details")?.jsonArray?.forEach { elem ->
            val obj = elem.jsonObject
            val type = obj["@type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (type.contains("RetryInfo")) {
                val delayStr = obj["retryDelay"]?.jsonPrimitive?.contentOrNull
                retryDelayMs = parseDurationMs(delayStr) ?: retryDelayMs
            }
            if (type.contains("QuotaFailure")) {
                obj["violations"]?.jsonArray?.forEach { v ->
                    val vo = v.jsonObject
                    val metric = vo["quotaMetric"]?.jsonPrimitive?.contentOrNull
                    val limit = vo["quotaValue"]?.jsonPrimitive?.contentOrNull
                    if (quotaMetric == null && metric != null) quotaMetric = metric
                    if (limit == "0") quotaValueZero = true
                }
            }
        }

        // Fallback regex if Google prints "Please retry in 30.3s." inside message text
        if (retryDelayMs == null) {
            Regex("""retry\s+in\s+([0-9.]+)\s*s""", RegexOption.IGNORE_CASE)
                .find(message)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                ?.let { retryDelayMs = (it * 1_000L).toLong() }
        }

        val kind = classify(code, status, lower, quotaMetric, quotaValueZero)
        return ParsedGeminiError(
            httpCode = code,
            status = status,
            message = message,
            kind = kind,
            retryDelayMs = retryDelayMs,
            quotaMetric = quotaMetric
        )
    }

    private fun classify(
        code: Int?,
        status: String?,
        lowerMsg: String,
        quotaMetric: String?,
        quotaValueZero: Boolean
    ): GeminiErrorKind {
        val m = quotaMetric?.lowercase().orEmpty()
        return when {
            code == 400 || status == "INVALID_ARGUMENT" || status == "FAILED_PRECONDITION" -> when {
                "thought_signature" in lowerMsg || "thoughtsignature" in lowerMsg ->
                    GeminiErrorKind.BAD_REQUEST_MISSING_THOUGHT_SIG
                "token count" in lowerMsg || "exceeds the maximum" in lowerMsg || "too many tokens" in lowerMsg || "context length" in lowerMsg ->
                    GeminiErrorKind.BAD_REQUEST_PROMPT_TOO_LARGE
                "cachedcontent" in lowerMsg || "cached content" in lowerMsg ->
                    GeminiErrorKind.BAD_REQUEST_EXPIRED_CACHE
                "function response" in lowerMsg || "function_response" in lowerMsg ||
                    "call_id" in lowerMsg || "function call turn" in lowerMsg ->
                    GeminiErrorKind.BAD_REQUEST_FUNCTION_MISMATCH
                "thinking_budget" in lowerMsg || "thinkingbudget" in lowerMsg ||
                    "unknown name" in lowerMsg || "unsupported" in lowerMsg ||
                    "temperature" in lowerMsg || "invalid json payload" in lowerMsg ->
                    GeminiErrorKind.BAD_REQUEST_INVALID_PARAM
                "billing" in lowerMsg || "location is not supported" in lowerMsg ||
                    "country" in lowerMsg ->
                    GeminiErrorKind.BAD_REQUEST_BILLING_OR_REGION
                else -> GeminiErrorKind.BAD_REQUEST_OTHER
            }

            code == 403 || status == "PERMISSION_DENIED" || code == 401 || status == "UNAUTHENTICATED" ->
                GeminiErrorKind.FORBIDDEN_KEY_OR_PERMISSION

            code == 404 || status == "NOT_FOUND" -> when {
                "cachedcontent" in lowerMsg || "cached content" in lowerMsg ->
                    GeminiErrorKind.NOT_FOUND_CACHE_RESOURCE
                else -> GeminiErrorKind.NOT_FOUND_MODEL_OR_ENDPOINT
            }

            code == 429 || status == "RESOURCE_EXHAUSTED" -> when {
                quotaValueZero || "limit: 0" in lowerMsg -> GeminiErrorKind.RATE_LIMIT_ZERO_QUOTA
                "spend" in lowerMsg || "budget" in lowerMsg -> GeminiErrorKind.RATE_LIMIT_SPEND_CAP
                "per_day" in m || "perday" in m || "daily" in lowerMsg || "requests per day" in lowerMsg ->
                    GeminiErrorKind.RATE_LIMIT_DAILY_RPD
                else -> GeminiErrorKind.RATE_LIMIT_RPM_OR_TPM
            }

            code == 499 || status == "CANCELLED" ->
                GeminiErrorKind.CANCELLED_499_TRANSIENT

            code == 503 || status == "UNAVAILABLE" ->
                GeminiErrorKind.SERVICE_UNAVAILABLE_503

            code == 500 || code == 504 || status == "INTERNAL" || status == "DEADLINE_EXCEEDED" ->
                GeminiErrorKind.SERVER_INTERNAL_OR_TIMEOUT

            else -> GeminiErrorKind.UNKNOWN
        }
    }

    private fun parseDurationMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val secs = raw.trim().removeSuffix("s").toDoubleOrNull() ?: return null
        return (secs * 1_000L).toLong().coerceIn(500L, 120_000L)
    }

    private fun parseRetryAfterMs(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        return header.trim().toLongOrNull()?.times(1_000L)?.coerceIn(500L, 120_000L)
    }
}
