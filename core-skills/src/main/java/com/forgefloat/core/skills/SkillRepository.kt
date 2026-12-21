package com.forgefloat.core.skills

import android.content.Context
import com.forgefloat.core.data.db.SkillDao
import com.forgefloat.core.data.db.SkillEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SkillRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val skillDao: SkillDao
) {
    fun observeAll(): Flow<List<SkillEntity>> = skillDao.observeSkills()

    suspend fun getEnabledSkills(): List<SkillEntity> = skillDao.getEnabledSkills()

    suspend fun readSkillMarkdown(id: String): String {
        val skill = skillDao.getById(id)
            ?: return "Skill '$id' not found. Check the skill index in your system prompt."
        return "# ${skill.name} (${skill.id})\n${skill.markdownBody}"
    }

    suspend fun saveSkill(
        id: String,
        name: String,
        description: String,
        tagsCsv: String,
        markdownBody: String,
        sourcePack: String = "ai_created",
        alwaysLoad: Boolean = false
    ): SkillEntity = withContext(Dispatchers.IO) {
        val cleanId = id.lowercase().replace(Regex("[^a-z0-9_-]"), "-").trim('-')
        val entity = SkillEntity(
            id = cleanId,
            name = name.trim(),
            description = description.trim().take(180),
            tagsCsv = tagsCsv,
            sourcePack = sourcePack,
            markdownBody = markdownBody.trim(),
            enabled = true,
            alwaysLoad = alwaysLoad
        )
        skillDao.upsert(entity)
        entity
    }

    suspend fun setEnabled(id: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        skillDao.getById(id)?.let { skillDao.upsert(it.copy(enabled = enabled)) }
    }

    /** Formats a skill cleanly back into standard `SKILL.md` for exporting to Rustudio. */
    fun toSkillMarkdownFile(skill: SkillEntity): String = buildString {
        appendLine("---")
        appendLine("id: ${skill.id}")
        appendLine("name: ${skill.name}")
        appendLine("description: ${skill.description}")
        appendLine("tags: [${skill.tagsCsv}]")
        appendLine("alwaysLoad: ${skill.alwaysLoad}")
        appendLine("---")
        appendLine()
        appendLine(skill.markdownBody.trim())
    }

    /**
     * Recursively loads every `.md` / `SKILL.md` inside `assets/skills/`
     * plus built-in companion fallback skill for Rustudio Android.
     */
    suspend fun seedBundledSkills() = withContext(Dispatchers.IO) {
        val discovered = mutableListOf<SkillEntity>()
        walkAssets("skills", discovered)

        // Guaranteed built-in Rustudio companion skill even before copying external packs
        discovered.add(
            SkillEntity(
                id = "rustudio-android-bridge",
                name = "Rustudio Android MCP Workflow",
                description = "Local 127.0.0.1:44755 MCP workflow, lazy tool discovery across 547 tools, and Android-specific quirks.",
                tagsCsv = "rustudio,mcp,android,roblox",
                sourcePack = "bundled_rustudio",
                enabled = true,
                alwaysLoad = false,
                markdownBody = """
                    # Rustudio Android MCP Guidelines
                    1. Always use `search_mcp_tools` → `get_mcp_tool_schema` → `call_mcp_tool` to find tools across Rustudio's 547 endpoints.
                    2. Inspect the hierarchy and read existing scripts before editing or deleting anything.
                    3. Known mobile Rustudio quirks to watch for:
                       - Screenshots may omit `ScreenGui` overlays; verify UI layout properties explicitly (`Size`, `Position`, `UIAspectRatioConstraint`).
                       - Play mode can default to server view; check client scripts carefully when diagnosing input or camera issues.
                       - `upload_asset` may not read arbitrary local device files directly.
                    4. If the local MCP bridge is stopped, switch to the configured SAF project folder tools to read/export `.luau` files.
                    5. After writing gameplay logic, check console output for nil-indexing or infinite `WaitForChild` yields.
                """.trimIndent()
            )
        )

        discovered.add(
            SkillEntity(
                id = "roblox-luau-core",
                name = "Core Modern Luau (Always-On)",
                description = "Strict typing, task library, clean services, zero deprecated APIs.",
                tagsCsv = "roblox,luau,core",
                sourcePack = "bundled_el4cteo",
                enabled = true,
                alwaysLoad = true,
                markdownBody = """
                    - Start scripts with `--!strict` where practical.
                    - Use `task.wait`, `task.spawn`, `task.defer`, `task.delay` (never legacy `wait`/`spawn`/`delay`).
                    - Always retrieve services with `game:GetService(...)`.
                    - Use `workspace:Raycast()` / `LinearVelocity` / `AlignPosition` (never deprecated `Ray.new`, `BodyVelocity`, or 2nd-arg `Instance.new`).
                    - Clean up event connections (Trove/Maid pattern or `:Disconnect()` on Destroy).
                    - Never trust client arguments on `RemoteEvent`/`RemoteFunction`; validate type, NaN (`x == x`), range, cooldown, and ownership on the server.
                """.trimIndent()
            )
        )

        discovered.addAll(Hard3DModelingSkills.ALL)
        discovered.addAll(CuratedRobloxSkills.all)
        skillDao.insertAllIgnore(discovered)
    }

    private fun walkAssets(path: String, out: MutableList<SkillEntity>) {
        val entries = runCatching { context.assets.list(path) }.getOrNull().orEmpty()
        for (entry in entries) {
            val full = "$path/$entry"
            val children = runCatching { context.assets.list(full) }.getOrNull().orEmpty()
            if (children.isNotEmpty()) {
                walkAssets(full, out)
            } else if (entry.endsWith(".md", ignoreCase = true)) {
                val raw = runCatching {
                    context.assets.open(full).bufferedReader().use { it.readText() }
                }.getOrNull() ?: continue
                parseSkillMarkdown(full, raw)?.let(out::add)
            }
        }
    }

    fun parseSkillMarkdown(sourcePath: String, raw: String): SkillEntity? {
        val normalized = raw.replace("\r\n", "\n").trimStart()
        val slugFallback = sourcePath
            .substringBeforeLast("/SKILL.md", missingDelimiterValue = sourcePath)
            .substringAfterLast("/")
            .removeSuffix(".md")
            .lowercase()
            .replace(Regex("[^a-z0-9_-]"), "-")

        val (frontmatter, body) = if (normalized.startsWith("---\n")) {
            val end = normalized.indexOf("\n---", startIndex = 4)
            if (end > 0) {
                normalized.substring(4, end) to normalized.substring(end + 4).trim()
            } else {
                "" to normalized
            }
        } else {
            "" to normalized
        }

        val map = mutableMapOf<String, String>()
        frontmatter.lines().forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                val k = line.substring(0, idx).trim().lowercase()
                val v = line.substring(idx + 1).trim().trim('"', '\'')
                map[k] = v
            }
        }

        if (body.isBlank()) return null
        val id = (map["id"] ?: map["name"] ?: slugFallback)
            .lowercase()
            .replace(Regex("[^a-z0-9_-]"), "-")
            .trim('-')
            .ifBlank { slugFallback }

        val sourcePack = when {
            "el4cteo" in sourcePath.lowercase() -> "bundled_el4cteo"
            "ash" in sourcePath.lowercase() -> "bundled_ash"
            "rustudio" in sourcePath.lowercase() -> "bundled_rustudio"
            else -> "custom"
        }

        return SkillEntity(
            id = id,
            name = map["name"] ?: id.replace('-', ' ').replaceFirstChar { it.uppercase() },
            description = (map["description"] ?: body.lineSequence().firstOrNull().orEmpty()).take(180),
            tagsCsv = (map["tags"] ?: "roblox,luau").removePrefix("[").removeSuffix("]"),
            sourcePack = sourcePack,
            markdownBody = body,
            enabled = true,
            alwaysLoad = map["alwaysload"].equals("true", ignoreCase = true)
        )
    }
}
