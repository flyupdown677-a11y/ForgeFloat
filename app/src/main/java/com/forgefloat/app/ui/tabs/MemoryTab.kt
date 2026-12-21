package com.forgefloat.app.ui.tabs

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.forgefloat.core.agent.ForgeAgentOrchestrator
import com.forgefloat.core.data.DefaultSeeder
import com.forgefloat.core.data.db.ChatDao
import com.forgefloat.core.data.db.MemoryCardDao
import com.forgefloat.core.data.db.MemoryCardEntity
import com.forgefloat.core.data.db.ProjectDao
import com.forgefloat.core.ui.*
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun MemoryTab(
    chatDao: ChatDao,
    memoryCardDao: MemoryCardDao,
    projectDao: ProjectDao,
    orchestrator: ForgeAgentOrchestrator
) {
    val scope = rememberCoroutineScope()
    val ui by orchestrator.uiState.collectAsStateWithLifecycle()
    val chats by chatDao.observeChats(DefaultSeeder.DEFAULT_PROJECT_ID).collectAsStateWithLifecycle(emptyList())
    val activeChat = chats.firstOrNull { it.id == DefaultSeeder.DEFAULT_CHAT_ID }
    val cards by memoryCardDao.observeByProject(DefaultSeeder.DEFAULT_PROJECT_ID).collectAsStateWithLifecycle(emptyList())
    var selectedPreset by remember { mutableStateOf("balanced") }
    var showPinDialog by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        // Hero Cache & Token Savings Card
        item {
            ForgeCard(borderColor = ForgeColors.AccentCyan.copy(alpha = 0.45f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Helium Cache Hit Rate", color = ForgeColors.TextMuted, fontSize = 11.sp)
                        Text("${ui.cacheHitPercent}%", color = ForgeColors.LiveGreen, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Est. session cost", color = ForgeColors.TextMuted, fontSize = 10.sp)
                        Text("$${String.format("%.4f", ui.estimatedCostUsd)}", color = ForgeColors.AccentCyan, fontSize = 16.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                CacheProgressBar(ui.cacheHitPercent)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Total In: ${activeChat?.totalPromptTokens ?: 0}", color = ForgeColors.TextSecondary, fontSize = 10.5.sp)
                    Text("Cached: ${activeChat?.totalCachedTokens ?: 0}", color = ForgeColors.LiveGreen, fontSize = 10.5.sp)
                    Text("Out: ${activeChat?.totalOutputTokens ?: 0}", color = ForgeColors.TextSecondary, fontSize = 10.5.sp)
                }
            }
        }

        // Budget Preset Selector
        item {
            SectionHeader("Token Preset", "Controls compaction threshold & default model")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("eco" to "Eco\n6k · 3.5-lite", "balanced" to "Balanced\n10k · Helium", "deep" to "Deep\n20k · XHIGH").forEach { (id, label) ->
                    FilterChip(
                        selected = selectedPreset == id,
                        onClick = {
                            selectedPreset = id
                            scope.launch {
                                projectDao.getById(DefaultSeeder.DEFAULT_PROJECT_ID)?.let {
                                    projectDao.upsert(it.copy(preferredPreset = id))
                                }
                            }
                        },
                        label = { Text(label, fontSize = 10.sp, lineHeight = 13.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Rolling Summary Card
        item {
            ForgeCard {
                SectionHeader(
                    title = "Rolling Summary",
                    subtitle = "Compressed by 3.5-flash-lite (protects Helium's 20 RPD)",
                    trailing = {
                        FilledTonalButton(
                            onClick = { orchestrator.compactNow(DefaultSeeder.DEFAULT_CHAT_ID) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Rounded.Compress, null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Compact", fontSize = 11.sp)
                        }
                    }
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    activeChat?.rollingSummary?.takeIf { it.isNotBlank() }
                        ?: "No rolling summary yet. ForgeFloat auto-compresses older turns once context crosses your threshold.",
                    color = ForgeColors.TextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp
                )
            }
        }

        // Pinned Memory Cards
        item {
            SectionHeader(
                title = "Pinned Memory Cards (${cards.size})",
                subtitle = "Survive new chats — keep core facts tiny",
                trailing = {
                    FilledTonalButton(
                        onClick = { showPinDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pin Fact", fontSize = 11.sp)
                    }
                }
            )
        }

        items(cards, key = { it.id }) { c ->
            ForgeCard(contentPadding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.title, color = ForgeColors.AccentCyan, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        Text(c.content, color = ForgeColors.TextSecondary, fontSize = 11.5.sp)
                    }
                    IconButton(onClick = { scope.launch { memoryCardDao.deleteById(c.id) } }) {
                        Icon(Icons.Rounded.Delete, "Delete", tint = ForgeColors.DangerRed, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            containerColor = ForgeColors.Surface,
            title = { Text("Pin Project Fact") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Title (e.g. Currency)") }, singleLine = true)
                    OutlinedTextField(body, { body = it }, label = { Text("Fact (e.g. Save Coins in DataStore v2)") }, minLines = 2)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (title.isNotBlank() && body.isNotBlank()) {
                        scope.launch {
                            memoryCardDao.upsert(MemoryCardEntity(UUID.randomUUID().toString(), DefaultSeeder.DEFAULT_PROJECT_ID, title.trim(), body.trim()))
                            title = ""; body = ""; showPinDialog = false
                        }
                    }
                }) { Text("Pin") }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("Cancel") } }
        )
    }
}
