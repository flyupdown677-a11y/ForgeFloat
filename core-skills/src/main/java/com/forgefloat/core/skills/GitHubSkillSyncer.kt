package com.forgefloat.core.skills

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

data class SkillPackSpec(
    val id: String,
    val label: String,
    val owner: String,
    val repo: String,
    val sourcePackTag: String
)

data class SkillSyncResult(
    val packLabel: String,
    val importedCount: Int,
    val skippedCount: Int
)

@Singleton
class GitHubSkillSyncer @Inject constructor(
    private val skillRepo: SkillRepository
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** Downloads a GitHub repo zipball and imports every SKILL.md straight into Room. */
    suspend fun syncFromGitHub(pack: SkillPackSpec): SkillSyncResult = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/${pack.owner}/${pack.repo}/zipball"
        val req = Request.Builder()
            .url(url)
            .addHeader("User-Agent", "ForgeFloat-Android/0.1")
            .addHeader("Accept", "application/vnd.github+json")
            .get()
            .build()

        var imported = 0
        var skipped = 0

        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IOException("GitHub HTTP ${res.code} downloading ${pack.owner}/${pack.repo}")
            }
            ZipInputStream(res.body.byteStream()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null && imported < MAX_SKILLS_PER_PACK) {
                    val name = entry.name.replace('\\', '/')
                    val isSkillFile = !entry.isDirectory && (
                        name.endsWith("/SKILL.md", ignoreCase = true) ||
                            (name.contains("/skills/", ignoreCase = true) && name.endsWith(".md", ignoreCase = true))
                        )
                    // Skip README / references / overly large files (> 256 KB)
                    val isNoise = name.endsWith("/README.md", ignoreCase = true) ||
                        name.contains("/references/", ignoreCase = true)

                    if (isSkillFile && !isNoise) {
                        val rawText = readEntryCapped(zip, MAX_ENTRY_BYTES)
                        val parsed = rawText?.let { skillRepo.parseSkillMarkdown(name, it) }
                        if (parsed != null) {
                            skillRepo.saveSkill(
                                id = parsed.id,
                                name = parsed.name,
                                description = parsed.description,
                                tagsCsv = parsed.tagsCsv,
                                markdownBody = parsed.markdownBody,
                                sourcePack = pack.sourcePackTag,
                                alwaysLoad = false
                            )
                            imported++
                        } else {
                            skipped++
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        SkillSyncResult(pack.label, imported, skipped)
    }

    private fun readEntryCapped(zip: ZipInputStream, maxBytes: Int): String? {
        val buf = ByteArray(4096)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val n = zip.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null // Zip-bomb safety guard
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val MAX_SKILLS_PER_PACK = 100
        private const val MAX_ENTRY_BYTES = 256 * 1024

        val PRESET_PACKS = listOf(
            SkillPackSpec(
                id = "el4cteo",
                label = "EL4CTEO Roblox Engineering (23+)",
                owner = "EL4CTEO",
                repo = "roblox-skills",
                sourcePackTag = "bundled_el4cteo"
            ),
            SkillPackSpec(
                id = "ash",
                label = "AshExplained Game Design & QA (40+)",
                owner = "AshExplained",
                repo = "roblox-skills",
                sourcePackTag = "bundled_ash"
            )
        )
    }
}
