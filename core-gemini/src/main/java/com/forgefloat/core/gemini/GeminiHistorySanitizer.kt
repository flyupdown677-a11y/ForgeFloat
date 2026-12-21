package com.forgefloat.core.gemini

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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

data class GeminiMessageInput(
    val role: String,             // "user" | "model"
    val rawPartsJson: String      // Exact serialized JsonArray of Gemini `Part` objects
)

@Singleton
class GeminiHistorySanitizer @Inject constructor(
    private val json: Json
) {
    fun buildRequestBody(
        profile: ModelCapabilityProfile,
        systemInstruction: String,
        contents: List<GeminiMessageInput>,
        toolsJson: JsonArray?,
        thinkingLevel: ThinkingLevel,
        cachedContentName: String?,
        patches: Set<PayloadPatch>,
        forceToolModeAny: Boolean = false
    ): JsonObject {
        val cleanContents = sanitizeContents(contents, patches)

        return buildJsonObject {
            if (systemInstruction.isNotBlank()) {
                put("systemInstruction", buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", systemInstruction) })
                    })
                })
            }

            if (cachedContentName != null &&
                profile.supportsExplicitCaching &&
                PayloadPatch.DROP_CACHED_CONTENT_ID !in patches
            ) {
                put("cachedContent", cachedContentName)
            }

            put("contents", cleanContents)

            if (toolsJson != null && toolsJson.isNotEmpty()) {
                put("tools", toolsJson)
                if (forceToolModeAny) {
                    put("toolConfig", buildJsonObject {
                        put("functionCallingConfig", buildJsonObject {
                            put("mode", "ANY")
                        })
                    })
                }
            }

            put("generationConfig", buildJsonObject {
                put("maxOutputTokens", profile.defaultMaxOutputTokens)
                if (PayloadPatch.STRIP_UNSUPPORTED_PARAMS !in patches) {
                    if (profile.supportsThinkingLevel) {
                        put("thinkingConfig", buildJsonObject {
                            put("thinkingLevel", profile.clampThinkingLevel(thinkingLevel).name)
                        })
                    }
                    if (profile.sendsSamplingParams) {
                        put("temperature", 0.4)
                    }
                }
            })
        }
    }

    /**
     * Repairs 400 errors caused by:
     * 1. Missing thoughtSignature on historic functionCall parts across model switches
     * 2. Mismatched functionResponse IDs / orphaned functionResponse turns
     */
    private fun sanitizeContents(
        messages: List<GeminiMessageInput>,
        patches: Set<PayloadPatch>
    ): JsonArray {
        val foldOrphans = PayloadPatch.FOLD_ORPHAN_FUNCTION_TURNS in patches
        val repairIds = PayloadPatch.REPAIR_FUNCTION_RESPONSE_IDS in patches

        val lastCallIds = ArrayDeque<Pair<String?, String>>() // (id, name)

        return buildJsonArray {
            messages.forEachIndexed { idx, msg ->
                val rawParts = runCatching { json.parseToJsonElement(msg.rawPartsJson).jsonArray }
                    .getOrElse { buildJsonArray { add(buildJsonObject { put("text", msg.rawPartsJson) }) } }

                val hasFuncCall = rawParts.any { it.jsonObject.containsKey("functionCall") }
                val hasFuncResp = rawParts.any { it.jsonObject.containsKey("functionResponse") }
                val isRecentTurn = idx >= messages.size - 2

                val outParts = when {
                    foldOrphans && !isRecentTurn && (hasFuncCall || hasFuncResp) -> {
                        val summary = rawParts.joinToString("; ") { elem ->
                            val o = elem.jsonObject
                            when {
                                o.containsKey("functionCall") -> {
                                    val fc = o["functionCall"]!!.jsonObject
                                    "[Called tool: ${fc["name"]?.jsonPrimitive?.contentOrNull}]"
                                }
                                o.containsKey("functionResponse") -> {
                                    val fr = o["functionResponse"]!!.jsonObject
                                    "[Tool result from: ${fr["name"]?.jsonPrimitive?.contentOrNull}]"
                                }
                                o.containsKey("text") -> o["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                else -> ""
                            }
                        }.ifBlank { "[Previous tool step completed]" }
                        buildJsonArray { add(buildJsonObject { put("text", summary) }) }
                    }

                    repairIds && hasFuncResp -> buildJsonArray {
                        rawParts.forEach { elem ->
                            val o = elem.jsonObject
                            val fr = o["functionResponse"]?.jsonObject
                            if (fr != null) {
                                val matched = lastCallIds.removeFirstOrNull()
                                add(buildJsonObject {
                                    put("functionResponse", buildJsonObject {
                                        val idVal = fr["id"]?.jsonPrimitive?.contentOrNull ?: matched?.first
                                        val nameVal = fr["name"]?.jsonPrimitive?.contentOrNull ?: matched?.second ?: "unknown"
                                        if (idVal != null) put("id", idVal)
                                        put("name", nameVal)
                                        put("response", fr["response"] ?: buildJsonObject {})
                                    })
                                })
                            } else {
                                add(elem)
                            }
                        }
                    }

                    else -> rawParts
                }

                // Track functionCall IDs/names for immediate next turn pairing
                if (hasFuncCall) {
                    rawParts.forEach { elem ->
                        val fc = elem.jsonObject["functionCall"]?.jsonObject
                        if (fc != null) {
                            lastCallIds.addLast(
                                fc["id"]?.jsonPrimitive?.contentOrNull to
                                    (fc["name"]?.jsonPrimitive?.contentOrNull ?: "unknown")
                            )
                        }
                    }
                }

                val geminiRole = if (msg.role == "model") "model" else "user"
                add(buildJsonObject {
                    put("role", geminiRole)
                    put("parts", outParts)
                })
            }
        }
    }

    /** Creates a valid functionResponse turn preserving exact paired id + name. */
    fun buildFunctionResponseTurn(
        callId: String?,
        toolName: String,
        resultObject: JsonObject
    ): String = buildJsonArray {
        add(buildJsonObject {
            put("functionResponse", buildJsonObject {
                if (callId != null) put("id", callId)
                put("name", toolName)
                put("response", resultObject)
            })
        })
    }.toString()

    fun buildTextTurn(text: String): String = buildJsonArray {
        add(buildJsonObject { put("text", text) })
    }.toString()
}
