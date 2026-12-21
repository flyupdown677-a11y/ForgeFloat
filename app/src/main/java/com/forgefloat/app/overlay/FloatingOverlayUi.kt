package com.forgefloat.app.overlay

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.forgefloat.core.agent.ApprovalDecision
import com.forgefloat.core.agent.ForgeAgentOrchestrator
import com.forgefloat.core.agent.LiveAgentUiState
import com.forgefloat.core.agent.PendingApproval
import com.forgefloat.core.data.db.McpDao
import com.forgefloat.core.data.db.StoredTurnEntity
import com.forgefloat.core.data.db.TurnDao
import com.forgefloat.core.gemini.ThinkingLevel
import com.forgefloat.core.ui.*

@Composable
fun FloatingOverlayRoot(
    orchestrator: ForgeAgentOrchestrator,
    turnDao: TurnDao,
    mcpDao: McpDao,
    projectId: String,
    chatId: String,
    appVersion: String,
    onModeChange: (OverlayMode) -> Unit,
    onDragBy: (Float, Float) -> Unit,
    onCloseService: () -> Unit
) {
    var mode by remember { mutableStateOf(OverlayMode.BUBBLE) }
    var dimOpacity by remember { mutableFloatStateOf(1f) }
    var preset by remember { mutableStateOf("balanced") }
    var thinkOverride by remember { mutableStateOf<ThinkingLevel?>(null) }
    var input by remember { mutableStateOf("") }
    var showStatsPopover by remember { mutableStateOf(false) }

    val uiState by orchestrator.uiState.collectAsStateWithLifecycle()
    val turns by turnDao.observeTurns(chatId).collectAsStateWithLifecycle(emptyList())
    val servers by mcpDao.observeServers().collectAsStateWithLifecycle(emptyList())
    val rustudio = servers.firstOrNull { it.id == "rustudio_local" }
    val mcpLive = rustudio?.lastStatus?.startsWith("connected") == true

    fun switchMode(next: OverlayMode) {
        mode = next
        onModeChange(next)
    }

    when (mode) {
        OverlayMode.BUBBLE -> FloatingOrbBubble(
            dimOpacity = dimOpacity,
            uiState = uiState,
            mcpLive = mcpLive,
            onDragBy = onDragBy,
            onClick = {
                switchMode(
                    if (uiState.isRunning && uiState.pendingApproval == null)
                        OverlayMode.MINI_PILL else OverlayMode.EXPANDED
                )
            }
        )

        OverlayMode.MINI_PILL -> FloatingMiniHudPill(
            uiState = uiState,
            onDragBy = onDragBy,
            onStop = { orchestrator.stopCurrentRun() },
            onExpand = { switchMode(OverlayMode.EXPANDED) }
        )

        OverlayMode.EXPANDED, OverlayMode.LANDSCAPE_DOCK -> FloatingCommandPanel(
            mode = mode,
            dimOpacity = dimOpacity,
            showStatsPopover = showStatsPopover,
            onToggleStats = { showStatsPopover = !showStatsPopover },
            uiState = uiState,
            turns = turns,
            mcpLive = mcpLive,
            mcpToolCount = rustudio?.toolCount ?: 0,
            preset = preset,
            thinkOverride = thinkOverride,
            input = input,
            onInputChange = { input = it },
            onCyclePreset = {
                preset = when (preset) {
                    "eco" -> "balanced"
                    "balanced" -> "deep"
                    else -> "eco"
                }
            },
            onCycleThinking = {
                thinkOverride = when (thinkOverride) {
                    null -> ThinkingLevel.MINIMAL
                    ThinkingLevel.MINIMAL -> ThinkingLevel.LOW
                    ThinkingLevel.LOW -> ThinkingLevel.MEDIUM
                    ThinkingLevel.MEDIUM -> ThinkingLevel.HIGH
                    ThinkingLevel.HIGH -> ThinkingLevel.XHIGH
                    ThinkingLevel.XHIGH -> null
                }
            },
            onOpacityToggle = { dimOpacity = if (dimOpacity > 0.85f) 0.72f else 1f },
            onDockToggle = {
                switchMode(if (mode == OverlayMode.EXPANDED) OverlayMode.LANDSCAPE_DOCK else OverlayMode.EXPANDED)
            },
            onMinimize = { switchMode(if (uiState.isRunning) OverlayMode.MINI_PILL else OverlayMode.BUBBLE) },
            onClose = onCloseService,
            onDragBy = onDragBy,
            onQuickPrompt = { starter ->
                orchestrator.startUserTurn(projectId, chatId, starter, preset, thinkOverride, appVersion)
            },
            onSend = {
                orchestrator.startUserTurn(projectId, chatId, input, preset, thinkOverride, appVersion)
                input = ""
            },
            onStop = { orchestrator.stopCurrentRun() },
            onResume = { orchestrator.resumeLastRun(projectId, chatId, appVersion) },
            onCompact = { orchestrator.compactNow(chatId) },
            onApprove = { orchestrator.answerApproval(it) },
            onAnswerQuestion = { orchestrator.answerUserQuestion(it) }
        )
    }
}

