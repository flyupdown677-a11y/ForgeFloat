package com.forgefloat.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.forgefloat.app.ui.tabs.*
import com.forgefloat.core.agent.ForgeAgentOrchestrator
import com.forgefloat.core.data.DefaultSeeder
import com.forgefloat.core.data.db.*
import com.forgefloat.core.data.security.KeystoreSecretVault
import com.forgefloat.core.gemini.GeminiAccountPoolManager
import com.forgefloat.core.mcp.McpHubManager
import com.forgefloat.core.skills.GitHubSkillSyncer
import com.forgefloat.core.skills.SkillRepository
import com.forgefloat.core.ui.ForgeColors
import com.forgefloat.core.ui.StatusPill

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForgeAppScreen(
    projectDao: ProjectDao,
    chatDao: ChatDao,
    memoryCardDao: MemoryCardDao,
    mcpDao: McpDao,
    mcpHub: McpHubManager,
    skillRepo: SkillRepository,
    skillSyncer: GitHubSkillSyncer,
    logDao: ReliabilityLogDao,
    pool: GeminiAccountPoolManager,
    vault: KeystoreSecretVault,
    orchestrator: ForgeAgentOrchestrator,
    hasOverlayPermission: () -> Boolean,
    onRequestOverlayPermission: () -> Unit,
    onLaunchOverlay: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val servers by mcpDao.observeServers().collectAsStateWithLifecycle(emptyList())
    val rustudioLive = servers.any {
        it.id == DefaultSeeder.RUSTUDIO_SERVER_ID && it.lastStatus.startsWith("connected")
    }

    val tabs = listOf(
        "Projects" to Icons.Rounded.RocketLaunch,
        "MCP" to Icons.Rounded.Hub,
        "Skills" to Icons.Rounded.Extension,
        "Memory" to Icons.Rounded.Memory,
        "Models" to Icons.Rounded.Bolt
    )

    Scaffold(
        containerColor = ForgeColors.Bg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ForgeColors.Bg),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(ForgeColors.AccentCyan.copy(alpha = 0.16f))
                                .border(1.dp, ForgeColors.AccentCyan.copy(alpha = 0.5f), RoundedCornerShape(9.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Bolt, null, tint = ForgeColors.AccentCyan, modifier = Modifier.size(18.dp))
                        }
                        Column {
                            Text("ForgeFloat", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = ForgeColors.TextPrimary)
                            Text("gemini-helium · Rustudio IDE", fontSize = 10.sp, color = ForgeColors.TextMuted)
                        }
                    }
                },
                actions = {
                    StatusPill(
                        text = if (rustudioLive) "Live" else "Idle",
                        color = if (rustudioLive) ForgeColors.LiveGreen else ForgeColors.TextMuted,
                        pulse = rustudioLive,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Button(
                        onClick = onLaunchOverlay,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 10.dp).height(34.dp)
                    ) {
                        Icon(Icons.Rounded.OpenInFull, null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Float", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = ForgeColors.Surface, tonalElevation = 0.dp) {
                tabs.forEachIndexed { idx, (label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Icon(icon, label, modifier = Modifier.size(20.dp)) },
                        label = { Text(label, fontSize = 10.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = ForgeColors.AccentCyan,
                            selectedTextColor = ForgeColors.AccentCyan,
                            indicatorColor = ForgeColors.AccentCyan.copy(alpha = 0.14f),
                            unselectedIconColor = ForgeColors.TextMuted,
                            unselectedTextColor = ForgeColors.TextMuted
                        )
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> ProjectsTab(projectDao, mcpDao, skillRepo, hasOverlayPermission, onRequestOverlayPermission, onLaunchOverlay)
                1 -> McpHubTab(mcpDao, mcpHub, projectDao, vault)
                2 -> SkillsTab(skillRepo, skillSyncer) { orchestrator.invalidateSystemPrefix() }
                3 -> MemoryTab(chatDao, memoryCardDao, projectDao, orchestrator)
                4 -> ModelsTab(pool, vault, logDao)
            }
        }
    }
}
