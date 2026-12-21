package com.forgefloat.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val targetApp: String = "rustudio",
    val safFolderUri: String? = null,
    val preferredPreset: String = "balanced", // eco | balanced | deep
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "chats", indices = [Index("projectId")])
data class ChatEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val title: String,
    val rollingSummary: String = "",
    val summaryCoversUpToRowId: Long = 0L,
    val totalPromptTokens: Long = 0L,
    val totalCachedTokens: Long = 0L,
    val totalOutputTokens: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Stores EXACT serialized Gemini `parts` JSON (including `thoughtSignature`)
 * so multi-turn function calling never fails HTTP 400 on Gemini 3/4.
 */
@Entity(
    tableName = "stored_turns",
    indices = [Index("chatId"), Index("projectId"), Index("runId")]
)
data class StoredTurnEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "rowid")
    val rowId: Long = 0L,
    val projectId: String,
    val chatId: String,
    val runId: String? = null,
    val role: String, // "user" | "model" | "tool_response"
    val rawPartsJson: String,
    val displayMarkdown: String,
    val tokenEstimate: Int,
    val modelServed: String? = null,
    val isToolOutput: Boolean = false,
    val toolStubSummary: String? = null,
    val archivedOutputPath: String? = null,
    val compactedIntoSummaryAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Fts4(contentEntity = StoredTurnEntity::class)
@Entity(tableName = "stored_turns_fts")
data class StoredTurnFts(
    val role: String,
    val displayMarkdown: String,
    val toolStubSummary: String?
)

@Entity(tableName = "memory_cards", indices = [Index("projectId")])
data class MemoryCardEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val title: String,
    val content: String,
    val pinned: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "mcp_servers")
data class McpServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,                  // e.g. "http://127.0.0.1:44755/mcp"
    val protocolMode: String = "auto",    // auto | stateless_2026 | stateful_2025
    val toolLoadingMode: String = "lazy", // lazy (meta-search) | direct
    val enabled: Boolean = true,
    val readOnlyMode: Boolean = false,
    val requireWriteApproval: Boolean = true,
    val secretKeyAlias: String? = null,   // Points to encrypted token in KeystoreSecretVault
    val authHeaderName: String = "Authorization",
    val authHeaderPrefix: String = "Bearer ",
    val toolCount: Int = 0,
    val lastStatus: String = "disconnected",
    val lastCheckedAt: Long = 0L
)

/**
 * Holds ALL discovered MCP tools (e.g. 547 Rustudio tools) locally
 * so only ~10 tools are sent to Gemini per request.
 */
@Entity(
    tableName = "mcp_tools",
    indices = [Index(value = ["serverId", "toolName"], unique = true)]
)
data class McpToolEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "rowid")
    val rowId: Long = 0L,
    val serverId: String,
    val toolName: String,
    val description: String,
    val category: String,
    val inputSchemaJson: String,
    val isLikelyMutating: Boolean = true,
    val isPinnedDirect: Boolean = false
)

@Fts4(contentEntity = McpToolEntity::class)
@Entity(tableName = "mcp_tools_fts")
data class McpToolFts(
    val serverId: String,
    val toolName: String,
    val description: String,
    val category: String
)

@Entity(tableName = "skills")
data class SkillEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val tagsCsv: String,
    val sourcePack: String, // bundled_el4cteo | bundled_ash | bundled_rustudio | custom | ai_created
    val markdownBody: String,
    val enabled: Boolean = true,
    val alwaysLoad: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Checkpoint table for zero-stop auto-continue and reconnect resume.
 */
@Entity(tableName = "agent_runs", indices = [Index("chatId")])
data class AgentRunEntity(
    @PrimaryKey val runId: String,
    val projectId: String,
    val chatId: String,
    val status: String, // RUNNING | RECOVERY_WAIT | AWAITING_APPROVAL | WAITING_NETWORK | COMPLETED | STOPPED | FAILED
    val stepIndex: Int = 0,
    val maxSteps: Int = 18,
    val activeModelId: String,
    val continuationCount: Int = 0,
    val malformedRetryCount: Int = 0,
    val partialAssistantText: String = "",
    val pendingToolCallsJson: String? = null,
    val executedToolCallIdsJson: String = "[]", // Prevents double-executing mutating calls on resume
    val lastError: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reliability_logs", indices = [Index("createdAt")])
data class ReliabilityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val runId: String?,
    val modelRequested: String,
    val modelServed: String?,
    val eventType: String, // RETRY_429 | FAILOVER_RPD | RETRY_503 | MALFORMED_RECOVER | MAX_TOKEN_CONTINUE | COMPACT | NETWORK_RESUME
    val detail: String,
    val createdAt: Long = System.currentTimeMillis()
)