@Composable
private fun FloatingOrbBubble(
    dimOpacity: Float,
    uiState: LiveAgentUiState,
    mcpLive: Boolean,
    onDragBy: (Float, Float) -> Unit,
    onClick: () -> Unit
) {
    val ringColor = when {
        uiState.pendingApproval != null -> ForgeColors.WarnAmber
        uiState.isRunning -> ForgeColors.AccentCyan
        mcpLive -> ForgeColors.LiveGreen
        else -> ForgeColors.BorderBright
    }
    Box(
        modifier = Modifier
            .size(56.dp)
            .alpha(dimOpacity)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    onDragBy(drag.x, drag.y)
                }
            }
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(ForgeColors.SurfaceRaised, Color(0xFF0A1628))
                )
            )
            .border(2.dp, ringColor, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Bolt, "Open ForgeFloat", tint = ForgeColors.AccentCyan, modifier = Modifier.size(26.dp))
        Box(modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
            PulsingDot(
                color = ringColor,
                size = 9.dp,
                pulse = uiState.isRunning || uiState.pendingApproval != null
            )
        }
    }
}

@Composable
private fun FloatingMiniHudPill(
    uiState: LiveAgentUiState,
    onDragBy: (Float, Float) -> Unit,
    onStop: () -> Unit,
    onExpand: () -> Unit
) {
    val accent = if (uiState.recoveryBanner != null) ForgeColors.WarnAmber else ForgeColors.AccentCyan
    val progress = (uiState.stepIndex.toFloat() / uiState.maxSteps.coerceAtLeast(1)).coerceIn(0.08f, 1f)

    Column(
        modifier = Modifier
            .widthIn(min = 210.dp, max = 270.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    onDragBy(drag.x, drag.y)
                }
            }
            .clip(RoundedCornerShape(22.dp))
            .background(ForgeColors.Surface.copy(alpha = 0.96f))
            .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(22.dp))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PulsingDot(color = accent, size = 8.dp, pulse = true)
            Text(
                text = uiState.statusBadge,
                color = ForgeColors.TextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                Icons.Rounded.Stop, "Stop",
                tint = ForgeColors.DangerRed,
                modifier = Modifier.size(18.dp).clickable(onClick = onStop)
            )
            Icon(
                Icons.Rounded.OpenInFull, "Expand",
                tint = ForgeColors.TextPrimary,
                modifier = Modifier.size(17.dp).clickable(onClick = onExpand)
            )
        }
        // Live step progress line
        Box(Modifier.fillMaxWidth().height(3.dp).background(ForgeColors.SurfaceAlt)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(accent))
        }
    }
}

