package com.forgefloat.core.gemini

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

class GeminiHttpException(val parsed: ParsedGeminiError) : IOException(parsed.message)

@Singleton
class GeminiSseClient @Inject constructor(
    private val json: Json,
    private val errorParser: GeminiErrorParser
) {
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS) // Prevents client-side 499 cuts on long code gen
        .retryOnConnectionFailure(true)
        .build()

    suspend fun streamGenerateContent(
        modelId: String,
        apiKey: String,
        body: JsonObject,
        onTextDelta: (delta: String, fullText: String) -> Unit
    ): GeminiStreamResult = withContext(Dispatchers.IO) {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:streamGenerateContent?alt=sse"
        val request = Request.Builder()
            .url(url)
            // Send key via header — never query string — so it stays out of URL logs
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val call = http.newCall(request)
        val mergedParts = mutableListOf<JsonElement>()
        val textBuffer = StringBuilder()
        val functionCalls = mutableListOf<GeminiFunctionCall>()
        var finishReason: String? = null
        var finishMessage: String? = null
        var modelServed: String? = null
        var usage = GeminiUsage()
        var inStreamError: ParsedGeminiError? = null

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errText = response.body.string()
                    val parsed = errorParser.parseHttpError(
                        httpCode = response.code,
                        rawBody = errText,
                        retryAfterHeader = response.header("Retry-After")
                    )
                    throw GeminiHttpException(parsed)
                }

                val source = response.body.source()
                val eventData = StringBuilder()

                while (true) {
                    val line = source.readUtf8Line() ?: break
                    when {
                        line.startsWith("data:") -> {
                            eventData.append(line.removePrefix("data:").trimStart())
                        }
                        line.isBlank() && eventData.isNotEmpty() -> {
                            val chunkRaw = eventData.toString()
                            eventData.clear()
                            if (chunkRaw == "[DONE]") break

                            val chunk = runCatching { json.parseToJsonElement(chunkRaw).jsonObject }.getOrNull()
                                ?: continue

                            // Catch SSE 200-OK embedded error payloads!
                            chunk["error"]?.jsonObject?.let { errObj ->
                                inStreamError = errorParser.parseErrorObject(
                                    httpCode = null,
                                    errorObj = errObj,
                                    fallbackMessage = chunkRaw.take(400)
                                )
                                return@use
                            }

                            chunk["modelVersion"]?.jsonPrimitive?.contentOrNull?.let { modelServed = it }
                            chunk["usageMetadata"]?.jsonObject?.let { u ->
                                usage = GeminiUsage(
                                    promptTokens = u["promptTokenCount"]?.jsonPrimitive?.longOrNull ?: usage.promptTokens,
                                    cachedContentTokens = u["cachedContentTokenCount"]?.jsonPrimitive?.longOrNull ?: usage.cachedContentTokens,
                                    outputTokens = u["candidatesTokenCount"]?.jsonPrimitive?.longOrNull ?: usage.outputTokens,
                                    thoughtsTokens = u["thoughtsTokenCount"]?.jsonPrimitive?.longOrNull ?: usage.thoughtsTokens
                                )
                            }

                            val candidate = chunk["candidates"]?.jsonArray?.firstOrNull()?.jsonObject ?: continue
                            candidate["finishReason"]?.jsonPrimitive?.contentOrNull?.let { finishReason = it }
                            candidate["finishMessage"]?.jsonPrimitive?.contentOrNull?.let { finishMessage = it }

                            val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray ?: continue
                            for (partElem in parts) {
                                val partObj = partElem.jsonObject
                                val isThought = partObj["thought"]?.jsonPrimitive?.booleanOrNull == true
                                val textChunk = partObj["text"]?.jsonPrimitive?.contentOrNull
                                val fcObj = partObj["functionCall"]?.jsonObject

                                if (fcObj != null) {
                                    // Preserve raw part verbatim (includes thoughtSignature!)
                                    mergedParts.add(partObj)
                                    functionCalls.add(
                                        GeminiFunctionCall(
                                            id = fcObj["id"]?.jsonPrimitive?.contentOrNull,
                                            name = fcObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                            args = fcObj["args"]?.jsonObject ?: buildJsonObject {}
                                        )
                                    )
                                } else if (textChunk != null && !isThought && !partObj.containsKey("thoughtSignature")) {
                                    appendMergedPlainText(mergedParts, textChunk)
                                    textBuffer.append(textChunk)
                                    onTextDelta(textChunk, textBuffer.toString())
                                } else {
                                    // Preserves thought parts AND text parts carrying thoughtSignature
                                    mergedParts.add(partObj)
                                    if (textChunk != null && !isThought) {
                                        textBuffer.append(textChunk)
                                        onTextDelta(textChunk, textBuffer.toString())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce // True user Stop — never swallow!
        } catch (ghe: GeminiHttpException) {
            throw ghe
        } catch (io: IOException) {
            // Treat mid-stream socket drops / proxy resets as resumable 499/network error
            throw GeminiHttpException(
                ParsedGeminiError(
                    httpCode = 499,
                    status = "CANCELLED",
                    message = io.message ?: "Stream connection dropped",
                    kind = GeminiErrorKind.NETWORK_DISCONNECT
                )
            )
        }

        GeminiStreamResult(
            text = textBuffer.toString(),
            rawParts = JsonArray(mergedParts),
            functionCalls = functionCalls,
            finishReason = finishReason,
            finishMessage = finishMessage,
            modelServed = modelServed,
            usage = usage,
            inStreamError = inStreamError
        )
    }

    /** Optional live check for 404 model refresh on the Models & Reliability screen. */
    suspend fun fetchAvailableModelIds(apiKey: String): List<String> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models")
            .addHeader("x-goog-api-key", apiKey)
            .get()
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@withContext emptyList()
            val root = runCatching { json.parseToJsonElement(res.body.string()).jsonObject }.getOrNull()
                ?: return@withContext emptyList()
            root["models"]?.jsonArray?.mapNotNull { elem ->
                val obj = elem.jsonObject
                val methods = obj["supportedGenerationMethods"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                if ("generateContent" in methods) {
                    obj["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/")
                } else null
            }.orEmpty()
        }
    }

    private fun appendMergedPlainText(parts: MutableList<JsonElement>, chunk: String) {
        val last = parts.lastOrNull()?.jsonObject
        val canMerge = last != null &&
            last.containsKey("text") &&
            last.size == 1 // Only merge pure {"text": "..."} parts; never alter signatures/thoughts
        if (canMerge) {
            val prev = last["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            parts[parts.lastIndex] = buildJsonObject { put("text", prev + chunk) }
        } else {
            parts.add(buildJsonObject { put("text", chunk) })
        }
    }
}
