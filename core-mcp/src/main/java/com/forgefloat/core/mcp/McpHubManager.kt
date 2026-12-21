package com.forgefloat.core.mcp

import com.forgefloat.core.data.db.McpDao
import com.forgefloat.core.data.db.McpServerEntity
import com.forgefloat.core.data.db.McpToolEntity
import com.forgefloat.core.data.db.toSafeFtsQuery
import com.forgefloat.core.data.security.KeystoreSecretVault
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class McpSyncSummary(
    val serverId: String,
    val protocolUsed: String,
    val toolCount: Int,
    val latencyMs: Long
)

@Singleton
class McpHubManager @Inject constructor(
    private val mcpDao: McpDao,
    private val vault: KeystoreSecretVault,
    private val json: Json
) {
    private val liveClients = ConcurrentHashMap<String, DualEraMcpClient>()

    suspend fun connectAndIndex(serverId: String): McpSyncSummary {
        val server = mcpDao.getServerById(serverId)
            ?: throw IllegalArgumentException("MCP server not found: $serverId")
        val token = server.secretKeyAlias?.let { vault.getSecret(it) }
        val start = System.currentTimeMillis()
        val client = DualEraMcpClient(server, token, json)

        return try {
            val proto = client.connectAndDiscover()
            val discovered = client.listAllTools()
            val entities = discovered.map { t ->
                McpToolEntity(
                    serverId = server.id,
                    toolName = t.name,
                    description = t.description,
                    category = t.category,
                    inputSchemaJson = t.inputSchemaJson,
                    isLikelyMutating = t.isLikelyMutating,
                    isPinnedDirect = isCorePinnedName(t.name)
                )
            }
            mcpDao.replaceTools(server.id, entities)
            mcpDao.upsertServer(
                server.copy(
                    toolCount = entities.size,
                    lastStatus = "connected ($proto)",
                    lastCheckedAt = System.currentTimeMillis()
                )
            )
            liveClients[server.id] = client
            McpSyncSummary(server.id, proto, entities.size, System.currentTimeMillis() - start)
        } catch (e: Exception) {
            mcpDao.upsertServer(
                server.copy(
                    lastStatus = "error: ${e.message?.take(80)}",
                    lastCheckedAt = System.currentTimeMillis()
                )
            )
            throw e
        }
    }

    /** Meta-tool #1: Search all 547+ indexed tools locally in milliseconds via FTS4. */
    suspend fun searchTools(query: String, serverId: String? = null, limit: Int = 10): String {
        val fts = query.toSafeFtsQuery()
        if (fts.isBlank()) return "Provide keywords like 'script', 'datastore', 'rig', 'play', or 'ui'."
        val hits = mcpDao.searchTools(fts, serverId, limit)
        if (hits.isEmpty()) return "No MCP tools matched '$query'."
        return hits.joinToString("\n") { t ->
            val mode = if (t.isLikelyMutating) "WRITE" else "READ"
            "- [${t.serverId}] ${t.toolName} ($mode, ${t.category}): ${t.description.take(120)}"
        }
    }

    /** Meta-tool #2: Fetch exact JSON Schema only for the tool Gemini wants to call. */
    suspend fun getToolSchema(serverId: String, toolName: String): String {
        val tool = mcpDao.getTool(serverId, toolName)
            ?: return "Tool '$toolName' not found on server '$serverId'. Call search_mcp_tools first."
        return "Server: $serverId\nTool: $toolName\nMutating: ${tool.isLikelyMutating}\nSchema: ${tool.inputSchemaJson}"
    }

    suspend fun requiresApproval(serverId: String, toolName: String): Boolean {
        val server = mcpDao.getServerById(serverId) ?: return true
        if (!server.requireWriteApproval) return false
        val tool = mcpDao.getTool(serverId, toolName) ?: return true
        return tool.isLikelyMutating
    }

    suspend fun isBlockedByReadOnly(serverId: String, toolName: String): Boolean {
        val server = mcpDao.getServerById(serverId) ?: return true
        if (!server.readOnlyMode) return false
        val tool = mcpDao.getTool(serverId, toolName) ?: return true
        return tool.isLikelyMutating
    }

    /** Meta-tool #3: Execute tool against live MCP server (reconnects once if dropped). */
    suspend fun callTool(serverId: String, toolName: String, arguments: JsonObject): String =
        callToolStructured(serverId, toolName, arguments).let { res ->
            if (res.isError) "MCP_TOOL_ERROR: ${res.text}" else res.text
        }

    /** Structured variant that preserves MCP `type: "image"` blocks for Gemini inlineData. */
    suspend fun callToolStructured(serverId: String, toolName: String, arguments: JsonObject): McpCallResult {
        if (isBlockedByReadOnly(serverId, toolName)) {
            return McpCallResult("BLOCKED: Server '$serverId' is set to Read-Only Mode.", isError = true)
        }
        val client = liveClients[serverId] ?: run {
            connectAndIndex(serverId)
            liveClients[serverId] ?: error("Failed to connect to $serverId")
        }
        return runCatching { client.callToolStructured(toolName, arguments) }.getOrElse {
            // Reconnect once if Rustudio Android restarted its foreground MCP bridge
            connectAndIndex(serverId)
            liveClients[serverId]!!.callToolStructured(toolName, arguments)
        }
    }

    suspend fun liveStatusLine(): String {
        val servers = mcpDao.getEnabledServers()
        if (servers.isEmpty()) return "MCP: None configured"
        return "MCP: " + servers.joinToString(" | ") {
            "${it.name}: ${it.lastStatus}, ${it.toolCount} tools"
        }
    }

    /** Pin only a tiny handful of essentials; everything else stays lazy via FTS4. */
    private fun isCorePinnedName(name: String): Boolean {
        val n = name.lowercase()
        return n in setOf("get_tree", "script_read", "run_luau", "get_console_output")
    }
}
