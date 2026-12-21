package com.forgefloat.core.memory

import com.forgefloat.core.data.db.ChatDao
import com.forgefloat.core.data.db.ReliabilityLogDao
import com.forgefloat.core.data.db.ReliabilityLogEntity
import com.forgefloat.core.data.db.TurnDao
import com.forgefloat.core.data.db.toSafeFtsQuery
import com.forgefloat.core.gemini.GeminiHistorySanitizer
import com.forgefloat.core.gemini.GeminiMessageInput
import com.forgefloat.core.gemini.GeminiSseClient
import com.forgefloat.core.gemini.ModelCapabilityProfile
import com.forgefloat.core.gemini.ThinkingLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RollingSummarizer @Inject constructor(
    private val chatDao: ChatDao,
    private val turnDao: TurnDao,
    private val logDao: ReliabilityLogDao,
    private val sseClient: GeminiSseClient,
    private val sanitizer: GeminiHistorySanitizer
) {
    /**
     * Uses ultra-cheap `gemini-3.5-flash-lite` (LOW thinking) to compress old turns
     * into a crisp structured ~400-token Game-State Summary, cutting future prompts dramatically.
     */
    suspend fun compactOldTurns(
        chatId: String,
        apiKey: String,
        keepTailCount: Int = 6,
        summarizerModel: String = "gemini-3.5-flash-lite"
    ): Boolean = withContext(Dispatchers.IO) {
        val chat = chatDao.getById(chatId) ?: return@withContext false
        val uncompacted = turnDao.getUncompactedTurns(chatId, chat.summaryCoversUpToRowId)
        if (uncompacted.size <= keepTailCount) return@withContext false

        var cutoffIdx = uncompacted.size - keepTailCount
        while (cutoffIdx > 0 && uncompacted[cutoffIdx].isToolOutput) {
            cutoffIdx--
        }
        if (cutoffIdx <= 0) return@withContext false

        val toCompress = uncompacted.subList(0, cutoffIdx)
        val transcript = toCompress.joinToString("\n") { t ->
            val label = when {
                t.isToolOutput -> "TOOL"
                t.role == "model" -> "AI"
                else -> "USER"
            }
            val snippet = (t.toolStubSummary ?: t.displayMarkdown).take(600)
            "$label: $snippet"
        }

        val prompt = buildString {
            appendLine("Update this structured Roblox game-dev rolling memory summary. Keep it UNDER 400 tokens. Preserve exact script paths, RemoteEvent names, bugs/fixes, and next step. Drop fluff.")
            appendLine()
            appendLine("Use ONLY these headings:")
            appendLine("- **Game Goal:**")
            appendLine("- **Hierarchy:**")
            appendLine("- **Completed:**")
            appendLine("- **Known Issues:**")
            appendLine("- **User Rules:**")
            appendLine("- **Active Checkpoint:**")
            appendLine()
            if (chat.rollingSummary.isNotBlank()) {
                appendLine("=== EXISTING SUMMARY ===")
                appendLine(chat.rollingSummary)
                appendLine()
            }
            appendLine("=== NEW TURNS TO MERGE ===")
            appendLine(transcript)
        }

        val body = sanitizer.buildRequestBody(
            profile = ModelCapabilityProfile.forModel(summarizerModel),
            systemInstruction = "You are a concise technical memory compressor.",
            contents = listOf(GeminiMessageInput("user", sanitizer.buildTextTurn(prompt))),
            toolsJson = null,
            thinkingLevel = ThinkingLevel.LOW,
            cachedContentName = null,
            patches = emptySet()
        )

        val result = runCatching {
            sseClient.streamGenerateContent(
                modelId = summarizerModel,
                apiKey = apiKey,
                body = body,
                onTextDelta = { _, _ -> }
            )
        }.getOrNull() ?: return@withContext false

        val newSummary = result.text.trim()
        if (newSummary.isBlank()) return@withContext false

        val upToRowId = toCompress.last().rowId
        chatDao.updateSummary(chatId, newSummary, upToRowId)
        turnDao.markCompacted(chatId, upToRowId)
        chatDao.addTokenUsage(
            chatId = chatId,
            promptTokens = result.usage.promptTokens,
            cachedTokens = result.usage.cachedContentTokens,
            outputTokens = result.usage.outputTokens
        )
        logDao.insert(
            ReliabilityLogEntity(
                runId = null,
                modelRequested = summarizerModel,
                modelServed = result.modelServed,
                eventType = "COMPACT",
                detail = "Compressed ${toCompress.size} turns up to row #$upToRowId"
            )
        )
        true
    }

    /** On-demand FTS4 recall tool (`search_history`) so old code is never truly lost. */
    suspend fun recallHistory(projectId: String, query: String, limit: Int = 6): String {
        val fts = query.toSafeFtsQuery()
        if (fts.isBlank()) return "No searchable terms."
        val hits = turnDao.searchHistory(projectId, fts, limit)
        if (hits.isEmpty()) return "No matching history found for '$query'."
        return hits.joinToString("\n---\n") { t ->
            "[row #${t.rowId} | ${t.role}] ${t.displayMarkdown.take(500)}"
        }
    }
}
