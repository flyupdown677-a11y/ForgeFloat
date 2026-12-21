package com.forgefloat.core.agent

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object BuiltInToolRegistry {
    /**
     * 9 fixed tools cover 547+ Rustudio MCP endpoints, all Roblox skills,
     * decoupled web search/fetch, FTS4 recall, and runtime self-info.
     * Keep order deterministic to hit Gemini Helium's 95% implicit cache discount!
     */
    val PINNED_TOOLS_JSON: JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("functionDeclarations", buildJsonArray {
                add(fn(
                    name = "call_mcp_tool",
                    desc = "Invoke a tool on a connected MCP server (e.g. Rustudio). Always check its schema via get_mcp_tool_schema first.",
                    props = mapOf(
                        "server_id" to str("Server ID such as 'rustudio_local'."),
                        "tool_name" to str("Exact MCP tool name returned by search_mcp_tools."),
                        "arguments_json" to str("Valid JSON object string matching the tool's input schema, e.g. '{\"path\":\"Workspace\"}'.")
                    ),
                    required = listOf("server_id", "tool_name", "arguments_json")
                ))
                add(fn(
                    name = "fetch_url",
                    desc = "Fetch and extract clean text from a public HTTP/HTTPS documentation webpage.",
                    props = mapOf("url" to str("Public https:// URL to read.")),
                    required = listOf("url")
                ))
                add(fn(
                    name = "get_app_info",
                    desc = "Inspect ForgeFloat runtime info: active model chain, connected MCP servers, skills count, memory preset, and SAF status.",
                    props = emptyMap(),
                    required = emptyList()
                ))
                add(fn(
                    name = "get_mcp_tool_schema",
                    desc = "Read the exact JSON input schema and read/write flag of an indexed MCP tool.",
                    props = mapOf(
                        "server_id" to str("MCP server ID."),
                        "tool_name" to str("Exact MCP tool name.")
                    ),
                    required = listOf("server_id", "tool_name")
                ))
                add(fn(
                    name = "read_skill",
                    desc = "Load the full Markdown instructions of a Roblox or Rustudio skill by ID.",
                    props = mapOf("skill_id" to str("Skill ID listed in your system prompt.")),
                    required = listOf("skill_id")
                ))
                add(fn(
                    name = "save_skill",
                    desc = "Create or update a reusable SKILL.md guide in the user's Skills Library (requires user approval).",
                    props = mapOf(
                        "id" to str("Kebab-case skill ID."),
                        "name" to str("Human-readable title."),
                        "description" to str("One-line summary."),
                        "tags_csv" to str("Comma-separated tags, e.g. 'roblox,ui,shop'."),
                        "markdown_body" to str("Markdown rules and Luau template.")
                    ),
                    required = listOf("id", "name", "description", "markdown_body")
                ))
                add(fn(
                    name = "search_history",
                    desc = "Search archived older chat turns and tool logs stored locally in SQLite FTS4.",
                    props = mapOf("query" to str("Keywords to find in earlier turns.")),
                    required = listOf("query")
                ))
                add(fn(
                    name = "search_mcp_tools",
                    desc = "Search all indexed MCP tools (including Rustudio's 547 tools) by keyword.",
                    props = mapOf(
                        "query" to str("Keywords like 'script', 'datastore', 'ui', 'rig', 'play', 'console'."),
                        "server_id" to str("Optional server ID filter.")
                    ),
                    required = listOf("query")
                ))
                add(fn(
                    name = "search_web",
                    desc = "Search the internet for up-to-date Roblox / Luau API docs and solutions.",
                    props = mapOf("query" to str("Focused search query.")),
                    required = listOf("query")
                ))
            })
        })
    }

    private fun str(desc: String) = buildJsonObject {
        put("type", "STRING")
        put("description", desc)
    }

    private fun fn(
        name: String,
        desc: String,
        props: Map<String, kotlinx.serialization.json.JsonObject>,
        required: List<String>
    ) = buildJsonObject {
        put("name", name)
        put("description", desc)
        put("parameters", buildJsonObject {
            put("type", "OBJECT")
            put("properties", buildJsonObject {
                props.forEach { (k, v) -> put(k, v) }
            })
            if (required.isNotEmpty()) {
                put("required", buildJsonArray { required.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            }
        })
    }
}
