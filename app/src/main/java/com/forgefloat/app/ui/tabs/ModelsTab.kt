package com.forgefloat.app.ui.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.forgefloat.core.data.db.ReliabilityLogDao
import com.forgefloat.core.data.security.KeystoreSecretVault
import com.forgefloat.core.gemini.GeminiAccountPoolManager
import com.forgefloat.core.gemini.ModelCapabilityProfile
import com.forgefloat.core.ui.*
import kotlinx.coroutines.launch

@Composable
fun ModelsTab(
    pool: GeminiAccountPoolManager,
    vault: KeystoreSecretVault,
    logDao: ReliabilityLogDao
) {
    val scope = rememberCoroutineScope()
    val accounts by pool.accountsFlow.collectAsStateWithLifecycle(emptyList())
    val logs by logDao.observeRecent().collectAsStateWithLifecycle(emptyList())

    var showAddKey by remember { mutableStateOf(false) }
    var newLabel by remember { mutableStateOf("") }
    var newKey by remember { mutableStateOf("") }
    var searchKey by remember { mutableStateOf("") }
    var hasSearch by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        hasSearch = !vault.getSecret(KeystoreSecretVault.KEY_SEARCH_API).isNullOrBlank()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        // Dynamic Multi-Account Gemini Key Pool (Account-First Failover!)
        item {
            ForgeCard {
                SectionHeader(
                    title = "Gemini API Key Pool (${accounts.count { it.enabled }} active)",
                    subtitle = "Rotates all keys on gemini-helium BEFORE downgrading model",
                    trailing = {
                        FilledTonalButton(
                            onClick = { showAddKey = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Key", fontSize = 11.sp)
                        }
                    }
                )
                Spacer(Modifier.height(8.dp))
                if (accounts.isEmpty()) {
                    Text(
                        "No Gemini keys yet. Add 1 or more free API keys from different Google accounts/projects.",
                        color = ForgeColors.TextMuted,
                        fontSize = 11.5.sp
                    )
                } else {
                    accounts.forEachIndexed { idx, acc ->
                        val heliumUsed = acc.dailyRequestsByModel["gemini-helium"] ?: 0
                        val liteUsed = acc.dailyRequestsByModel["gemini-3.5-flash-lite"] ?: 0
                        val available = pool.isAvailable(acc, "gemini-helium")
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ForgeColors.Bg.copy(alpha = 0.6f))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (!acc.enabled) ForgeColors.TextMuted else if (available) ForgeColors.LiveGreen else ForgeColors.WarnAmber)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(acc.label, color = ForgeColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("helium: $heliumUsed · lite: $liteUsed", color = ForgeColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            }
                            if (idx > 0) {
                                IconButton(
                                    onClick = { scope.launch { pool.moveUp(acc.id) } },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, "Move Up", tint = ForgeColors.AccentCyan, modifier = Modifier.size(16.dp))
                                }
                            }
                            Switch(
                                checked = acc.enabled,
                                onCheckedChange = { scope.launch { pool.setEnabled(acc.id, it) } }
                            )
                            IconButton(
                                onClick = { scope.launch { pool.removeAccount(acc.id) } },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, "Remove", tint = ForgeColors.DangerRed, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch {
                                pool.clearAllCooldowns()
                                toast = "All key cooldowns cleared."
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Reset Cooldowns", fontSize = 11.5.sp)
                    }
                }
                toast?.let {
                    Spacer(Modifier.height(6.dp))
                    StatusPill(it, ForgeColors.LiveGreen, icon = Icons.Rounded.CheckCircle)
                }
            }
        }

        // Optional Web Search Key
        item {
            ForgeCard {
                SectionHeader("Optional Brave Search Key", "Fallback if native Google Search is disabled")
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = searchKey,
                    onValueChange = { searchKey = it },
                    placeholder = { Text(if (hasSearch) "•••••••• (saved)" else "Paste key…", fontSize = 11.5.sp) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = searchKey.isNotBlank(),
                    onClick = {
                        scope.launch {
                            vault.putSecret(KeystoreSecretVault.KEY_SEARCH_API, searchKey.trim())
                            searchKey = ""
                            hasSearch = true
                            toast = "Search key encrypted & saved."
                        }
                    }
                ) {
                    Icon(Icons.Rounded.Lock, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Search Key")
                }
            }
        }

        // Visual Helium 4-Model Fallback Stepper
        item {
            ForgeCard {
                SectionHeader("Helium Auto-Fallback Chain", "Model-First on 503/404 · Account-First on 429/403")
                Spacer(Modifier.height(8.dp))
                val notes = listOf("Primary · 95% cache", "Backup #1 · ~20 RPD", "Backup #2 · ~20 RPD", "Workhorse · ~500 RPD")
                ModelCapabilityProfile.DEFAULT_CHAIN.forEachIndexed { idx, model ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 5.dp)
                    ) {
                        Box(
                            Modifier.size(22.dp).clip(CircleShape)
                                .background(if (idx == 0) ForgeColors.AccentCyan else ForgeColors.SurfaceAlt),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("${idx + 1}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (idx == 0) ForgeColors.Bg else ForgeColors.TextSecondary)
                        }
                        Text(model, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = ForgeColors.TextPrimary, modifier = Modifier.weight(1f))
                        Text(notes.getOrElse(idx) { "Backup" }, fontSize = 10.sp, color = ForgeColors.TextMuted)
                    }
                }
            }
        }

        // Auto-Recovery Coverage Badges
        item {
            ForgeCard {
                SectionHeader("Zero-Stop Error Guards Active")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("400", "403", "404", "429", "499", "503").forEach { code ->
                        StatusPill(code, ForgeColors.LiveGreen, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Recovery Log Timeline
        item { SectionHeader("Recovery Log (${logs.size})", "Every auto-retry, failover & compaction event") }
        if (logs.isEmpty()) {
            item {
                ForgeCard {
                    Text("Clean run — no API errors recorded yet.", color = ForgeColors.TextMuted, fontSize = 11.5.sp)
                }
            }
        } else {
            items(logs, key = { it.id }) { log ->
                val color = when {
                    log.eventType.startsWith("COMPACT") -> ForgeColors.AccentCyan
                    log.eventType.startsWith("403") || log.eventType.startsWith("400") -> ForgeColors.DangerRed
                    else -> ForgeColors.WarnAmber
                }
                ForgeCard(contentPadding = PaddingValues(11.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                        Text(log.eventType, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(log.modelRequested, color = ForgeColors.TextMuted, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(log.detail, color = ForgeColors.TextSecondary, fontSize = 10.5.sp)
                }
            }
        }
    }

    if (showAddKey) {
        AlertDialog(
            onDismissRequest = { showAddKey = false },
            containerColor = ForgeColors.Surface,
            title = { Text("Add Gemini API Key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newLabel, { newLabel = it }, label = { Text("Account label (e.g. Account 1)") }, singleLine = true)
                    OutlinedTextField(newKey, { newKey = it }, label = { Text("AIza… Gemini API Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (newKey.isNotBlank()) {
                        scope.launch {
                            pool.addAccount(newLabel.trim().ifBlank { "Account ${accounts.size + 1}" }, newKey.trim())
                            newLabel = ""
                            newKey = ""
                            showAddKey = false
                            toast = "Added key to pool (encrypted)."
                        }
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddKey = false }) { Text("Cancel") } }
        )
    }
}
