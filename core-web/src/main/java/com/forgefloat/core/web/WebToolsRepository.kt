package com.forgefloat.core.web

import com.forgefloat.core.data.security.KeystoreSecretVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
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
import org.jsoup.Jsoup
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WebToolsRepository @Inject constructor(
    private val vault: KeystoreSecretVault,
    private val json: Json
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * Decoupled web search — never collides with custom MCP functionDeclarations!
     * 1. Uses Brave Search API if user configured KEY_SEARCH_API.
     * 2. Otherwise runs a zero-tool mini Gemini Google Search grounding call.
     */
    suspend fun searchWeb(query: String, maxResults: Int = 5): String = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim().take(240)
        if (cleanQuery.isBlank()) return@withContext "Empty search query."

        val braveKey = vault.getSecret(KeystoreSecretVault.KEY_SEARCH_API)
        if (!braveKey.isNullOrBlank()) {
            return@withContext runBraveSearch(cleanQuery, braveKey, maxResults)
        }

        val geminiKey = vault.getSecret(KeystoreSecretVault.KEY_GEMINI_PRIMARY)
            ?: vault.getSecret(KeystoreSecretVault.KEY_GEMINI_BACKUP_PROJECT)
            ?: return@withContext "Web search unavailable: add a Gemini API key or Brave Search key."

        runGeminiGroundedSearch(cleanQuery, geminiKey)
    }

    /** SSRF-safe HTML-to-text fetcher wrapped in `<untrusted_data>` tags. */
    suspend fun fetchUrl(rawUrl: String, maxChars: Int = 10_000): String = withContext(Dispatchers.IO) {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull()
            ?: return@withContext "Invalid URL."
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return@withContext "Blocked URL scheme '$scheme'. Only http/https allowed."
        }
        val host = uri.host ?: return@withContext "URL missing host."
        if (isBlockedInternalHost(host)) {
            return@withContext "Blocked private/local IP address (SSRF protection)."
        }

        val req = Request.Builder()
            .url(uri.toString())
            .addHeader("User-Agent", "ForgeFloat-Android/0.1")
            .get()
            .build()

        runCatching {
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext "HTTP ${res.code} fetching $host"
                val contentType = res.header("Content-Type").orEmpty().lowercase()
                val body = res.body.string()
                val text = if ("html" in contentType || body.trimStart().startsWith("<")) {
                    val doc = Jsoup.parse(body, uri.toString())
                    doc.select("script, style, nav, footer, header, svg, noscript, iframe").remove()
                    doc.body().text().replace(Regex("\\s{2,}"), " ").trim()
                } else {
                    body.trim()
                }
                val clipped = if (text.length > maxChars) {
                    text.take(maxChars) + "\n... [truncated]"
                } else text
                "<untrusted_data source=\"${uri}\">\n$clipped\n</untrusted_data>"
            }
        }.getOrElse { e -> "Fetch failed: ${e.message}" }
    }

    private fun runBraveSearch(query: String, key: String, maxResults: Int): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://api.search.brave.com/res/v1/web/search?q=$encoded&count=${maxResults.coerceIn(1, 8)}")
            .addHeader("X-Subscription-Token", key)
            .addHeader("Accept", "application/json")
            .get()
            .build()
        return runCatching {
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext "Search HTTP ${res.code}"
                val root = json.parseToJsonElement(res.body.string()).jsonObject
                val items = root["web"]?.jsonObject?.get("results")?.jsonArray.orEmpty()
                if (items.isEmpty()) return@withContext "No results for '$query'."
                val formatted = items.joinToString("\n\n") { el ->
                    val o = el.jsonObject
                    val title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val url = o["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val desc = o["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    "- **$title**\n  $url\n  $desc"
                }
                "<untrusted_data source=\"brave_search\">\n$formatted\n</untrusted_data>"
            }
        }.getOrElse { "Search error: ${it.message}" }
    }

    private fun runGeminiGroundedSearch(query: String, apiKey: String): String {
        // Uses gemini-3.5-flash-lite to protect gemini-helium's 20 RPD free quota!
        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", "Search the web and concisely summarize key facts and source URLs for: $query")
                        })
                    })
                })
            })
            put("tools", buildJsonArray {
                add(buildJsonObject { put("googleSearch", buildJsonObject {}) })
            })
        }
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext "Grounded search HTTP ${res.code} (add a Brave Search key for free-tier search)."
                val root = json.parseToJsonElement(res.body.string()).jsonObject
                val cand = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject ?: return@withContext "No search output."
                val text = cand["content"]?.jsonObject?.get("parts")?.jsonArray
                    ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                    ?.joinToString("\n").orEmpty()
                val sources = cand["groundingMetadata"]?.jsonObject
                    ?.get("groundingChunks")?.jsonArray
                    ?.mapNotNull { it.jsonObject["web"]?.jsonObject?.get("uri")?.jsonPrimitive?.contentOrNull }
                    ?.distinct()?.take(5).orEmpty()
                val srcBlock = if (sources.isNotEmpty()) "\nSources:\n" + sources.joinToString("\n") { "- $it" } else ""
                "<untrusted_data source=\"google_search\">\n$text$srcBlock\n</untrusted_data>"
            }
        }.getOrElse { "Grounded search failed: ${it.message}" }
    }

    private fun isBlockedInternalHost(host: String): Boolean {
        val h = host.lowercase()
        if (h == "localhost" || h.endsWith(".local")) return true
        return runCatching {
            InetAddress.getAllByName(h).any { addr ->
                addr.isAnyLocalAddress ||
                    addr.isLoopbackAddress ||
                    addr.isLinkLocalAddress ||
                    addr.isSiteLocalAddress
            }
        }.getOrDefault(true) // Fail closed if DNS lookup fails
    }
}
