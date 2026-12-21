package com.forgefloat.core.mcp

import com.forgefloat.core.data.db.McpServerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class DiscoveredMcpTool(
    val name: String,
    val description: String,
    val category: String,
    val inputSchemaJson: String,
    val isLikelyMutating: Boolean
)

data class McpImageBlock(
    val mimeType: String,
    val base64Data: String
)

data class McpCallResult(
    val text: String,
    val images: List<McpImageBlock> = emptyList(),
    val isError: Boolean = false
)

class DualEraMcpClient(
    private val server: McpServerEntity,
    private val bearerToken: String?,
    private val json: Json
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val reqId = AtomicInteger(1)
    private var sessionId: String? = null
    private var activeProtocol: String = when (server.protocolMode) {
        "stateless_2026" -> PROTO_2026
        "stateful_2025" -> PROTO_2025
        else -> PROTO_UNKNOWN
    }

    suspend fun connectAndDiscover(): String = withContext(Dispatchers.IO) {
        when (server.protocolMode) {
            "stateless_2026" -> {
                activeProtocol = PROTO_2026
                rpc("server/discover", buildJsonObject {})
            }
            "stateful_2025" -> {
                handshakeStateful()
            }
            else -> {
                // Auto-detect: try 2026-07-28 stateless discover first; fall back cleanly to Rustudio 2025-x!
                val tried2026 = runCatching {
                    activeProtocol = PROTO_2026
                    rpc("server/discover", buildJsonObject {})
                }
                if (tried2026.isFailure) {
                    sessionId = null
                    handshakeStateful()
                }
            }
        }
        activeProtocol
    }

    suspend fun listAllTools(): List<DiscoveredMcpTool> = withContext(Dispatchers.IO) {
        val out = mutableListOf<DiscoveredMcpTool>()
        var cursor: String? = null
        var pages = 0
        do {
            val params = buildJsonObject {
                if (!cursor.isNullOrBlank()) put("cursor", cursor)
            }
            val result = rpc("tools/list", params)
            val tools = result["tools"]?.jsonArray.orEmpty()
            tools.forEach { elem ->
                val obj = elem.jsonObject
                val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val desc = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val schema = obj["inputSchema"]?.toString() ?: """{"type":"object","properties":{}}"""
                out.add(
                    DiscoveredMcpTool(
                        name = name,
                        description = desc.take(300),
                        category = inferCategory(name),
                        inputSchemaJson = schema,
                        isLikelyMutating = inferMutating(name)
                    )
                )
            }
            cursor = result["nextCursor"]?.jsonPrimitive?.contentOrNull
            pages++
        } while (!cursor.isNullOrBlank() && pages < 25)
        out
    }

    suspend fun callTool(name: String, arguments: JsonObject): String =
        callToolStructured(name, arguments).let { res ->
            val imgNote = if (res.images.isNotEmpty()) {
                "\n[Attached ${res.images.size} image(s) as inlineData]"
            } else ""
            if (res.isError) "MCP_TOOL_ERROR: ${res.text}$imgNote" else "${res.text}$imgNote"
        }

    suspend fun callToolStructured(name: String, arguments: JsonObject): McpCallResult =
        withContext(Dispatchers.IO) {
            val result = rpc(
                method = "tools/call",
                params = buildJsonObject {
                    put("name", name)
                    put("arguments", arguments)
                }
            )
            // Extract standard MCP content[] entries cleanly — NEVER stringify raw image base64 as text!
            val contentArr = result["content"]?.jsonArray
            val textParts = mutableListOf<String>()
            val imageBlocks = mutableListOf<McpImageBlock>()

            contentArr?.forEach { item ->
                val o = item.jsonObject
                val type = o["type"]?.jsonPrimitive?.contentOrNull
                if (type == "image") {
                    val data = o["data"]?.jsonPrimitive?.contentOrNull
                    val mime = o["mimeType"]?.jsonPrimitive?.contentOrNull ?: "image/png"
                    if (!data.isNullOrBlank()) {
                        imageBlocks.add(McpImageBlock(mimeType = mime, base64Data = data))
                        textParts.add("[Image captured: $mime — passed directly as visual input]")
                    }
                } else {
                    val t = o["text"]?.jsonPrimitive?.contentOrNull
                    if (!t.isNullOrBlank()) textParts.add(t)
                    else textParts.add(o.toString())
                }
            }

            val formatted = textParts.joinToString("\n").takeIf { it.isNotBlank() } ?: result.toString()
            val isError = result["isError"]?.jsonPrimitive?.contentOrNull == "true"
            McpCallResult(text = formatted, images = imageBlocks, isError = isError)
        }

    private fun handshakeStateful() {
        activeProtocol = PROTO_2025
        rpc(
            method = "initialize",
            params = buildJsonObject {
                put("protocolVersion", PROTO_2025)
                put("capabilities", buildJsonObject {})
                put("clientInfo", buildJsonObject {
                    put("name", "ForgeFloat")
                    put("version", "0.1.0")
                })
            }
        )
        notify("notifications/initialized")
    }

    private fun rpc(method: String, params: JsonObject): JsonObject {
        val effectiveParams = if (activeProtocol == PROTO_2026) {
            buildJsonObject {
                params.forEach { (k, v) -> put(k, v) }
                put("_meta", buildJsonObject {
                    put("io.modelcontextprotocol/protocolVersion", PROTO_2026)
                    put("io.modelcontextprotocol/clientInfo", buildJsonObject {
                        put("name", "ForgeFloat")
                        put("version", "0.1.0")
                    })
                    put("io.modelcontextprotocol/clientCapabilities", buildJsonObject {})
                })
            }
        } else params

        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", reqId.getAndIncrement())
            put("method", method)
            put("params", effectiveParams)
        }
        val raw = postJson(payload.toString())
        val obj = extractJsonRpcObject(raw)
        obj["error"]?.let { throw IOException("MCP error ($method): $it") }
        return obj["result"]?.jsonObject ?: buildJsonObject {}
    }

    private fun notify(method: String) {
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("method", method)
        }
        runCatching { postJson(payload.toString()) }
    }

    private fun postJson(body: String): String {
        val req = Request.Builder()
            .url(server.baseUrl)
            .addHeader("Accept", "application/json, text/event-stream")
            .apply {
                if (activeProtocol != PROTO_2026) {
                    sessionId?.let { addHeader("Mcp-Session-Id", it) }
                }
                if (!bearerToken.isNullOrBlank()) {
                    val headerName = server.authHeaderName.ifBlank { "Authorization" }
                    addHeader(headerName, "${server.authHeaderPrefix}$bearerToken")
                }
            }
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(req).execute().use { res ->
            res.header("Mcp-Session-Id")?.let { sessionId = it }
            val text = res.body.string()
            if (!res.isSuccessful) {
                throw IOException("MCP HTTP ${res.code} from ${server.name}: ${text.take(250)}")
            }
            return text
        }
    }

    private fun extractJsonRpcObject(raw: String): JsonObject {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return buildJsonObject {}
        if (trimmed.startsWith("{")) return json.parseToJsonElement(trimmed).jsonObject
        val ssePayload = trimmed.lineSequence()
            .filter { it.startsWith("data:") }
            .map { it.removePrefix("data:").trim() }
            .lastOrNull { it.startsWith("{") }
            ?: throw IOException("Unexpected non-JSON MCP response")
        return json.parseToJsonElement(ssePayload).jsonObject
    }

    private fun inferCategory(name: String): String {
        val n = name.lowercase()
        return when {
            "script" in n || "luau" in n || "code" in n -> "scripting"
            "anim" in n || "rig" in n -> "animation"
            "ui" in n || "gui" in n -> "ui"
            "tree" in n || "instance" in n || "part" in n || "model" in n -> "scene"
            "play" in n || "shot" in n || "console" in n || "debug" in n -> "playtest"
            "publish" in n || "badge" in n || "asset" in n || "upload" in n -> "publishing"
            "data" in n || "store" in n -> "datastore"
            else -> "general"
        }
    }

    /** Conservative default: unknown tools are treated as MUTATING (requires Approve/Deny!). */
    private fun inferMutating(name: String): Boolean {
        val n = name.lowercase()
        val mutatingWords = listOf(
            "write", "edit", "create", "delete", "remove", "run", "exec", "eval",
            "set", "update", "patch", "insert", "clone", "move", "upload", "publish",
            "play", "stop", "save", "apply", "destroy", "clear", "import", "rename"
        )
        if (mutatingWords.any { it in n }) return true
        val readWords = listOf(
            "read", "get", "list", "search", "find", "grep", "inspect",
            "tree", "shot", "console", "info", "status", "metrics", "gpu", "mesh_cost"
        )
        return readWords.none { it in n }
    }

    companion object {
        const val PROTO_2026 = "2026-07-28"
        const val PROTO_2025 = "2025-11-25"
        const val PROTO_UNKNOWN = "unknown"
    }
}
