package com.forgefloat.core.data

import com.forgefloat.core.data.db.ChatDao
import com.forgefloat.core.data.db.ChatEntity
import com.forgefloat.core.data.db.McpDao
import com.forgefloat.core.data.db.McpServerEntity
import com.forgefloat.core.data.db.ProjectDao
import com.forgefloat.core.data.db.ProjectEntity
import com.forgefloat.core.data.security.KeystoreSecretVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultSeeder @Inject constructor(
    private val projectDao: ProjectDao,
    private val chatDao: ChatDao,
    private val mcpDao: McpDao
) {
    suspend fun ensureDefaults() = withContext(Dispatchers.IO) {
        if (projectDao.getById(DEFAULT_PROJECT_ID) == null) {
            projectDao.upsert(
                ProjectEntity(
                    id = DEFAULT_PROJECT_ID,
                    name = "My Roblox Game",
                    targetApp = "rustudio",
                    preferredPreset = "balanced"
                )
            )
            chatDao.upsert(
                ChatEntity(
                    id = DEFAULT_CHAT_ID,
                    projectId = DEFAULT_PROJECT_ID,
                    title = "Main Build Session"
                )
            )
        }
        if (mcpDao.getServerById(RUSTUDIO_SERVER_ID) == null) {
            mcpDao.upsertServer(
                McpServerEntity(
                    id = RUSTUDIO_SERVER_ID,
                    name = "Rustudio Android (Local)",
                    baseUrl = "http://127.0.0.1:44755/mcp",
                    protocolMode = "auto",
                    toolLoadingMode = "lazy",
                    enabled = true,
                    readOnlyMode = false,
                    requireWriteApproval = true,
                    authHeaderName = "Authorization",
                    authHeaderPrefix = "Bearer "
                )
            )
        }
        if (mcpDao.getServerById(STITCH_SERVER_ID) == null) {
            mcpDao.upsertServer(
                McpServerEntity(
                    id = STITCH_SERVER_ID,
                    name = "Google Stitch MCP (UI Design)",
                    baseUrl = "https://stitch.googleapis.com/mcp",
                    protocolMode = "stateful_2025",
                    toolLoadingMode = "direct",
                    enabled = false, // Auto-enables once user saves Stitch API key
                    readOnlyMode = false,
                    requireWriteApproval = true,
                    authHeaderName = "X-Goog-Api-Key",
                    authHeaderPrefix = "",
                    secretKeyAlias = KeystoreSecretVault.KEY_STITCH_API
                )
            )
        }
    }

    companion object {
        const val DEFAULT_PROJECT_ID = "default_roblox_project"
        const val DEFAULT_CHAT_ID = "default_build_chat"
        const val RUSTUDIO_SERVER_ID = "rustudio_local"
        const val STITCH_SERVER_ID = "google_stitch"
    }
}
