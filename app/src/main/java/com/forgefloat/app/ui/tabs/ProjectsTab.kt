package com.forgefloat.app.ui.tabs

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.forgefloat.core.data.DefaultSeeder
import com.forgefloat.core.data.db.McpDao
import com.forgefloat.core.data.db.ProjectDao
import com.forgefloat.core.data.db.ProjectEntity
import com.forgefloat.core.skills.SkillRepository
import com.forgefloat.core.ui.*
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun ProjectsTab(
    projectDao: ProjectDao,
    mcpDao: McpDao,
    skillRepo: SkillRepository,
    hasOverlayPermission: () -> Boolean,
    onRequestOverlayPermission: () -> Unit,
    onLaunchOverlay: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val pm = remember { context.getSystemService(PowerManager::class.java) }
    val ignoringBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    val projects by projectDao.observeProjects().collectAsStateWithLifecycle(emptyList())
    val servers by mcpDao.observeServers().collectAsStateWithLifecycle(emptyList())
    val skills by skillRepo.observeAll().collectAsStateWithLifecycle(emptyList())
    val rustudio = servers.firstOrNull { it.id == DefaultSeeder.RUSTUDIO_SERVER_ID }
    var showNewDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        // Hero Command Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(ForgeColors.AccentCyan.copy(alpha = 0.22f), ForgeColors.SurfaceRaised)
                        )
                    )
                    .border(1.dp, ForgeColors.AccentCyan.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusPill("Helium Agent Ready", ForgeColors.AccentCyan, icon = Icons.Rounded.AutoAwesome)
                    Text(
                        "Build Roblox games right over Rustudio",
                        color = ForgeColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        lineHeight = 23.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Tools", "${rustudio?.toolCount ?: 0}", ForgeColors.LiveGreen, Modifier.weight(1f))
                        StatTile("Skills", "${skills.count { it.enabled }}", ForgeColors.AccentIndigo, Modifier.weight(1f))
                        StatTile("Servers", "${servers.count { it.enabled }}", ForgeColors.AccentCyan, Modifier.weight(1f))
                    }
                    Button(
                        onClick = onLaunchOverlay,
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.RocketLaunch, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Launch Floating Overlay", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Permission check card if Display Over Other Apps is not granted
        if (!hasOverlayPermission()) {
            item {
                ForgeCard(borderColor = ForgeColors.WarnAmber.copy(alpha = 0.6f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Warning, null, tint = ForgeColors.WarnAmber)
                        Column(Modifier.weight(1f)) {
                            Text("Overlay Permission Needed", color = ForgeColors.WarnAmber, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("Enable \"Display over other apps\" so ForgeFloat can float above Rustudio.", color = ForgeColors.TextMuted, fontSize = 11.sp)
                        }
                        TextButton(onClick = onRequestOverlayPermission) { Text("Enable") }
                    }
                }
            }
        }

        if (!ignoringBattery) {
            item {
                ForgeCard(borderColor = ForgeColors.AccentCyan.copy(alpha = 0.5f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.BatteryChargingFull, null, tint = ForgeColors.AccentCyan)
                        Column(Modifier.weight(1f)) {
                            Text("Keep Overlay Alive", color = ForgeColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("Disable battery killer so Android won't close ForgeFloat behind Rustudio.", color = ForgeColors.TextMuted, fontSize = 11.sp)
                        }
                        TextButton(onClick = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }) { Text("Allow") }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Game Projects",
                subtitle = "Each project keeps its own pinned memory cards",
                trailing = {
                    FilledTonalButton(
                        onClick = { showNewDialog = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New", fontSize = 11.sp)
                    }
                }
            )
        }

        items(projects, key = { it.id }) { p ->
            ForgeCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.name, color = ForgeColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(p.targetApp.uppercase(), ForgeColors.LiveGreen)
                            StatusPill(p.preferredPreset.uppercase(), ForgeColors.AccentCyan)
                        }
                        Text(
                            if (p.safFolderUri != null) "SAF folder linked" else "No local SAF folder (optional)",
                            color = ForgeColors.TextMuted, fontSize = 11.sp
                        )
                    }
                    IconButton(onClick = onLaunchOverlay) {
                        Icon(Icons.Rounded.PlayArrow, "Open Overlay", tint = ForgeColors.AccentCyan)
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            containerColor = ForgeColors.Surface,
            title = { Text("New Roblox Project") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Project name (e.g. Simulator v3)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (newName.isNotBlank()) {
                        scope.launch {
                            projectDao.upsert(ProjectEntity(UUID.randomUUID().toString(), newName.trim()))
                            newName = ""; showNewDialog = false
                        }
                    }
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StatTile(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ForgeColors.Bg.copy(alpha = 0.65f))
            .border(1.dp, ForgeColors.Border, RoundedCornerShape(12.dp))
            .padding(vertical = 8.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(label, color = ForgeColors.TextMuted, fontSize = 10.sp)
    }
}
