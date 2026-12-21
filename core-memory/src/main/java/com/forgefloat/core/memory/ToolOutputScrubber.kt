package com.forgefloat.core.memory

import com.forgefloat.core.data.db.StoredTurnEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Two-stage token scrubber:
 * 1. Fresh tool output: minifies whitespace & caps huge blobs before saving.
 * 2. Older tool output (> toolOutputFullTurns ago): replaces payload in the API request
 *    with a tiny stub WHILE preserving exact functionResponse `id` + `name`
 *    (required by Gemini 3.8 Flash so it never throws HTTP 400).
 */
@Singleton
class ToolOutputScrubber @Inject constructor(
    private val json: Json
) {
    fun scrubFreshOutput(raw: String, maxChars: Int): String {
        val compact = raw
            .replace(Regex("[ \\t]{3,}"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        return if (compact.length <= maxChars) {
            compact
        } else {
            val omitted = compact.length - maxChars
            compact.take(maxChars) +
                "\n... [TRUNCATED $omitted chars. Narrow your search or read a specific range.]"
        }
    }

    fun makeStubSummary(rowId: Long, toolName: String, rawText: String): String {
        val lines = rawText.count { it == '\n' } + 1
        val firstLine = rawText.lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.take(80)
            .orEmpty()
        return "[Archived output #$rowId from $toolName ($lines lines, ${rawText.length} chars): $firstLine]"
    }

    /**
     * Returns rawPartsJson safe to send to Gemini. If [turn] is old, swaps its
     * giant response body for the stub while preserving paired id + name!
     */
    fun partsForPrompt(turn: StoredTurnEntity, keepFullToolBody: Boolean): String {
        if (!turn.isToolOutput || keepFullToolBody || turn.toolStubSummary.isNullOrBlank()) {
            return turn.rawPartsJson
        }
        return runCatching {
            val arr = json.parseToJsonElement(turn.rawPartsJson).jsonArray
            buildJsonArray {
                arr.forEach { elem ->
                    val obj = elem.jsonObject
                    val fr = obj["functionResponse"]?.jsonObject
                    if (fr != null) {
                        add(buildJsonObject {
                            put("functionResponse", buildJsonObject {
                                fr["id"]?.jsonPrimitive?.contentOrNull?.let { put("id", it) }
                                put("name", fr["name"]?.jsonPrimitive?.contentOrNull ?: "tool")
                                put("response", buildJsonObject {
                                    put("archived", true)
                                    put("summary", turn.toolStubSummary!!)
                                })
                            })
                        })
                    } else {
                        add(elem)
                    }
                }
            }.toString()
        }.getOrElse { turn.rawPartsJson }
    }
}
