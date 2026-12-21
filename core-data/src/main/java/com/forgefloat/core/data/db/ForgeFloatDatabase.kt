package com.forgefloat.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        ChatEntity::class,
        StoredTurnEntity::class,
        StoredTurnFts::class,
        MemoryCardEntity::class,
        McpServerEntity::class,
        McpToolEntity::class,
        McpToolFts::class,
        SkillEntity::class,
        AgentRunEntity::class,
        ReliabilityLogEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class ForgeFloatDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun chatDao(): ChatDao
    abstract fun turnDao(): TurnDao
    abstract fun memoryCardDao(): MemoryCardDao
    abstract fun mcpDao(): McpDao
    abstract fun skillDao(): SkillDao
    abstract fun agentRunDao(): AgentRunDao
    abstract fun reliabilityLogDao(): ReliabilityLogDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE mcp_servers ADD COLUMN authHeaderName TEXT NOT NULL DEFAULT 'Authorization'")
                db.execSQL("ALTER TABLE mcp_servers ADD COLUMN authHeaderPrefix TEXT NOT NULL DEFAULT 'Bearer '")
            }
        }
    }
}