@Composable
private fun FloatingCommandPanel(
    mode: OverlayMode,
    dimOpacity: Float,
    showStatsPopover: Boolean,
    onToggleStats: () -> Unit,
    uiState: LiveAgentUiState,
    turns: List<StoredTurnEntity>,
    mcpLive: Boolean,
    mcpToolCount: Int,
    preset: String,
    thinkOverride: ThinkingLevel?,
    input: String,
    onInputChange: (String) -> Unit,
    onCyclePreset: () -> Unit,
    onCycleThinking: () -> Unit,
    onOpacityToggle: () -> Unit,
    onDockToggle: () -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
    onDragBy: (Float, Float) -> Unit,
    onQuickPrompt: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onResume: () -> Unit,
    onCompact: () -> Unit,
    onApprove: (ApprovalDecision) -> Unit,
    onAnswerQuestion: (String) -> Unit
) {
    val (_, pasteClipboard) = rememberClipboardActions()
    val listState = rememberLazyListState()
    LaunchedEffect(turns.size, uiState.streamingText.length) {
        if (turns.isNotEmpty()) listState.animateScrollToItem(turns.lastIndex)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .alpha(dimOpacity)
            .clip(RoundedCornerShape(20.dp))
            .background(ForgeColors.Bg)
            .border(1.dp, ForgeColors.BorderBright, RoundedCornerShape(20.dp))
    ) {
        // ── Draggable IDE Header ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ForgeColors.SurfaceRaised)
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        onDragBy(drag.x, drag.y)
                    }
                }
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Rounded.DragHandle, null, tint = ForgeColors.TextMuted, modifier = Modifier.size(16.dp))
            StatusPill(
                text = if (mcpLive) "RuS $mcpToolCount" else "RuS off",
                color = if (mcpLive) ForgeColors.LiveGreen else ForgeColors.WarnAmber,
                pulse = mcpLive
            )
            // Clickable Helium Cache Pill
            Surface(
                color = ForgeColors.SurfaceAlt,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, ForgeColors.AccentCyan.copy(alpha = 0.35f)),
                modifier = Modifier.clickable(onClick = onToggleStats)
            ) {
                Text(
                    "${formatK(uiState.lastPromptTokens)} · ${uiState.cacheHitPercent}%⚡",
                    color = ForgeColors.AccentCyan,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            HeaderIcon(Icons.Rounded.Opacity, "Opacity", onOpacityToggle, active = dimOpacity < 0.9f)
            HeaderIcon(Icons.Rounded.ViewSidebar, "Dock", onDockToggle, active = mode == OverlayMode.LANDSCAPE_DOCK)
            HeaderIcon(Icons.Rounded.Minimize, "Minimize", onMinimize)
            HeaderIcon(Icons.Rounded.Close, "Close", onClose)
        }

        // Expandable live Token/Helium stats drawer
        AnimatedVisibility(visible = showStatsPopover) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ForgeColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Model: ${uiState.activeModel}", color = ForgeColors.TextSecondary, fontSize = 10.5.sp)
                    Text(
                        "Est. $${String.format("%.4f", uiState.estimatedCostUsd)}",
                        color = ForgeColors.LiveGreen,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                CacheProgressBar(uiState.cacheHitPercent)
                Text(
                    "Implicit cache hit: ${uiState.lastCachedTokens} / ${uiState.lastPromptTokens} tokens (95% off on Helium)",
                    color = ForgeColors.TextMuted,
                    fontSize = 9.5.sp
                )
            }
        }

        // Auto-Recovery Amber Banner
        AnimatedVisibility(visible = uiState.recoveryBanner != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ForgeColors.WarnAmber.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = ForgeColors.WarnAmber, modifier = Modifier.size(14.dp))
                Text(
                    uiState.recoveryBanner.orEmpty(),
                    color = ForgeColors.WarnAmber,
                    fontSize = 10.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // ── Message Stream or Quick Starters ──
        if (turns.isEmpty() && uiState.streamingText.isEmpty()) {
            EmptyChatStarters(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onQuickPrompt = onQuickPrompt
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 10.dp)
            ) {
                items(turns, key = { it.rowId }) { turn ->
                    OverlayChatItem(turn)
                }
                if (uiState.isRunning || uiState.streamingText.isNotEmpty()) {
                    item(key = "live_streaming") {
                        LiveStreamingCard(uiState)
                    }
                }
            }
        }

        // Error + Resume Strip
        uiState.lastErrorText?.let { err ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ForgeColors.DangerRed.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = ForgeColors.DangerRed, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text(err, color = ForgeColors.DangerRed, fontSize = 10.5.sp, modifier = Modifier.weight(1f), maxLines = 2)
                if (uiState.canResumePausedRun) {
                    TextButton(onClick = onResume) { Text("Resume", fontSize = 11.sp) }
                }
            }
        }

        // Approve / Deny Guard Card
        uiState.pendingApproval?.let { req -> OverlayApprovalShield(req, onApprove) }

        // Ask User Tappable Option Chips (saves wasted edits & quota!)
        uiState.pendingQuestion?.let { q ->
            ForgeCard(
                borderColor = ForgeColors.AccentCyan.copy(alpha = 0.7f),
                contentPadding = PaddingValues(10.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(q.question, color = ForgeColors.TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    q.options.forEach { opt ->
                        FilledTonalButton(
                            onClick = { onAnswerQuestion(opt) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text(opt, fontSize = 10.5.sp)
                        }
                    }
                }
            }
        }

        // ── Quick Controls Strip ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ForgeColors.Surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MiniControlChip(
                label = "Mode: ${preset.replaceFirstChar { it.uppercase() }}",
                accent = when (preset) {
                    "eco" -> ForgeColors.LiveGreen
                    "deep" -> ForgeColors.AccentIndigo
                    else -> ForgeColors.AccentCyan
                },
                onClick = onCyclePreset
            )
            MiniControlChip(
                label = "Think: ${thinkOverride?.name ?: "Auto"}",
                accent = ForgeColors.AccentIndigo,
                onClick = onCycleThinking
            )
            MiniControlChip(
                label = "Compact",
                accent = ForgeColors.TextSecondary,
                onClick = onCompact
            )
        }

        // ── Bottom Composer ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ForgeColors.SurfaceRaised)
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = {
                    val clip = pasteClipboard()
                    if (clip.isNotBlank()) onInputChange(if (input.isBlank()) clip else "$input\n$clip")
                },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(Icons.Rounded.ContentPaste, "Paste", tint = ForgeColors.TextMuted, modifier = Modifier.size(18.dp))
            }
            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                placeholder = { Text("Ask to build, fix, or search…", fontSize = 12.sp, color = ForgeColors.TextMuted) },
                modifier = Modifier.weight(1f),
                maxLines = 4,
                shape = RoundedCornerShape(16.dp),
                textStyle = LocalTextStyle.current.copy(fontSize = 12.5.sp, color = ForgeColors.TextPrimary),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ForgeColors.AccentCyan,
                    unfocusedBorderColor = ForgeColors.Border,
                    focusedContainerColor = ForgeColors.Bg,
                    unfocusedContainerColor = ForgeColors.Bg
                )
            )
            val actionColor = if (uiState.isRunning) ForgeColors.DangerRed else ForgeColors.AccentCyan
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (uiState.isRunning || input.isNotBlank()) actionColor else ForgeColors.SurfaceAlt)
                    .clickable {
                        if (uiState.isRunning) onStop() else if (input.isNotBlank()) onSend()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (uiState.isRunning) Icons.Rounded.Stop else Icons.Rounded.Send,
                    contentDescription = if (uiState.isRunning) "Stop" else "Send",
                    tint = if (uiState.isRunning || input.isNotBlank()) Color(0xFF041321) else ForgeColors.TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyChatStarters(modifier: Modifier, onQuickPrompt: (String) -> Unit) {
    val starters = listOf(
        "Inspect Workspace hierarchy using MCP tools",
        "Build a mobile-ready Coin Shop with DataStore",
        "Check Output console and fix Luau errors",
        "Create a responsive touch HUD template"
    )
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = ForgeColors.AccentCyan, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(6.dp))
        Text("Ready for Roblox & Rustudio", color = ForgeColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text("Tap a starter or describe your game feature", color = ForgeColors.TextMuted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
        starters.forEach { text ->
            Surface(
                color = ForgeColors.Surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ForgeColors.Border),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clickable { onQuickPrompt(text) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text, color = ForgeColors.TextSecondary, fontSize = 11.5.sp, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ChevronRight, null, tint = ForgeColors.AccentCyan, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun OverlayChatItem(turn: StoredTurnEntity) {
    if (turn.isToolOutput) {
        CollapsibleToolChip(turn)
        return
    }
    val isUser = turn.role == "user"
    val (copy, _) = rememberClipboardActions()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (isUser) ForgeColors.AccentCyan.copy(alpha = 0.16f) else ForgeColors.Surface,
            shape = RoundedCornerShape(
                topStart = 14.dp,
                topEnd = 14.dp,
                bottomStart = if (isUser) 14.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 14.dp
            ),
            border = BorderStroke(
                1.dp,
                if (isUser) ForgeColors.AccentCyan.copy(alpha = 0.35f) else ForgeColors.Border
            ),
            modifier = Modifier.fillMaxWidth(if (isUser) 0.88f else 0.98f)
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (isUser) "You" else (turn.modelServed ?: "gemini-helium"),
                        color = if (isUser) ForgeColors.AccentCyan else ForgeColors.TextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.weight(1f))
                    if (!isUser) {
                        Icon(
                            Icons.Rounded.ContentCopy, "Copy",
                            tint = ForgeColors.TextMuted,
                            modifier = Modifier.size(13.dp).clickable { copy(turn.displayMarkdown) }
                        )
                    }
                }
                if (isUser) {
                    Text(turn.displayMarkdown, color = ForgeColors.TextPrimary, fontSize = 12.5.sp)
                } else {
                    MarkdownLuauMessage(turn.displayMarkdown, compact = true)
                }
            }
        }
    }
}

