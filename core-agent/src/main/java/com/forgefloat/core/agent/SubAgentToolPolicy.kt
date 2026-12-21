package com.forgefloat.core.agent

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object SubAgentToolPolicy {

    /**
     * MAIN MANAGER AGENT tools ONLY (Strict Hub-and-Spoke, pure Gemini — NO Nano Banana 3 / list_artifacts).
     * Main Agent keeps context lean and delegates heavy work to isolated sub-agents.
     */
    val MAIN_AGENT_TOOLS: JsonArray = wrap(
        fn(
            name = "ask_user",
            desc = "Ask the user a crisp design or trade-off question with 2-4 tappable option chips instead of guessing and wasting edits.",
            props = mapOf(
                "question" to str("Concise question for the user."),
                "options_csv" to str("Comma-separated 2 to 4 short option labels.")
            ),
            required = listOf("question", "options_csv")
        ),
        fn(
            name = "dispatch_sub_agent",
            desc = "Delegate a focused task to ONE isolated sub-agent. Sub-agents cannot see each other's chat; only you talk to them and receive their compact report.",
            props = mapOf(
                "role" to str("Exact role ID: modeler_3d | scripter_luau | ui_builder | qa_verifier | researcher"),
                "task_brief" to str("Self-contained specification with exact stud dimensions, colors, file paths, or defects to fix."),
                "difficulty" to str("Precision level: HARD (default for modeler_3d & qa_verifier), MEDIUM, or LOW.")
            ),
            required = listOf("role", "task_brief")
        ),
        fn(
            name = "get_app_info",
            desc = "Inspect ForgeFloat runtime status, connected MCP servers, skills count, and active Gemini model/key pool chain.",
            props = emptyMap(),
            required = emptyList()
        ),
        fn(
            name = "get_archived_output",
            desc = "Retrieve full raw archived tool output by its SQLite row_id when ToolOutputScrubber truncated an earlier response.",
            props = mapOf("row_id" to str("Numeric archived turn row ID shown in the stub.")),
            required = listOf("row_id")
        ),
        fn(
            name = "read_skill",
            desc = "Load a skill summary if you need planning reference before delegating.",
            props = mapOf("skill_id" to str("Skill ID from system index.")),
            required = listOf("skill_id")
        ),
        fn(
            name = "save_skill",
            desc = "Create or update a reusable SKILL.md (requires user approval).",
            props = mapOf(
                "id" to str("Kebab-case ID."),
                "name" to str("Title."),
                "description" to str("1-line summary."),
                "tags_csv" to str("Tags."),
                "markdown_body" to str("Markdown instructions.")
            ),
            required = listOf("id", "name", "description", "markdown_body")
        ),
        fn(
            name = "search_history",
            desc = "Recall archived earlier user/manager turns via SQLite FTS4.",
            props = mapOf("query" to str("Search keywords.")),
            required = listOf("query")
        ),
        fn(
            name = "update_memory_card",
            desc = "Create or update the pinned Game Blueprint memory card so all isolated sub-agents stay synced across long sessions.",
            props = mapOf(
                "title" to str("Short card title, e.g. 'Game Blueprint'."),
                "content" to str("Compact Markdown summary of folders, Remotes, DataStore schema, and color palette.")
            ),
            required = listOf("title", "content")
        )
    )

    /** Scoped tools per isolated sub-agent. ZERO `dispatch_sub_agent` allowed! */
    fun toolsForSubAgent(role: SubAgentRole): JsonArray = when (role) {
        SubAgentRole.MODELER_3D,
        SubAgentRole.SCRIPTER_LUAU,
        SubAgentRole.UI_BUILDER -> wrap(
            fn("call_mcp_tool", "Invoke an MCP tool (Rustudio or Google Stitch). Always check schema first.", mapOf(
                "server_id" to str("MCP server ID (e.g. 'rustudio_local' or 'google_stitch')."),
                "tool_name" to str("Exact tool name."),
                "arguments_json" to str("Valid JSON object string.")
            ), listOf("server_id", "tool_name", "arguments_json")),
            fn("get_archived_output", "Retrieve full raw archived tool output by row_id.", mapOf(
                "row_id" to str("Numeric row ID from the scrubbed stub.")
            ), listOf("row_id")),
            fn("get_mcp_tool_schema", "Inspect JSON schema and write flag of an MCP tool.", mapOf(
                "server_id" to str("MCP server ID."),
                "tool_name" to str("Exact tool name.")
            ), listOf("server_id", "tool_name")),
            fn("read_skill", "Load a Roblox/3D/Stitch skill.", mapOf("skill_id" to str("Skill ID.")), listOf("skill_id")),
            fn("saf_patch", "Exact find-and-replace edit for a SAF project file (fails loudly if missing or ambiguous).", mapOf(
                "document_id" to str("SAF document ID."),
                "find_block" to str("Exact existing text to replace."),
                "replace_block" to str("Replacement text.")
            ), listOf("document_id", "find_block", "replace_block")),
            fn("search_mcp_tools", "Search all 547+ indexed MCP tools.", mapOf(
                "query" to str("Keywords."),
                "server_id" to str("Optional server ID.")
            ), listOf("query"))
        )

        SubAgentRole.QA_VERIFIER -> wrap(
            fn("call_mcp_tool", "Invoke a READ-ONLY MCP inspection/screenshot/console tool.", mapOf(
                "server_id" to str("MCP server ID (e.g. 'rustudio_local')."),
                "tool_name" to str("Exact tool name."),
                "arguments_json" to str("Valid JSON object string.")
            ), listOf("server_id", "tool_name", "arguments_json")),
            fn("get_archived_output", "Retrieve full raw archived tool output by row_id.", mapOf(
                "row_id" to str("Numeric row ID from the scrubbed stub.")
            ), listOf("row_id")),
            fn("get_mcp_tool_schema", "Inspect JSON schema and write flag of an MCP tool.", mapOf(
                "server_id" to str("MCP server ID."),
                "tool_name" to str("Exact tool name.")
            ), listOf("server_id", "tool_name")),
            fn("read_skill", "Load a QA/mobile/3D verification skill.", mapOf("skill_id" to str("Skill ID.")), listOf("skill_id")),
            fn("search_mcp_tools", "Search all 547+ indexed MCP tools.", mapOf(
                "query" to str("Keywords."),
                "server_id" to str("Optional server ID.")
            ), listOf("query"))
        )

        // RESEARCHER uses Gemini native `googleSearch` + `urlContext` with zero custom functionDeclarations!
        SubAgentRole.RESEARCHER -> buildJsonArray {}
    }

    private fun wrap(vararg decls: JsonObject): JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("functionDeclarations", buildJsonArray { decls.forEach { add(it) } })
        })
    }

    private fun str(desc: String) = buildJsonObject {
        put("type", "STRING")
        put("description", desc)
    }

    private fun fn(name: String, desc: String, props: Map<String, JsonObject>, required: List<String>) =
        buildJsonObject {
            put("name", name)
            put("description", desc)
            put("parameters", buildJsonObject {
                put("type", "OBJECT")
                put("properties", buildJsonObject { props.forEach { (k, v) -> put(k, v) } })
                if (required.isNotEmpty()) {
                    put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
                }
            })
        }
}
