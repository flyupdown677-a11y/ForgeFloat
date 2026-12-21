package com.forgefloat.core.gemini

import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

enum class ThinkingLevel { MINIMAL, LOW, MEDIUM, HIGH, XHIGH }

data class ModelCapabilityProfile(
    val modelId: String,
    val supportsThinkingLevel: Boolean = true,
    val supportsMinimalAndXHigh: Boolean = false,
    val allowsThinkingBudget: Boolean = false, // FALSE on Gemini 4 & Helium (causes 400!)
    val supportsExplicitCaching: Boolean = false,
    val sendsSamplingParams: Boolean = false,  // Gemini 3.8+ / 4 ignore or reject temp/topP/topK
    val requiresThoughtSignature: Boolean = true,
    val requiresFunctionResponseId: Boolean = true,
    val defaultMaxOutputTokens: Int = 16_384,
    val safeInputTokenBudget: Int = 900_000,
    val supportsGoogleSearchTool: Boolean = true
) {
    /** Safely down-clamps MINIMAL/XHIGH on fallback models that only accept LOW/MEDIUM/HIGH. */
    fun clampThinkingLevel(requested: ThinkingLevel): ThinkingLevel =
        if (supportsMinimalAndXHigh) requested
        else when (requested) {
            ThinkingLevel.MINIMAL -> ThinkingLevel.LOW
            ThinkingLevel.XHIGH -> ThinkingLevel.HIGH
            else -> requested
        }

    companion object {
        fun forModel(modelId: String): ModelCapabilityProfile {
            val id = modelId.lowercase()
            return when {
                id == "gemini-helium" || id.startsWith("gemini-helium-") -> ModelCapabilityProfile(
                    modelId = modelId,
                    supportsThinkingLevel = true,
                    supportsMinimalAndXHigh = true,
                    allowsThinkingBudget = false,
                    supportsExplicitCaching = false,
                    sendsSamplingParams = false,
                    defaultMaxOutputTokens = 65_536 // Helium native 64K default
                )
                id.startsWith("gemini-4") -> ModelCapabilityProfile(
                    modelId = modelId,
                    supportsThinkingLevel = true,
                    supportsMinimalAndXHigh = false,
                    allowsThinkingBudget = false,
                    supportsExplicitCaching = false,
                    sendsSamplingParams = false,
                    defaultMaxOutputTokens = 65_536
                )
                id.startsWith("gemini-3.5-flash-lite") -> ModelCapabilityProfile(
                    modelId = modelId,
                    supportsThinkingLevel = true,
                    supportsMinimalAndXHigh = false,
                    allowsThinkingBudget = false,
                    supportsExplicitCaching = false,
                    sendsSamplingParams = false,
                    defaultMaxOutputTokens = 16_384
                )
                id.startsWith("gemini-3") -> ModelCapabilityProfile(
                    modelId = modelId,
                    supportsThinkingLevel = true,
                    supportsMinimalAndXHigh = false,
                    allowsThinkingBudget = false,
                    supportsExplicitCaching = false,
                    sendsSamplingParams = false,
                    defaultMaxOutputTokens = 16_384
                )
                else -> ModelCapabilityProfile(
                    modelId = modelId,
                    supportsThinkingLevel = false,
                    supportsMinimalAndXHigh = false,
                    allowsThinkingBudget = true,
                    supportsExplicitCaching = true,
                    sendsSamplingParams = true,
                    requiresThoughtSignature = false,
                    requiresFunctionResponseId = false,
                    defaultMaxOutputTokens = 8_192
                )
            }
        }

        val DEFAULT_CHAIN = listOf(
            "gemini-helium",          // Primary: fastest flagship coding model
            "gemini-3.8-flash",       // Fallback #1: separate quota bucket
            "gemini-4-hydrogen",      // Fallback #2: separate quota bucket
            "gemini-3.5-flash-lite"   // Fallback #3: 500 RPD free / ultra-cheap workhorse
        )
    }
}

/**
 * Tracks temporary cooldowns per (apiKeySlot, modelId) so we never waste requests
 * hammering a 403-blocked key, 404-missing model, or RPD-exhausted daily quota.
 */
@Singleton
class ModelCooldownRegistry @Inject constructor() {
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val reasonByKey = ConcurrentHashMap<String, String>()

    fun markCooldown(keySlot: String, modelId: String, durationMs: Long, reason: String) {
        val k = key(keySlot, modelId)
        cooldownUntilMs[k] = System.currentTimeMillis() + durationMs
        reasonByKey[k] = reason
    }

    fun markAllModelsForKeyCooldown(keySlot: String, durationMs: Long, reason: String) {
        val k = "KEY::$keySlot"
        cooldownUntilMs[k] = System.currentTimeMillis() + durationMs
        reasonByKey[k] = reason
    }

    fun isAvailable(keySlot: String, modelId: String): Boolean {
        val now = System.currentTimeMillis()
        val keyBlockedUntil = cooldownUntilMs["KEY::$keySlot"] ?: 0L
        if (now < keyBlockedUntil) return false
        val modelBlockedUntil = cooldownUntilMs[key(keySlot, modelId)] ?: 0L
        return now >= modelBlockedUntil
    }

    fun remainingCooldownMs(keySlot: String, modelId: String): Long {
        val now = System.currentTimeMillis()
        val keyUntil = cooldownUntilMs["KEY::$keySlot"] ?: 0L
        val modelUntil = cooldownUntilMs[key(keySlot, modelId)] ?: 0L
        return (maxOf(keyUntil, modelUntil) - now).coerceAtLeast(0L)
    }

    fun clearAll() {
        cooldownUntilMs.clear()
        reasonByKey.clear()
    }

    private fun key(slot: String, model: String) = "$slot::$model"

    companion object {
        /** Gemini RPD resets at midnight Pacific Time. */
        fun msUntilMidnightPacific(): Long {
            val pt = ZoneId.of("America/Los_Angeles")
            val now = ZonedDateTime.now(pt)
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(pt)
            return Duration.between(now, nextMidnight).toMillis().coerceAtLeast(60_000L)
        }
    }
}