@Composable
private fun CollapsibleToolChip(turn: StoredTurnEntity) {
    var expanded by remember { mutableStateOf(false) }
    val title = remember(turn.displayMarkdown) {
        turn.displayMarkdown.substringBefore("]").removePrefix("[").ifBlank { "tool" }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ForgeColors.SurfaceAlt.copy(alpha = 0.7f))
            .border(1.dp, ForgeColors.Border, RoundedCornerShape(10.dp))
            .clickable { expanded = !expanded }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Layers, null, tint = ForgeColors.LiveGreen, modifier = Modifier.size(13.dp))
            Text(title, color = ForgeColors.LiveGreen, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                null, tint = ForgeColors.TextMuted, modifier = Modifier.size(15.dp)
            )
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            Text(
                turn.displayMarkdown,
                color = ForgeColors.TextSecondary,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun LiveStreamingCard(uiState: LiveAgentUiState) {
    Surface(
        color = ForgeColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, ForgeColors.AccentCyan.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThinkingDotsIndicator()
                Text(uiState.statusBadge, color = ForgeColors.AccentCyan, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
            }
            if (uiState.streamingText.isNotEmpty()) {
                MarkdownLuauMessage(uiState.streamingText, compact = true)
            }
        }
    }
}

@Composable
private fun OverlayApprovalShield(req: PendingApproval, onDecision: (ApprovalDecision) -> Unit) {
    val accent = if (req.untrustedWebTainted) ForgeColors.DangerRed else ForgeColors.WarnAmber
    Surface(
        color = accent.copy(alpha = 0.1f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    if (req.untrustedWebTainted) Icons.Rounded.Warning else Icons.Rounded.Shield,
                    null, tint = accent, modifier = Modifier.size(16.dp)
                )
                Text(
                    if (req.untrustedWebTainted) "Verify Action (After Web Read)" else "Approve Write Action",
                    color = accent, fontWeight = FontWeight.Bold, fontSize = 11.5.sp
                )
            }
            Text("${req.toolName} · ${req.targetLabel}", color = ForgeColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF090D14)).padding(7.dp)
            ) {
                Text(
                    req.previewArgs,
                    color = ForgeColors.TextSecondary,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onDecision(ApprovalDecision.DENY) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 6.dp),
                    border = BorderStroke(1.dp, ForgeColors.DangerRed)
                ) { Text("Deny", color = ForgeColors.DangerRed, fontSize = 11.sp) }
                Button(
                    onClick = { onDecision(ApprovalDecision.ALLOW_ONCE) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) { Text("Allow", fontSize = 11.sp) }
                if (!req.untrustedWebTainted) {
                    OutlinedButton(
                        onClick = { onDecision(ApprovalDecision.ALLOW_THIS_RUN) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) { Text("Run", fontSize = 11.sp) }
                }
            }
        }
    }
}

@Composable
private fun HeaderIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit,
    active: Boolean = false
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) ForgeColors.AccentCyan.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, desc, tint = if (active) ForgeColors.AccentCyan else ForgeColors.TextMuted, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun MiniControlChip(label: String, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ForgeColors.SurfaceAlt)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(label, color = accent, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

private fun formatK(tokens: Long): String =
    if (tokens >= 1000) String.format("%.1fk", tokens / 1000.0) else tokens.toString()
