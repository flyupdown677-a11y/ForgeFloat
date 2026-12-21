package com.forgefloat.core.gemini

import com.forgefloat.core.data.db.ReliabilityLogDao
import com.forgefloat.core.data.db.ReliabilityLogEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

private sealed class AttemptEvent {
    data class Delta(val text: String) : AttemptEvent()
    data class Done(val result: GeminiStreamResult) : AttemptEvent()
    data class Fail(val error: GeminiHttpException) : AttemptEvent()
}

@Singleton
class ResilientGeminiRunner @Inject constructor(
    private val sseClient: GeminiSseClient,
    private val sanitizer: GeminiHistorySanitizer,
    private val classifier: RecoveryClassifier,
    private val pool: GeminiAccountPoolManager,
    private val networkMonitor: NetworkMonitor,
    private val logDao: ReliabilityLogDao
) {
    fun executeWithRecovery(
        runId: String?,
        config: ReliabilityConfig,
        systemInstruction: String,
        initialHistory: List<GeminiMessageInput>,
        toolsJson: JsonArray?,
        thinkingLevel: ThinkingLevel,
        onCompactHistory: suspend (aggressive: Boolean) -> List<GeminiMessageInput>
    ): Flow<GeminiRunEvent> = flow {
        val allAccounts = pool.getAccounts().filter { it.enabled }
        if (allAccounts.isEmpty()) {
            emit(
                GeminiRunEvent.FailedNeedUser(
                    errorCode = 403,
                    kind = GeminiErrorKind.FORBIDDEN_KEY_OR_PERMISSION,
                    userMessage = "No enabled Gemini API keys. Add one or more keys in Models.",
                    partialText = "",
                    canResume = false
                )
            )
            return@flow
        }

        val failedPairsThisTurn = mutableSetOf<Pair<String, String>>()
        var workingHistory = initialHistory
        val stitchedText = StringBuilder()

        var sameModelRetry = 0
        var retries499 = 0
        var malformedRetries = 0
        var continuations = 0
        var safetyRetries = 0
        var compactedAlready = false
        var forceToolAny = false
        val appliedPatches = mutableSetOf<PayloadPatch>()
        var extraNudgeText: String? = null

        var activePair = pool.pickBestPair(config.modelChain, failedPairsThisTurn)
        if (activePair == null) {
            emit(
                GeminiRunEvent.FailedNeedUser(
                    errorCode = 429,
                    kind = GeminiErrorKind.RATE_LIMIT_DAILY_RPD,
                    userMessage = "All Gemini keys & models are cooling down (resets midnight PT, or reset cooldowns in Models).",
                    partialText = "",
                    canResume = true
                )
            )
            return@flow
        }

        while (true) {
            val (keySlot, modelId) = activePair!!
            val profile = ModelCapabilityProfile.forModel(modelId)

            val turnHistory = if (extraNudgeText != null) {
                workingHistory + GeminiMessageInput("user", sanitizer.buildTextTurn(extraNudgeText))
            } else workingHistory

            val body = sanitizer.buildRequestBody(
                profile = profile,
                systemInstruction = systemInstruction,
                contents = turnHistory,
                toolsJson = toolsJson,
                thinkingLevel = profile.clampThinkingLevel(thinkingLevel),
                cachedContentName = null, // Helium & 3.x/4.x use implicit caching only!
                patches = appliedPatches,
                forceToolModeAny = forceToolAny
            )

            val attemptText = StringBuilder()
            var streamResult: GeminiStreamResult? = null
            var streamError: GeminiHttpException? = null

            streamSingleAttempt(modelId, keySlot.apiKey, body).collect { ev ->
                when (ev) {
                    is AttemptEvent.Delta -> {
                        attemptText.append(ev.text)
                        emit(GeminiRunEvent.TextDelta(ev.text, stitchedText.toString() + attemptText.toString()))
                    }
                    is AttemptEvent.Done -> streamResult = ev.result
                    is AttemptEvent.Fail -> streamError = ev.error
                }
            }

            val errorToHandle: ParsedGeminiError?
            if (streamError != null) {
                if (attemptText.isNotEmpty()) stitchedText.append(attemptText)
                errorToHandle = streamError!!.parsed
            } else {
                val res = streamResult!!
                val bodyText = res.text.ifEmpty { attemptText.toString() }
                if (bodyText.isNotEmpty()) stitchedText.append(bodyText)

                errorToHandle = when {
                    res.inStreamError != null -> res.inStreamError
                    res.finishReason == "MALFORMED_FUNCTION_CALL" -> ParsedGeminiError(
                        200, "MALFORMED_FUNCTION_CALL", res.finishMessage ?: "Malformed tool call",
                        GeminiErrorKind.MALFORMED_FUNCTION_CALL, finishMessage = res.finishMessage
                    )
                    res.finishReason == "MAX_TOKENS" -> ParsedGeminiError(
                        200, "MAX_TOKENS", "Output hit MAX_TOKENS", GeminiErrorKind.MAX_TOKENS_TRUNCATED
                    )
                    res.finishReason in setOf("SAFETY", "RECITATION", "PROHIBITED_CONTENT") -> ParsedGeminiError(
                        200, res.finishReason, res.finishMessage ?: res.finishReason.orEmpty(),
                        GeminiErrorKind.SAFETY_OR_RECITATION_BLOCK
                    )
                    res.rawParts.isEmpty() && res.functionCalls.isEmpty() && bodyText.isBlank() ->
                        ParsedGeminiError(200, "EMPTY_RESPONSE", "Zero parts returned", GeminiErrorKind.EMPTY_RESPONSE)
                    else -> null
                }

                if (errorToHandle == null) {
                    pool.recordSuccess(keySlot.slotName, modelId)
                    val finalParts = if (continuations > 0) mergeStitchedParts(stitchedText.toString(), res.rawParts) else res.rawParts
                    emit(
                        GeminiRunEvent.Completed(
                            result = res.copy(text = stitchedText.toString(), rawParts = finalParts),
                            modelId = modelId,
                            keySlot = keySlot.slotName
                        )
                    )
                    return@flow
                }
            }

            // ─────── Account-First vs Model-First Recovery ───────
            val isAccountScoped = errorToHandle.kind in setOf(
                GeminiErrorKind.RATE_LIMIT_RPM_OR_TPM,
                GeminiErrorKind.RATE_LIMIT_DAILY_RPD,
                GeminiErrorKind.RATE_LIMIT_ZERO_QUOTA,
                GeminiErrorKind.RATE_LIMIT_SPEND_CAP,
                GeminiErrorKind.FORBIDDEN_KEY_OR_PERMISSION,
                GeminiErrorKind.BAD_REQUEST_BILLING_OR_REGION
            )
            val isModelWide = errorToHandle.kind in setOf(
                GeminiErrorKind.NOT_FOUND_MODEL_OR_ENDPOINT,
                GeminiErrorKind.SERVICE_UNAVAILABLE_503,
                GeminiErrorKind.SERVER_INTERNAL_OR_TIMEOUT
            )

            // Instant 0ms key hop on 429 RPM / RPD / 403 while staying on `gemini-helium`!
            if (isAccountScoped) {
                val cdMs = when (errorToHandle.kind) {
                    GeminiErrorKind.RATE_LIMIT_DAILY_RPD,
                    GeminiErrorKind.RATE_LIMIT_ZERO_QUOTA -> pool.msUntilMidnightPt()
                    GeminiErrorKind.FORBIDDEN_KEY_OR_PERMISSION,
                    GeminiErrorKind.BAD_REQUEST_BILLING_OR_REGION -> 30 * 60_000L
                    GeminiErrorKind.RATE_LIMIT_SPEND_CAP -> 10 * 60_000L
                    else -> errorToHandle.retryDelayMs ?: 60_000L
                }
                val cdKey = if (errorToHandle.kind == GeminiErrorKind.FORBIDDEN_KEY_OR_PERMISSION) "*" else modelId
                pool.markCooldown(keySlot.slotName, cdKey, cdMs, "${errorToHandle.httpCode} ${errorToHandle.kind.name}")
                failedPairsThisTurn.add(keySlot.slotName to modelId)

                val nextPair = pool.pickBestPair(config.modelChain, failedPairsThisTurn)
                logDao.insert(
                    ReliabilityLogEntity(
                        runId = runId, modelRequested = modelId, modelServed = streamResult?.modelServed,
                        eventType = "${errorToHandle.httpCode ?: 0}_${errorToHandle.kind.name}",
                        detail = if (nextPair != null) "Rotated ${keySlot.projectLabel}/$modelId → ${nextPair.first.projectLabel}/${nextPair.second}" else "All key+model pairs exhausted"
                    )
                )
                if (nextPair != null) {
                    activePair = nextPair
                    sameModelRetry = 0
                    emit(
                        GeminiRunEvent.ModelChanged(
                            nextPair.second, nextPair.first.slotName,
                            "${errorToHandle.httpCode} on ${keySlot.projectLabel} → ${nextPair.first.projectLabel} (${nextPair.second})"
                        )
                    )
                    continue
                }
                // Only fall through to backoff if ALL accounts are temporarily RPM-limited
            }

            val nextModelExists = config.modelChain.dropWhile { it != modelId }.drop(1).isNotEmpty()
            val action = classifier.decide(
                err = errorToHandle,
                state = RecoveryClassifier.AttemptState(
                    sameModelRetry = sameModelRetry,
                    retries499 = retries499,
                    malformedRetries = malformedRetries,
                    continuations = continuations,
                    safetyRetries = safetyRetries,
                    appliedPatches = appliedPatches,
                    compactedAlready = compactedAlready,
                    hasAnotherModel = nextModelExists,
                    hasAnotherKeyProject = false, // Already handled account-first above!
                    isOnline = networkMonitor.isOnline()
                ),
                cfg = config,
                partialText = stitchedText.toString()
            )

            logDao.insert(
                ReliabilityLogEntity(
                    runId = runId, modelRequested = modelId, modelServed = streamResult?.modelServed,
                    eventType = "${errorToHandle.httpCode ?: 0}_${errorToHandle.kind.name}",
                    detail = "${action::class.simpleName}: ${errorToHandle.message.take(160)}"
                )
            )

            when (action) {
                is RecoveryAction.RetrySameModel -> {
                    when (errorToHandle.kind) {
                        GeminiErrorKind.MALFORMED_FUNCTION_CALL -> malformedRetries++
                        GeminiErrorKind.SAFETY_OR_RECITATION_BLOCK -> safetyRetries++
                        GeminiErrorKind.CANCELLED_499_TRANSIENT,
                        GeminiErrorKind.NETWORK_DISCONNECT -> retries499++
                        else -> sameModelRetry++
                    }
                    extraNudgeText = action.nudgeUserText
                    forceToolAny = action.forceToolModeAny
                    emit(GeminiRunEvent.Recovering(action.reason, errorToHandle.httpCode, action.delayMs))
                    delay(action.delayMs)
                }
                is RecoveryAction.PatchPayloadAndRetry -> {
                    appliedPatches.add(action.patch)
                    emit(GeminiRunEvent.Recovering(action.reason, errorToHandle.httpCode))
                }
                is RecoveryAction.CompactAndRetry -> {
                    compactedAlready = true
                    emit(GeminiRunEvent.RequestCompaction(action.aggressive, action.reason))
                    workingHistory = onCompactHistory(action.aggressive)
                }
                is RecoveryAction.AutoContinueStream -> {
                    if (errorToHandle.kind == GeminiErrorKind.MAX_TOKENS_TRUNCATED) continuations++ else retries499++
                    workingHistory = workingHistory +
                        GeminiMessageInput("model", sanitizer.buildTextTurn(stitchedText.toString())) +
                        GeminiMessageInput(
                            "user",
                            sanitizer.buildTextTurn("Continue seamlessly from the exact character after: \"${action.anchorTail}\". Do not repeat prior text.")
                        )
                    extraNudgeText = null
                    emit(GeminiRunEvent.Recovering(action.reason, errorToHandle.httpCode, action.delayMs))
                    delay(action.delayMs)
                }
                is RecoveryAction.FailoverModel -> {
                    if (isModelWide) {
                        pool.markModelCooldownAllAccounts(modelId, action.cooldownMs, action.reason)
                    } else {
                        pool.markCooldown(keySlot.slotName, modelId, action.cooldownMs, action.reason)
                    }
                    failedPairsThisTurn.add(keySlot.slotName to modelId)
                    val nextPair = pool.pickBestPair(config.modelChain.filter { it != modelId }, failedPairsThisTurn)
                    if (nextPair == null) {
                        emit(GeminiRunEvent.FailedNeedUser(errorToHandle.httpCode, errorToHandle.kind, "All Gemini models unavailable: ${errorToHandle.message}", stitchedText.toString(), true))
                        return@flow
                    }
                    activePair = nextPair
                    sameModelRetry = 0
                    forceToolAny = false
                    emit(GeminiRunEvent.ModelChanged(nextPair.second, nextPair.first.slotName, action.reason))
                }
                is RecoveryAction.RotateApiKey -> {
                    emit(GeminiRunEvent.FailedNeedUser(errorToHandle.httpCode, errorToHandle.kind, action.reason, stitchedText.toString(), true))
                    return@flow
                }
                is RecoveryAction.WaitForNetwork -> {
                    emit(GeminiRunEvent.WaitingForNetwork(stitchedText.length))
                    networkMonitor.awaitOnline()
                    delay(800L)
                }
                is RecoveryAction.PauseForUser -> {
                    emit(GeminiRunEvent.FailedNeedUser(errorToHandle.httpCode, errorToHandle.kind, action.userMessage, stitchedText.toString(), action.canResume))
                    return@flow
                }
            }
        }
    }

    private fun streamSingleAttempt(modelId: String, apiKey: String, body: JsonObject): Flow<AttemptEvent> = channelFlow {
        try {
            val res = sseClient.streamGenerateContent(
                modelId = modelId,
                apiKey = apiKey,
                body = body,
                onTextDelta = { delta, _ -> trySend(AttemptEvent.Delta(delta)) }
            )
            trySend(AttemptEvent.Done(res))
        } catch (ce: CancellationException) {
            throw ce
        } catch (ghe: GeminiHttpException) {
            trySend(AttemptEvent.Fail(ghe))
        }
    }

    private fun mergeStitchedParts(fullText: String, tailParts: JsonArray): JsonArray = buildJsonArray {
        add(buildJsonObject { put("text", fullText) })
        tailParts.forEach { elem ->
            val o = elem as? JsonObject
            if (o != null && !(o.containsKey("text") && !o.containsKey("functionCall"))) add(elem)
        }
    }
}
