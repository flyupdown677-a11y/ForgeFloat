package com.forgefloat.app.ui.tabs

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.forgefloat.core.skills.GitHubSkillSyncer
import com.forgefloat.core.skills.SkillRepository
import com.forgefloat.core.ui.*
import kotlinx.coroutines.launch

@Composable
fun SkillsTab(
    skillRepo: SkillRepository,
    skillSyncer: GitHubSkillSyncer,
    onChanged: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val skills by skillRepo.observeAll().collectAsStateWithLifecycle(emptyList())
    var query by remember { mutableStateOf("") }
    var filterTag by remember { mutableStateOf("All") }
    var syncingId by remember { mutableStateOf<String?>(null) }
    var syncToast by remember { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var newDesc by remember { mutableStateOf("") }
    var newBody by remember { mutableStateOf("") }

    val filters = listOf("All", "Core", "Design", "Rustudio", "Custom")
    val filtered = remember(skills, query, filterTag) {
        skills.filter { sk ->
            val matchPack = when (filterTag) {
                "Core" -> sk.sourcePack == "bundled_el4cteo"
                "Design" -> sk.sourcePack == "bundled_ash"
                "Rustudio" -> sk.sourcePack == "bundled_rustudio"
                "Custom" -> sk.sourcePack == "custom" || sk.sourcePack == "ai_created"
                else -> true
            }
            val matchQuery = query.isBlank() ||
                sk.name.contains(query, true) ||
                sk.description.contains(query, true) ||
                sk.tagsCsv.contains(query, true)
            matchPack && matchQuery
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        item {
            SectionHeader(
                title = "Roblox Skills (${skills.count { it.enabled }} active)",
                subtitle = "Progressive disclosure keeps prompt size tiny",
                trailing = {
                    FilledTonalButton(
                        onClick = { showAdd = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New", fontSize = 11.sp)
                    }
                }
            )
        }

        // One-tap GitHub sync buttons
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                GitHubSkillSyncer.PRESET_PACKS.forEach { pack ->
                    OutlinedButton(
                        enabled = syncingId == null,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                syncingId = pack.id
                                syncToast = runCatching {
                                    val res = skillSyncer.syncFromGitHub(pack)
                                    onChanged()
                                    "Synced ${res.importedCount} skills from ${pack.id.uppercase()}"
                                }.getOrElse { "Sync failed: ${it.message}" }
                                syncingId = null
                            }
                        }
                    ) {
                        if (syncingId == pack.id) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Sync, null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(5.dp))
                        Text("Sync ${pack.id.uppercase()}", fontSize = 11.sp)
                    }
                }
            }
        }

        syncToast?.let { item { StatusPill(it, ForgeColors.LiveGreen, icon = Icons.Rounded.CheckCircle) } }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp)) },
                placeholder = { Text("Filter Luau, DataStore, UI, Combat…", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                filters.forEach { f ->
                    FilterChip(
                        selected = filterTag == f,
                        onClick = { filterTag = f },
                        label = { Text(f, fontSize = 11.sp) }
                    )
                }
            }
        }

        items(filtered, key = { it.id }) { sk ->
            val isExpanded = expandedId == sk.id
            ForgeCard(contentPadding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(sk.name, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = ForgeColors.TextPrimary)
                        Text(sk.description, fontSize = 11.sp, color = ForgeColors.TextMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(
                                if (sk.alwaysLoad) "ALWAYS-ON" else "ON-DEMAND",
                                if (sk.alwaysLoad) ForgeColors.AccentIndigo else ForgeColors.AccentCyan
                            )
                            TextButton(
                                onClick = { expandedId = if (isExpanded) null else sk.id },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.height(22.dp)
                            ) {
                                Text(if (isExpanded) "Hide" else "Preview", fontSize = 10.sp)
                            }
                        }
                    }
                    Switch(
                        checked = sk.enabled,
                        onCheckedChange = { checked ->
                            scope.launch { skillRepo.setEnabled(sk.id, checked); onChanged() }
                        }
                    )
                }
                if (isExpanded) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = ForgeColors.Border)
                    MarkdownLuauMessage(sk.markdownBody.take(1_400), compact = true)
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = ForgeColors.Surface,
            title = { Text("Create SKILL.md") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newName, { newName = it }, label = { Text("Skill Name") }, singleLine = true)
                    OutlinedTextField(newDesc, { newDesc = it }, label = { Text("1-Line Description") }, singleLine = true)
                    OutlinedTextField(newBody, { newBody = it }, label = { Text("Markdown Rules / Luau Template") }, minLines = 4)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (newName.isNotBlank() && newBody.isNotBlank()) {
                        scope.launch {
                            skillRepo.saveSkill(newName, newName, newDesc, "roblox,custom", newBody, sourcePack = "custom")
                            onChanged(); newName = ""; newDesc = ""; newBody = ""; showAdd = false
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}
