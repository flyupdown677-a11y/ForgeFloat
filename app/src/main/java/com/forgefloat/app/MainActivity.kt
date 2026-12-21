package com.forgefloat.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.lifecycleScope
import com.forgefloat.app.overlay.FloatingAiService
import com.forgefloat.app.ui.ForgeAppScreen
import com.forgefloat.core.agent.ForgeAgentOrchestrator
import com.forgefloat.core.data.DefaultSeeder
import com.forgefloat.core.data.db.*
import com.forgefloat.core.data.security.KeystoreSecretVault
import com.forgefloat.core.gemini.GeminiAccountPoolManager
import com.forgefloat.core.mcp.McpHubManager
import com.forgefloat.core.skills.GitHubSkillSyncer
import com.forgefloat.core.skills.SkillRepository
import com.forgefloat.core.ui.ForgeFloatTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var seeder: DefaultSeeder
    @Inject lateinit var skillRepo: SkillRepository
    @Inject lateinit var skillSyncer: GitHubSkillSyncer
    @Inject lateinit var projectDao: ProjectDao
    @Inject lateinit var chatDao: ChatDao
    @Inject lateinit var memoryCardDao: MemoryCardDao
    @Inject lateinit var mcpDao: McpDao
    @Inject lateinit var mcpHub: McpHubManager
    @Inject lateinit var logDao: ReliabilityLogDao
    @Inject lateinit var vault: KeystoreSecretVault
    @Inject lateinit var pool: GeminiAccountPoolManager
    @Inject lateinit var orchestrator: ForgeAgentOrchestrator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            seeder.ensureDefaults()
            skillRepo.seedBundledSkills()
        }

        setContent {
            ForgeFloatTheme {
                val notifLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) {}
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                ForgeAppScreen(
                    projectDao = projectDao,
                    chatDao = chatDao,
                    memoryCardDao = memoryCardDao,
                    mcpDao = mcpDao,
                    mcpHub = mcpHub,
                    skillRepo = skillRepo,
                    skillSyncer = skillSyncer,
                    logDao = logDao,
                    pool = pool,
                    vault = vault,
                    orchestrator = orchestrator,
                    hasOverlayPermission = { Settings.canDrawOverlays(this) },
                    onRequestOverlayPermission = {
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    },
                    onLaunchOverlay = {
                        if (!Settings.canDrawOverlays(this)) {
                            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                        } else {
                            startForegroundService(Intent(this, FloatingAiService::class.java))
                        }
                    }
                )
            }
        }
    }
}
