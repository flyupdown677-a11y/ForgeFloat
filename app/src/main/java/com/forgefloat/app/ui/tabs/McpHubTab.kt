package com.forgefloat.app.ui.tabs

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.forgefloat.core.data.DefaultSeeder
import com.forgefloat.core.data.db.McpDao
import com.forgefloat.core.data.db.McpServerEntity
import com.forgefloat.core.data.db.ProjectDao
import com.forgefloat.core.data.security.KeystoreSecretVault
import com.forgefloat.core.mcp.McpHubManager
import com.forgefloat.core.ui.*
import kotlinx.coroutines.launch

@Composable
fun McpHubTab(
    mcpDao: McpDao,
    mcpHub: McpHubManager,
    projectDao: ProjectDao,
    vault: KeystoreSecretVault
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val servers by mcpDao.observeServers().collectAsStateWithLifecycle(emptyList())
    var statusMsg by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busyServerId by remember { mutableStateOf<String?>(null) }
    var rustudioToken by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var toolResults by remember { mutableStateOf("") }

    val safLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            scope.launch {
                projectDao.getById(DefaultSeeder.DEFAULT_PROJECT_ID)?.let {
                    projectDao.upsert(it.copy(safFolderUri = uri.toString()))
                }
                statusMsg = "Linked SAF project folder successfully." to true
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        item {
            SectionHeader(
                title = "MCP Servers",
                subtitle = "Rustudio local bridge (127.0.0.1:44755) & custom remote servers",
                trailing = {
                    FilledTonalButton(
                        onClick = { showAddDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Custom", fontSize = 11.sp)
                    }
                }
            )
        }

        statusMsg?.let { (msg, ok) ->
            item {
                StatusPill(
                    text = msg,
                    color = if (ok) ForgeColors.LiveGreen else ForgeColors.DangerRed,
                    icon = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline
                )
            }
        }

        items(servers, key = { it.id }) { s ->
            val connected = s.lastStatus.startsWith("connected")
            var urlDraft by remember(s.id, s.baseUrl) { mutableStateOf(s.baseUrl) }
            var keyDraft by remember(s.id) { mutableStateOf("") }
            ForgeCard(borderColor = if (connected) ForgeColors.LiveGreen.copy(alpha = 0.55f) else ForgeColors.Border) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, color = ForgeColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(s.authHeaderName.ifBlank { "Authorization" }, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = ForgeColors.TextMuted)
                    }
                    StatusPill(
                        text = if (connected) "${s.toolCount} tools" else "Offline",
                        color = if (connected) ForgeColors.LiveGreen else ForgeColors.WarnAmber,
                        pulse = connected
                    )
                }
                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = { urlDraft = it },
                    label = { Text("MCP Endpoint URL", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Approval", fontSize = 11.sp, color = ForgeColors.TextSecondary)
                    Switch(
                        checked = s.requireWriteApproval,
                        onCheckedChange = { scope.launch { mcpDao.upsertServer(s.copy(requireWriteApproval = it)) } }
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Read-Only", fontSize = 11.sp, color = ForgeColors.TextSecondary)
                    Switch(
                        checked = s.readOnlyMode,
                        onCheckedChange = { scope.launch { mcpDao.upsertServer(s.copy(readOnlyMode = it)) } }
                    )
                }
                OutlinedTextField(
                    value = if (s.id == DefaultSeeder.RUSTUDIO_SERVER_ID) rustudioToken else keyDraft,
                    onValueChange = {
                        if (s.id == DefaultSeeder.RUSTUDIO_SERVER_ID) rustudioToken = it else keyDraft = it
                    },
                    label = {
                        Text(
                            if (s.id == DefaultSeeder.STITCH_SERVER_ID) "Google Stitch API Key (X-Goog-Api-Key)"
                            else "Optional ${s.authHeaderName} Token",
                            fontSize = 11.sp
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = busyServerId == null,
                        onClick = {
                            scope.launch {
                                busyServerId = s.id
                                val secretAlias = s.secretKeyAlias ?: "mcp_${s.id}_token"
                                val tokenToSave = if (s.id == DefaultSeeder.RUSTUDIO_SERVER_ID) rustudioToken else keyDraft
                                val updated = if (tokenToSave.isNotBlank()) {
                                    vault.putSecret(secretAlias, tokenToSave.trim())
                                    s.copy(baseUrl = urlDraft.trim(), secretKeyAlias = secretAlias)
                                } else {
                                    s.copy(baseUrl = urlDraft.trim())
                                }
                                mcpDao.upsertServer(updated)
                                statusMsg = runCatching {
                                    val res = mcpHub.connectAndIndex(s.id)
                                    "Connected (${res.protocolUsed}): ${res.toolCount} tools in ${res.latencyMs}ms" to true
                                }.getOrElse { ("Failed: ${it.message}" to false) }
                                busyServerId = null
                            }
                        }
                    ) {
                        if (busyServerId == s.id) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = ForgeColors.Bg)
                        } else {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Connect & Index", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { safLauncher.launch(null) }) {
                        Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("SAF", fontSize = 12.sp)
                    }
                }
            }
        }

        // FTS4 Tool Explorer
        item {
            ForgeCard {
                SectionHeader("Tool Explorer", "Search all 547+ indexed endpoints lazily via FTS4")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("script, datastore, rig, ui…", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { scope.launch { toolResults = mcpHub.searchTools(searchQuery) } }) {
                        Icon(Icons.Rounded.Search, null, modifier = Modifier.size(16.dp))
                    }
                }
                if (toolResults.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ForgeColors.Bg).padding(10.dp)
                    ) {
                        Text(toolResults, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = ForgeColors.TextSecondary)
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = ForgeColors.Surface,
            title = { Text("Add Custom MCP Server") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newName, { newName = it }, label = { Text("Name (e.g. Desktop Studio)") }, singleLine = true)
                    OutlinedTextField(newUrl, { newUrl = it }, label = { Text("https://<tailnet>.ts.net/mcp") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (newName.isNotBlank() && newUrl.isNotBlank()) {
                        val id = newName.lowercase().replace(Regex("[^a-z0-9]+"), "_")
                        scope.launch {
                            mcpDao.upsertServer(McpServerEntity(id = id, name = newName.trim(), baseUrl = newUrl.trim()))
                            newName = ""; newUrl = ""; showAddDialog = false
                        }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }
}
