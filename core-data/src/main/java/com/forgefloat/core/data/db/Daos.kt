package com.forgefloat.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun getById(id: String): ProjectEntity?

    @Upsert
    suspend fun upsert(project: ProjectEntity)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats WHERE projectId = :projectId ORDER BY updatedAt DESC")
    fun observeChats(projectId: String): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE id = :chatId")
    suspend fun getById(chatId: String): ChatEntity?

    @Upsert
    suspend fun upsert(chat: ChatEntity)

    @Query(
        """
        UPDATE chats SET
            rollingSummary = :summary,
            summaryCoversUpToRowId = :coversUpToRowId,
            updatedAt = :now
        WHERE id = :chatId
        """
    )
    suspend fun updateSummary(
        chatId: String,
        summary: String,
        coversUpToRowId: Long,
        now: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE chats SET
            totalPromptTokens = totalPromptTokens + :promptTokens,
            totalCachedTokens = totalCachedTokens + :cachedTokens,
            totalOutputTokens = totalOutputTokens + :outputTokens,
            updatedAt = :now
        WHERE id = :chatId
        """
    )
    suspend fun addTokenUsage(
        chatId: String,
        promptTokens: Long,
        cachedTokens: Long,
        outputTokens: Long,
        now: Long = System.currentTimeMillis()
    )
}

@Dao
interface TurnDao {
    @Query("SELECT * FROM stored_turns WHERE chatId = :chatId ORDER BY rowid ASC")
    fun observeTurns(chatId: String): Flow<List<StoredTurnEntity>>

    @Query("SELECT * FROM stored_turns WHERE chatId = :chatId ORDER BY rowid ASC")
    suspend fun getAllTurns(chatId: String): List<StoredTurnEntity>

    @Query("SELECT * FROM stored_turns WHERE chatId = :chatId AND rowid > :afterRowId ORDER BY rowid ASC")
    suspend fun getUncompactedTurns(chatId: String, afterRowId: Long): List<StoredTurnEntity>

    @Query("SELECT * FROM stored_turns WHERE rowid = :rowId")
    suspend fun getByRowId(rowId: Long): StoredTurnEntity?

    @Query("UPDATE stored_turns SET toolStubSummary = :stub WHERE rowid = :rowId")
    suspend fun updateToolStub(rowId: Long, stub: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(turn: StoredTurnEntity): Long

    @Query("UPDATE stored_turns SET compactedIntoSummaryAt = :timestamp WHERE rowid <= :upToRowId AND chatId = :chatId")
    suspend fun markCompacted(chatId: String, upToRowId: Long, timestamp: Long = System.currentTimeMillis())

    @Query(
        """
        SELECT stored_turns.* FROM stored_turns
        JOIN stored_turns_fts ON stored_turns.rowid = stored_turns_fts.docid
        WHERE stored_turns_fts MATCH :ftsQuery
          AND stored_turns.projectId = :projectId
        ORDER BY stored_turns.createdAt DESC
        LIMIT :limit
        """
    )
    suspend fun searchHistory(projectId: String, ftsQuery: String, limit: Int = 8): List<StoredTurnEntity>
}

@Dao
interface MemoryCardDao {
    @Query("SELECT * FROM memory_cards WHERE projectId = :projectId ORDER BY pinned DESC, updatedAt DESC")
    fun observeByProject(projectId: String): Flow<List<MemoryCardEntity>>

    @Query("SELECT * FROM memory_cards WHERE projectId = :projectId AND pinned = 1 ORDER BY updatedAt DESC")
    suspend fun getPinned(projectId: String): List<MemoryCardEntity>

    @Query("SELECT * FROM memory_cards WHERE projectId = :projectId AND LOWER(title) = LOWER(:title) LIMIT 1")
    suspend fun findByTitle(projectId: String, title: String): MemoryCardEntity?

    @Upsert
    suspend fun upsert(card: MemoryCardEntity)

    @Query("DELETE FROM memory_cards WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface McpDao {
    @Query("SELECT * FROM mcp_servers ORDER BY name ASC")
    fun observeServers(): Flow<List<McpServerEntity>>

    @Query("SELECT * FROM mcp_servers WHERE enabled = 1")
    suspend fun getEnabledServers(): List<McpServerEntity>

    @Query("SELECT * FROM mcp_servers WHERE id = :id")
    suspend fun getServerById(id: String): McpServerEntity?

    @Upsert
    suspend fun upsertServer(server: McpServerEntity)

    @Query("DELETE FROM mcp_tools WHERE serverId = :serverId")
    suspend fun clearToolsForServer(serverId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTools(tools: List<McpToolEntity>)

    @Transaction
    suspend fun replaceTools(serverId: String, tools: List<McpToolEntity>) {
        clearToolsForServer(serverId)
        insertTools(tools)
    }

    @Query("SELECT * FROM mcp_tools WHERE isPinnedDirect = 1")
    suspend fun getPinnedTools(): List<McpToolEntity>

    @Query("SELECT * FROM mcp_tools WHERE serverId = :serverId AND toolName = :toolName LIMIT 1")
    suspend fun getTool(serverId: String, toolName: String): McpToolEntity?

    @Query(
        """
        SELECT mcp_tools.* FROM mcp_tools
        JOIN mcp_tools_fts ON mcp_tools.rowid = mcp_tools_fts.docid
        WHERE mcp_tools_fts MATCH :ftsQuery
          AND (:serverId IS NULL OR mcp_tools.serverId = :serverId)
        LIMIT :limit
        """
    )
    suspend fun searchTools(ftsQuery: String, serverId: String? = null, limit: Int = 10): List<McpToolEntity>
}

@Dao
interface SkillDao {
    @Query("SELECT * FROM skills ORDER BY sourcePack ASC, name ASC")
    fun observeSkills(): Flow<List<SkillEntity>>

    @Query("SELECT * FROM skills WHERE enabled = 1 ORDER BY id ASC")
    suspend fun getEnabledSkills(): List<SkillEntity>

    @Query("SELECT * FROM skills WHERE id = :id")
    suspend fun getById(id: String): SkillEntity?

    @Upsert
    suspend fun upsert(skill: SkillEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(skills: List<SkillEntity>)
}

@Dao
interface AgentRunDao {
    @Query("SELECT * FROM agent_runs WHERE status IN ('RUNNING', 'RECOVERY_WAIT', 'AWAITING_APPROVAL', 'WAITING_NETWORK') ORDER BY updatedAt DESC LIMIT 1")
    fun observeActiveRun(): Flow<AgentRunEntity?>

    @Query("SELECT * FROM agent_runs WHERE runId = :runId")
    suspend fun getById(runId: String): AgentRunEntity?

    @Upsert
    suspend fun upsert(run: AgentRunEntity)
}

@Dao
interface ReliabilityLogDao {
    @Query("SELECT * FROM reliability_logs ORDER BY createdAt DESC LIMIT 200")
    fun observeRecent(): Flow<List<ReliabilityLogEntity>>

    @Insert
    suspend fun insert(log: ReliabilityLogEntity)
}
