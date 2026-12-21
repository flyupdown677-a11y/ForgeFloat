package com.forgefloat.core.memory

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil

data class TokenBudgetPreset(
    val id: String,
    val label: String,
    val primaryModel: String,
    val compactTriggerTokens: Int,
    val verbatimTailTurns: Int,
    val toolOutputFullTurns: Int,
    val maxSingleToolOutputChars: Int
) {
    companion object {
        val ECO = TokenBudgetPreset(
            id = "eco",
            label = "Eco",
            primaryModel = "gemini-3.5-flash-lite",
            compactTriggerTokens = 6_000,
            verbatimTailTurns = 4,
            toolOutputFullTurns = 1,
            maxSingleToolOutputChars = 6_000
        )
        val BALANCED = TokenBudgetPreset(
            id = "balanced",
            label = "Balanced",
            primaryModel = "gemini-3.8-flash",
            compactTriggerTokens = 10_000,
            verbatimTailTurns = 6,
            toolOutputFullTurns = 2,
            maxSingleToolOutputChars = 10_000
        )
        val DEEP = TokenBudgetPreset(
            id = "deep",
            label = "Deep Build",
            primaryModel = "gemini-3.8-flash",
            compactTriggerTokens = 20_000,
            verbatimTailTurns = 10,
            toolOutputFullTurns = 3,
            maxSingleToolOutputChars = 16_000
        )

        fun byId(id: String): TokenBudgetPreset = when (id.lowercase()) {
            "eco" -> ECO
            "deep" -> DEEP
            else -> BALANCED
        }
    }
}

/**
 * Fast, zero-dependency token estimator tuned slightly conservative
 * so code/JSON payloads trigger compaction *before* hitting API caps.
 */
@Singleton
class TokenEstimator @Inject constructor() {
    fun estimate(text: String): Int {
        if (text.isEmpty()) return 0
        val symbols = text.count { it in "{}[]()\"':;,=<>./\\|_-" }
        val codeDensity = symbols.toDouble() / text.length.toDouble()
        val charsPerToken = if (codeDensity > 0.14) 3.1 else 3.9
        return ceil(text.length / charsPerToken).toInt().coerceAtLeast(1)
    }

    fun formatCompact(tokens: Long): String = when {
        tokens >= 1_000_000 -> String.format("%.1fM", tokens / 1_000_000.0)
        tokens >= 1_000 -> String.format("%.1fk", tokens / 1_000.0)
        else -> tokens.toString()
    }
}
