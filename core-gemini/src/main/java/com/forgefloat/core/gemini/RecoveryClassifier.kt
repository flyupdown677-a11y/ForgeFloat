package com.forgefloat.core.gemini

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.random.Random

@Singleton
class RecoveryClassifier @Inject constructor() {

    data class AttemptState(
        val sameModelRetry: Int = 0,
        val retries499: Int = 0,
        val malformedRetries: Int = 0,
        val continuations: Int = 0,
        val safetyRetries: Int = 0,
        val appliedPatches: Set<PayloadPatch> = emptySet(),
        val compactedAlready: Boolean = false,
        val hasAnotherModel: Boolean = false,
        val hasAnotherKeyProject: Boolean = false,
        val isOnline: Boolean = true
    )

    fun decide(
        err: ParsedGeminiError,
        state: AttemptState,
        cfg: ReliabilityConfig,
        partialText: String = ""
    ): RecoveryAction {
        return when (err.kind) {

            // ─────── 400 BadRequest (Surgical fixes — never blind retry) ───────
            GeminiErrorKind.BAD_REQUEST_MISSING_THOUGHT_SIG ->
                if (PayloadPatch.FOLD_ORPHAN_FUNCTION_TURNS !in state.appliedPatches) {
                    RecoveryAction.PatchPayloadAndRetry(
                        PayloadPatch.FOLD_ORPHAN_FUNCTION_TURNS,
                        "400 missing thoughtSignature — folding old tool turns into text stubs"
                    )
                } else {
                    RecoveryAction.PauseForUser("400 thoughtSignature error persisted. Start a fresh chat (memory cards stay saved).")
                }

            GeminiErrorKind.BAD_REQUEST_PROMPT_TOO_LARGE ->
                if (!state.compactedAlready) {
                    RecoveryAction.CompactAndRetry(
                        aggressive = true,
                        reason = "400 context limit hit — compacting history & old tool outputs"
                    )
                } else {
                    RecoveryAction.PauseForUser("Prompt still exceeds token limit after compaction. Clear old tool dumps or start a new chat.")
                }

            GeminiErrorKind.BAD_REQUEST_EXPIRED_CACHE ->
                if (PayloadPatch.DROP_CACHED_CONTENT_ID !in state.appliedPatches) {
                    RecoveryAction.PatchPayloadAndRetry(
                        PayloadPatch.DROP_CACHED_CONTENT_ID,
                        "400 expired cache reference — retrying without cache ID"
                    )
                } else {
                    RecoveryAction.PauseForUser("400 cache error: ${err.message}")
                }

            GeminiErrorKind.BAD_REQUEST_FUNCTION_MISMATCH ->
                if (PayloadPatch.REPAIR_FUNCTION_RESPONSE_IDS !in state.appliedPatches) {
                    RecoveryAction.PatchPayloadAndRetry(
                        PayloadPatch.REPAIR_FUNCTION_RESPONSE_IDS,
                        "400 mismatched functionResponse ID/turn — repairing history"
                    )
                } else {
                    RecoveryAction.PatchPayloadAndRetry(
                        PayloadPatch.FOLD_ORPHAN_FUNCTION_TURNS,
                        "400 function sequence broken — folding stale tool turns"
                    )
                }

            GeminiErrorKind.BAD_REQUEST_INVALID_PARAM ->
                if (PayloadPatch.STRIP_UNSUPPORTED_PARAMS !in state.appliedPatches) {
                    RecoveryAction.PatchPayloadAndRetry(
                        PayloadPatch.STRIP_UNSUPPORTED_PARAMS,
                        "400 unsupported model parameter — stripping & retrying"
                    )
                } else if (state.hasAnotherModel) {
                    RecoveryAction.FailoverModel(5 * 60_000L, "400 invalid param on model — switching fallback")
                } else {
                    RecoveryAction.PauseForUser("400 invalid request: ${err.message}")
                }

            GeminiErrorKind.BAD_REQUEST_BILLING_OR_REGION ->
                if (state.hasAnotherKeyProject) {
                    RecoveryAction.RotateApiKey(30 * 60_000L, "400 billing/region restriction — rotating backup key")
                } else {
                    RecoveryAction.PauseForUser("400 Billing/Region error: ${err.message}")
                }

            GeminiErrorKind.BAD_REQUEST_OTHER ->
                RecoveryAction.PauseForUser("400 Bad Request: ${err.message}")

            // ─────── 403 Forbidden (Rotate project key immediately!) ───────
            GeminiErrorKind.FORBIDDEN_KEY_OR_PERMISSION ->
                if (state.hasAnotherKeyProject) {
                    RecoveryAction.RotateApiKey(
                        cooldownMs = 30 * 60_000L,
                        reason = "403 Forbidden on current API key — switching to backup project key"
                    )
                } else {
                    RecoveryAction.PauseForUser(
                        "403 Forbidden: check API key restrictions, Generative Language API enablement, or billing status. (${err.message})"
                    )
                }

            // ─────── 404 NotFound (Drop cache OR switch live model) ───────
            GeminiErrorKind.NOT_FOUND_CACHE_RESOURCE ->
                if (PayloadPatch.DROP_CACHED_CONTENT_ID !in state.appliedPatches) {
                    RecoveryAction.PatchPayloadAndRetry(
                        PayloadPatch.DROP_CACHED_CONTENT_ID,
                        "404 cached content missing — retrying cleanly"
                    )
                } else {
                    RecoveryAction.PauseForUser("404 resource not found: ${err.message}")
                }

            GeminiErrorKind.NOT_FOUND_MODEL_OR_ENDPOINT ->
                if (state.hasAnotherModel) {
                    RecoveryAction.FailoverModel(
                        cooldownMs = 30 * 60_000L,
                        reason = "404 model not found — failing over to next model in chain"
                    )
                } else {
                    RecoveryAction.PauseForUser("404 Model not found: update model name in Models & Reliability.")
                }

            // ─────── 429 TooManyRequests (Smart split: RPM vs RPD vs Limit-0 vs Spend) ───────
            GeminiErrorKind.RATE_LIMIT_ZERO_QUOTA,
            GeminiErrorKind.RATE_LIMIT_DAILY_RPD -> when {
                state.hasAnotherModel -> RecoveryAction.FailoverModel(
                    cooldownMs = ModelCooldownRegistry.msUntilMidnightPacific(),
                    reason = "429 daily/zero quota hit — switching model until midnight PT reset"
                )
                state.hasAnotherKeyProject -> RecoveryAction.RotateApiKey(
                    cooldownMs = ModelCooldownRegistry.msUntilMidnightPacific(),
                    reason = "429 daily quota hit — rotating to backup Cloud Project key"
                )
                else -> RecoveryAction.PauseForUser(
                    "429 Daily/zero quota reached on all configured Gemini models & projects (resets midnight Pacific Time)."
                )
            }

            GeminiErrorKind.RATE_LIMIT_SPEND_CAP ->
                if (state.hasAnotherKeyProject) {
                    RecoveryAction.RotateApiKey(10 * 60_000L, "429 spend cap hit — rotating backup project key")
                } else {
                    RecoveryAction.PauseForUser("429 10-minute spend cap reached. Wait a few minutes or add a backup provider.")
                }

            GeminiErrorKind.RATE_LIMIT_RPM_OR_TPM ->
                if (state.sameModelRetry < cfg.maxRetriesPerModel) {
                    val delay = err.retryDelayMs ?: jitteredBackoff(state.sameModelRetry, cfg)
                    RecoveryAction.RetrySameModel(
                        delayMs = delay.coerceAtMost(35_000L),
                        reason = "429 rate limit — retrying in ${(delay / 1000.0)}s (${state.sameModelRetry + 1}/${cfg.maxRetriesPerModel})"
                    )
                } else if (state.hasAnotherModel) {
                    RecoveryAction.FailoverModel(2 * 60_000L, "429 RPM/TPM persisted — switching to fallback model")
                } else if (state.hasAnotherKeyProject) {
                    RecoveryAction.RotateApiKey(2 * 60_000L, "429 RPM/TPM persisted — rotating backup project key")
                } else {
                    RecoveryAction.PauseForUser("429 rate limit persisted after retries. Tap Resume shortly.")
                }

            // ─────── 499 Cancelled / Mobile Disconnect (Checkpoint Continue!) ───────
            GeminiErrorKind.CANCELLED_499_TRANSIENT,
            GeminiErrorKind.NETWORK_DISCONNECT -> when {
                !state.isOnline -> RecoveryAction.WaitForNetwork("Connection lost — auto-resuming when online")
                state.retries499 < cfg.max499Retries -> {
                    val delay = jitteredBackoff(state.retries499, cfg, baseOverride = 1_200L)
                    if (partialText.length >= 40) {
                        RecoveryAction.AutoContinueStream(
                            delayMs = delay,
                            anchorTail = partialText.takeLast(80),
                            reason = "499 stream interrupted — continuing from saved text (${state.retries499 + 1}/${cfg.max499Retries})"
                        )
                    } else {
                        RecoveryAction.RetrySameModel(
                            delayMs = delay,
                            reason = "499 cancelled/dropped — retrying request (${state.retries499 + 1}/${cfg.max499Retries})"
                        )
                    }
                }
                state.hasAnotherModel -> RecoveryAction.FailoverModel(
                    cooldownMs = 90_000L,
                    reason = "499 repeated stream drops — switching to faster fallback model"
                )
                else -> RecoveryAction.PauseForUser("Connection dropped repeatedly (499). Saved checkpoint — tap Resume.")
            }

            // ─────── 503 ServiceUnavailable / 500 / 504 ───────
            GeminiErrorKind.SERVICE_UNAVAILABLE_503,
            GeminiErrorKind.SERVER_INTERNAL_OR_TIMEOUT ->
                if (state.sameModelRetry < cfg.maxRetriesPerModel) {
                    val delay = jitteredBackoff(state.sameModelRetry, cfg)
                    RecoveryAction.RetrySameModel(
                        delayMs = delay,
                        reason = "${err.httpCode ?: 503} server busy — retrying in ${(delay / 1000.0)}s (${state.sameModelRetry + 1}/${cfg.maxRetriesPerModel})"
                    )
                } else if (state.hasAnotherModel) {
                    RecoveryAction.FailoverModel(
                        cooldownMs = 5 * 60_000L,
                        reason = "${err.httpCode ?: 503} overloaded — switching to backup model for 5 min"
                    )
                } else {
                    RecoveryAction.PauseForUser("Gemini servers overloaded (${err.httpCode ?: 503}). Tap Resume in a moment.")
                }

            // ─────── Finish-Reason & Generation Recoveries ───────
            GeminiErrorKind.MALFORMED_FUNCTION_CALL ->
                if (state.malformedRetries < cfg.maxMalformedRetries) {
                    val detail = err.finishMessage?.take(180)?.let { " Error: $it." }.orEmpty()
                    RecoveryAction.RetrySameModel(
                        delayMs = 500L,
                        nudgeUserText = "Your previous tool call was malformed.$detail Emit a single valid JSON tool call using the exact declared tool name (no 'default_api.' prefix) and properly escaped strings.",
                        forceToolModeAny = false,
                        reason = "Malformed tool call — auto-correcting (${state.malformedRetries + 1}/${cfg.maxMalformedRetries})"
                    )
                } else {
                    RecoveryAction.RetrySameModel(
                        delayMs = 400L,
                        nudgeUserText = "Do not invoke the broken tool call with giant raw content. Split the Luau code into smaller edits or explain clearly.",
                        reason = "Switching away from malformed tool output"
                    )
                }

            GeminiErrorKind.MAX_TOKENS_TRUNCATED ->
                if (state.continuations < cfg.maxMaxTokenContinuations) {
                    RecoveryAction.AutoContinueStream(
                        delayMs = 250L,
                        anchorTail = partialText.takeLast(80),
                        reason = "Output hit MAX_TOKENS — auto-continuing (${state.continuations + 1}/${cfg.maxMaxTokenContinuations})"
                    )
                } else {
                    RecoveryAction.PauseForUser("Reached max auto-continuations. Tap Resume to keep generating.")
                }

            GeminiErrorKind.SAFETY_OR_RECITATION_BLOCK ->
                if (state.safetyRetries < cfg.maxSafetyRetries) {
                    RecoveryAction.RetrySameModel(
                        delayMs = 400L,
                        nudgeUserText = "Clarification: This request is strictly for standard Roblox Luau game development scripts and UI.",
                        reason = "Response blocked — retrying with neutral game-dev framing"
                    )
                } else {
                    RecoveryAction.PauseForUser("Gemini safety/recitation filter blocked this response (${err.message}). Try rephrasing.")
                }

            GeminiErrorKind.EMPTY_RESPONSE ->
                if (state.sameModelRetry < 2) {
                    RecoveryAction.RetrySameModel(
                        delayMs = 800L,
                        reason = "Empty response received — retrying"
                    )
                } else if (state.hasAnotherModel) {
                    RecoveryAction.FailoverModel(2 * 60_000L, "Repeated empty responses — switching model")
                } else {
                    RecoveryAction.PauseForUser("Gemini returned an empty response repeatedly.")
                }

            GeminiErrorKind.UNKNOWN ->
                if (state.sameModelRetry < 1) {
                    RecoveryAction.RetrySameModel(1_500L, "Unexpected error (${err.httpCode}) — retrying once")
                } else {
                    RecoveryAction.PauseForUser("Unexpected Gemini error (${err.httpCode}): ${err.message}")
                }
        }
    }

    private fun jitteredBackoff(
        attempt: Int,
        cfg: ReliabilityConfig,
        baseOverride: Long? = null
    ): Long {
        val base = baseOverride ?: cfg.baseBackoffMs
        val exp = base * (1L shl attempt.coerceAtMost(5))
        val capped = min(exp, cfg.maxBackoffMs)
        val jitter = Random.nextLong(0L, (capped * 0.35).toLong().coerceAtLeast(100L))
        return capped + jitter
    }
}
