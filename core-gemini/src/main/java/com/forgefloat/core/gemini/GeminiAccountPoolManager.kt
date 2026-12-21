package com.forgefloat.core.gemini

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.forgefloat.core.data.security.KeystoreSecretVault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Serializable
data class GeminiKeyAccount(
    val id: String,
    val label: String,                     // e.g. "Account 1", "Dev Project B"
    val maskedPreview: String,             // e.g. "AIza…8xK2" (never stores plaintext key here!)
    val secretKeyAlias: String,            // Points to KeystoreSecretVault
    val enabled: Boolean = true,
    val priorityOrder: Int = 0,
    val lastResetDayPt: String = "",
    val dailyRequestsByModel: Map<String, Int> = emptyMap(),
    val cooldownUntilByModel: Map<String, Long> = emptyMap(), // key = modelId OR "*" for whole key (403)
    val lastError: String? = null
)

@Singleton
class GeminiAccountPoolManager @Inject constructor(
    @Named("pool") private val dataStore: DataStore<Preferences>,
    private val vault: KeystoreSecretVault,
    private val json: Json
) {
    private val accountsKey = stringPreferencesKey("gemini_accounts_json")
    private val pacificZone = ZoneId.of("America/Los_Angeles")

    val accountsFlow: Flow<List<GeminiKeyAccount>> = dataStore.data.map { prefs ->
        decode(prefs[accountsKey]).sortedBy { it.priorityOrder }
    }

    suspend fun getAccounts(): List<GeminiKeyAccount> = accountsFlow.first()

    suspend fun addAccount(label: String, rawApiKey: String): GeminiKeyAccount {
        val cleanKey = rawApiKey.trim()
        require(cleanKey.length >= 12) { "API key looks too short." }
        val id = "gkey_${UUID.randomUUID().toString().take(8)}"
        val alias = "gemini_pool_key_$id"
        val masked = "${cleanKey.take(4)}…${cleanKey.takeLast(4)}"
        vault.putSecret(alias, cleanKey)

        val current = getAccounts()
        val entry = GeminiKeyAccount(
            id = id,
            label = label.trim().ifBlank { "Gemini Key #${current.size + 1}" },
            maskedPreview = masked,
            secretKeyAlias = alias,
            priorityOrder = (current.maxOfOrNull { it.priorityOrder } ?: -1) + 1,
            lastResetDayPt = todayPt()
        )
        save(current + entry)
        return entry
    }

    suspend fun removeAccount(id: String) {
        val current = getAccounts()
        val target = current.firstOrNull { it.id == id } ?: return
        vault.removeSecret(target.secretKeyAlias)
        save(current.filterNot { it.id == id })
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        updateOne(id) { it.copy(enabled = enabled) }
    }

    suspend fun moveUp(id: String) {
        val list = getAccounts().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx <= 0) return
        val swapped = list[idx - 1]
        list[idx - 1] = list[idx]
        list[idx] = swapped
        save(list.mapIndexed { i, acc -> acc.copy(priorityOrder = i) })
    }

    suspend fun clearAllCooldowns() {
        val current = getAccounts()
        save(current.map { it.copy(cooldownUntilByModel = emptyMap(), lastError = null) })
    }

    /** Load all enabled accounts paired with decrypted keys (in user priority order). */
    suspend fun loadKeySlots(): List<ApiKeySlot> = getAccounts()
        .filter { it.enabled }
        .mapNotNull { acc ->
            val key = vault.getSecret(acc.secretKeyAlias)?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            ApiKeySlot(slotName = acc.id, projectLabel = acc.label, apiKey = key)
        }

    /** Returns healthy pair preferring ALL accounts on `gemini-helium` BEFORE downgrading model! */
    suspend fun pickBestPair(
        modelChain: List<String>,
        excludePairs: Set<Pair<String, String>> = emptySet()
    ): Pair<ApiKeySlot, String>? {
        val now = System.currentTimeMillis()
        val accounts = getAccounts().filter { it.enabled }

        for (modelId in modelChain) { // Outer loop = MODEL (stays on Helium across all accounts first!)
            for (acc in accounts) {   // Inner loop = ACCOUNT
                if ((acc.id to modelId) in excludePairs) continue
                if (!isAvailable(acc, modelId, now)) continue
                val key = vault.getSecret(acc.secretKeyAlias)?.takeIf { it.isNotBlank() } ?: continue
                return ApiKeySlot(acc.id, acc.label, key) to modelId
            }
        }
        return null
    }

    /** Balances cheap background summarizer calls onto whichever account used `3.5-flash-lite` least today. */
    suspend fun pickLeastUsedKeyForModel(modelId: String): ApiKeySlot? {
        val now = System.currentTimeMillis()
        val today = todayPt()
        val best = getAccounts()
            .filter { it.enabled && isAvailable(it, modelId, now) }
            .minByOrNull { acc ->
                if (acc.lastResetDayPt == today) acc.dailyRequestsByModel[modelId] ?: 0 else 0
            } ?: return null
        val key = vault.getSecret(best.secretKeyAlias)?.takeIf { it.isNotBlank() } ?: return null
        return ApiKeySlot(best.id, best.label, key)
    }

    suspend fun recordSuccess(accountId: String, modelId: String) {
        val today = todayPt()
        updateOne(accountId) { acc ->
            val counts = if (acc.lastResetDayPt == today) acc.dailyRequestsByModel.toMutableMap() else mutableMapOf()
            counts[modelId] = (counts[modelId] ?: 0) + 1
            val cds = acc.cooldownUntilByModel.toMutableMap().apply { remove(modelId) }
            acc.copy(
                lastResetDayPt = today,
                dailyRequestsByModel = counts,
                cooldownUntilByModel = cds,
                lastError = null
            )
        }
    }

    suspend fun markCooldown(
        accountId: String,
        modelId: String, // Pass "*" to block whole key (e.g. 403 Forbidden)
        durationMs: Long,
        reason: String
    ) {
        val until = System.currentTimeMillis() + durationMs
        updateOne(accountId) { acc ->
            val cds = acc.cooldownUntilByModel.toMutableMap()
            cds[modelId] = until
            acc.copy(cooldownUntilByModel = cds, lastError = reason.take(120))
        }
    }

    suspend fun markModelCooldownAllAccounts(modelId: String, durationMs: Long, reason: String) {
        val until = System.currentTimeMillis() + durationMs
        val updated = getAccounts().map { acc ->
            val cds = acc.cooldownUntilByModel.toMutableMap()
            cds[modelId] = until
            acc.copy(cooldownUntilByModel = cds, lastError = reason.take(120))
        }
        save(updated)
    }

    fun isAvailable(acc: GeminiKeyAccount, modelId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val keyBlock = acc.cooldownUntilByModel["*"] ?: 0L
        if (nowMs < keyBlock) return false
        val modelBlock = acc.cooldownUntilByModel[modelId] ?: 0L
        return nowMs >= modelBlock
    }

    fun msUntilMidnightPt(): Long {
        val now = ZonedDateTime.now(pacificZone)
        val next = now.toLocalDate().plusDays(1).atStartOfDay(pacificZone)
        return Duration.between(now, next).toMillis().coerceAtLeast(60_000L)
    }

    private fun todayPt(): String = LocalDate.now(pacificZone).toString()

    private suspend fun updateOne(id: String, transform: (GeminiKeyAccount) -> GeminiKeyAccount) {
        save(getAccounts().map { if (it.id == id) transform(it) else it })
    }

    private suspend fun save(list: List<GeminiKeyAccount>) {
        dataStore.edit { it[accountsKey] = json.encodeToString(list) }
    }

    private fun decode(raw: String?): List<GeminiKeyAccount> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<GeminiKeyAccount>>(raw) }.getOrDefault(emptyList())
    }
}
