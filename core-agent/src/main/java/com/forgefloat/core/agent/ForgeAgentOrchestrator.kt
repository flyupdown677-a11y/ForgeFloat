package com.forgefloat.core.agent

import com.forgefloat.core.data.db.AgentRunDao
import com.forgefloat.core.data.db.AgentRunEntity
import com.forgefloat.core.data.db.ChatDao
import com.forgefloat.core.data.db.MemoryCardDao
import com.forgefloat.core.data.db.MemoryCardEntity
import com.forgefloat.core.data.db.ProjectDao
import com.forgefloat.core.data.db.StoredTurnEntity
import com.forgefloat.core.data.db.TurnDao
import com.forgefloat.core.gemini.GeminiAccountPoolManager
import com.forgefloat.core.gemini.GeminiFunctionCall
import com.forgefloat.core.gemini.GeminiHistorySanitizer
import com.forgefloat.core.gemini.GeminiRunEvent
import com.forgefloat.core.gemini.ModelCapabilityProfile
import com.forgefloat.core.gemini.ReliabilityConfig
import com.forgefloat.core.gemini.ResilientGeminiRunner
import com.forgefloat.core.gemini.ThinkingLevel
import com.forgefloat.core.mcp.McpHubManager
import com.forgefloat.core.memory.PrefixLockBuilder
import com.forgefloat.core.memory.RollingSummarizer
import com.forgefloat.core.memory.TokenBudgetPreset
import com.forgefloat.core.memory.TokenEstimator
import com.forgefloat.core.memory.ToolOutputScrubber
import com.forgefloat.core.skills.SkillRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class ApprovalDecision { ALLOW_ONCE, ALLOW_THIS_RUN, DENY }

data class PendingApproval(
    val toolName: String,
    val targetLabel: String,
    val previewArgs: String,
    val untrustedWebTainted: Boolean,
    val deferred: CompletableDeferred<ApprovalDecision>
)

data class PendingUserQuestion(
    val question: String,
    val options: List<String>,
    val deferred: CompletableDeferred<String>
)

data class LiveAgentUiState(
    val isRunning: Boolean = false,
    val activeRunId: String? = null,
    val statusBadge: String = "Ready",
    val recoveryBanner: String? = null,
    val activeModel: String = "gemini-helium",
    val streamingText: String = "",
    val stepIndex: Int = 0,
    val maxSteps: Int = 18,
    val lastPromptTokens: Long = 0L,
    val lastCachedTokens: Long = 0L,
    val cacheHitPercent: Int = 0,
    val estimatedCostUsd: Double = 0.0,
    val pendingApproval: PendingApproval? = null,
    val pendingQuestion: PendingUserQuestion? = null,
    val subAgentTrace: List<SubAgentTraceEntry> = emptyList(),
    val canResumePausedRun: Boolean = false,
    val lastErrorText: String? = null
)

@Singleton
class ForgeAgentOrchestrator @Inject constructor(
    private val projectDao: ProjectDao,
    private val chatDao: ChatDao,
    private val turnDao: TurnDao,
    private val memoryCardDao: MemoryCardDao,
    private val agentRunDao: AgentRunDao,
    private val pool: GeminiAccountPoolManager,
    private val geminiRunner: ResilientGeminiRunner,
    private val sanitizer: GeminiHistorySanitizer,
    private val prefixBuilder: PrefixLockBuilder,
    private val scrubber: ToolOutputScrubber,
    private val summarizer: RollingSummarizer,
    private val estimator: TokenEstimator,
    private val mcpHub: McpHubManager,
    private val skillRepo: SkillRepository,
    private val subAgentRunner: IsolatedSubAgentRunner,
    private val json: Json
) {
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _uiState = MutableStateFlow(LiveAgentUiState())
    val uiState: StateFlow<LiveAgentUiState> = _uiState.asStateFlow()

    @Volatile
    private var activeJob: kotlinx.coroutines.Job? = null
    private var cachedStaticSystemPrompt: String? = null
    private var cachedSkillsHash: Int = 0

    fun invalidateSystemPrefix() {
        cachedStaticSystemPrompt = null
    }

    fun answerApproval(decision: ApprovalDecision) {
        _uiState.value.pendingApproval?.deferred?.complete(decision)
    }

    fun answerUserQuestion(choice: String) {
        _uiState.value.pendingQuestion?.deferred?.complete(choice)
    }

    fun stopCurrentRun() {
        activeJob?.cancel()
        _uiState.value.pendingApproval?.deferred?.complete(ApprovalDecision.DENY)
        _uiState.value.pendingQuestion?.deferred?.complete("(User stopped the run)")
        _uiState.update {
            it.copy(
                isRunning = false,
                pendingApproval = null,
                pendingQuestion = null,
                statusBadge = "Stopped",
                canResumePausedRun = it.activeRunId != null
            )
        }
    }

    fun startUserTurn(
        projectId: String,
        chatId: String,
        userText: String,
        presetOverride: String? = null,
        thinkOverride: ThinkingLevel? = null,
        appVersion: String = "0.1.0"
    ) {
        val clean = userText.trim()
        if (clean.isEmpty() || _uiState.value.isRunning) return

        activeJob = bgScope.launch {
            val runId = UUID.randomUUID().toString()
            turnDao.insert(
                StoredTurnEntity(
                    projectId = projectId,
                    chatId = chatId,
                    runId = runId,
                    role = "user",
                    rawPartsJson = sanitizer.buildTextTurn(clean),
                    displayMarkdown = clean,
                    tokenEstimate = estimator.estimate(clean)
                )
            )
            runCheckpointedLoop(
                runId = runId,
                projectId = projectId,
                chatId = chatId,
                userPromptHint = clean,
                presetOverride = presetOverride,
                thinkOverride = thinkOverride,
                appVersion = appVersion
            )
        }
    }

    fun resumeLastRun(projectId: String, chatId: String, appVersion: String = "0.1.0") {
        val existingRunId = _uiState.value.activeRunId ?: return
        if (_uiState.value.isRunning) return
        activeJob = bgScope.launch {
            runCheckpointedLoop(
                runId = existingRunId,
                projectId = projectId,
                chatId = chatId,
                userPromptHint = "Resume pending task",
                presetOverride = null,
                thinkOverride = null,
                appVersion = appVersion
            )
        }
    }

    fun compactNow(chatId: String) {
        bgScope.launch {
            val key = pool.pickLeastUsedKeyForModel("gemini-3.5-flash-lite")?.apiKey ?: return@launch
            _uiState.update { it.copy(statusBadge = "Compacting memory…") }
            val ok = summarizer.compactOldTurns(chatId, key)
            _uiState.update {
                it.copy(statusBadge = if (ok) "Memory compacted" else "Nothing to compact")
            }
        }
    }

    private suspend fun runCheckpointedLoop(
        runId: String,
        projectId: String,
        chatId: String,
        userPromptHint: String,
        presetOverride: String?,
        thinkOverride: ThinkingLevel?,
        appVersion: String
    ) {
        val project = projectDao.getById(projectId) ?: return
        val preset = TokenBudgetPreset.byId(presetOverride ?: project.preferredPreset)
        val chain = buildList {
            add(preset.primaryModel)
            ModelCapabilityProfile.DEFAULT_CHAIN.forEach { if (it !in this) add(it) }
        }
        val reliabilityCfg = ReliabilityConfig(modelChain = chain)
        val staticPrompt = getOrBuildStaticPrompt(appVersion)

        var step = 0
        var sawUntrustedWeb = false
        var allowAllThisRun = false
        var recentErrorCount = 0
        var lastToolSignature = ""
        var sameToolFailStreak = 0

        val runEntity = AgentRunEntity(
            runId = runId,
            projectId = projectId,
            chatId = chatId,
            status = "RUNNING",
            stepIndex = 0,
            maxSteps = 18,
            activeModelId = chain.first()
        )
        agentRunDao.upsert(runEntity)
        _uiState.update {
            it.copy(
                isRunning = true,
                activeRunId = runId,
                statusBadge = "Thinking…",
                recoveryBanner = null,
                streamingText = "",
                stepIndex = 0,
                maxSteps = 18,
                activeModel = chain.first(),
                canResumePausedRun = false,
                lastErrorText = null
            )
        }

        try {
            while (step < runEntity.maxSteps) {
                step++
                val chat = chatDao.getById(chatId) ?: return
                val memories = memoryCardDao.getPinned(projectId)
                val uncompacted = turnDao.getUncompactedTurns(chatId, chat.summaryCoversUpToRowId)
                val liveStatus = "${mcpHub.liveStatusLine()} | Preset: ${preset.label} | Step $step/${runEntity.maxSteps}"
                val assembled = prefixBuilder.assemble(
                    staticSystemPrompt = staticPrompt,
                    chat = chat,
                    pinnedMemories = memories,
                    uncompactedTurns = uncompacted,
                    liveMicroStatus = liveStatus,
                    preset = preset
                )

                val thinkingLevel = chooseHeliumThinkingLevel(
                    preset = preset,
                    overrideLevel = thinkOverride,
                    promptHint = userPromptHint,
                    step = step,
                    errorStreak = recentErrorCount
                )

                _uiState.update { it.copy(stepIndex = step, statusBadge = "Step $step/${runEntity.maxSteps}…") }
                agentRunDao.upsert(runEntity.copy(stepIndex = step, status = "RUNNING", updatedAt = System.currentTimeMillis()))

                var completedEvent: GeminiRunEvent.Completed? = null
                var fatalEvent: GeminiRunEvent.FailedNeedUser? = null

                geminiRunner.executeWithRecovery(
                    runId = runId,
                    config = reliabilityCfg,
                    systemInstruction = assembled.staticSystemInstruction,
                    initialHistory = assembled.contents,
                    toolsJson = SubAgentToolPolicy.MAIN_AGENT_TOOLS,
                    thinkingLevel = thinkingLevel,
                    onCompactHistory = { aggressive ->
                        pool.pickLeastUsedKeyForModel("gemini-3.5-flash-lite")?.let { k ->
                            summarizer.compactOldTurns(chatId, k.apiKey, keepTailCount = if (aggressive) 3 else 6)
                        }
                        val refreshedChat = chatDao.getById(chatId) ?: chat
                        val refreshedTurns = turnDao.getUncompactedTurns(chatId, refreshedChat.summaryCoversUpToRowId)
                        prefixBuilder.assemble(
                            staticPrompt, refreshedChat, memories, refreshedTurns, liveStatus, preset,
                            forceAggressiveTail = aggressive
                        ).contents
                    }
                ).collect { event ->
                    when (event) {
                        is GeminiRunEvent.TextDelta -> _uiState.update {
                            it.copy(streamingText = event.fullTextSoFar)
                        }
                        is GeminiRunEvent.Recovering -> {
                            recentErrorCount++
                            _uiState.update {
                                it.copy(statusBadge = event.statusText, recoveryBanner = event.statusText)
                            }
                        }
                        is GeminiRunEvent.ModelChanged -> _uiState.update {
                            it.copy(
                                activeModel = event.modelId,
                                recoveryBanner = event.reason,
                                statusBadge = "Switched → ${event.modelId}"
                            )
                        }
                        is GeminiRunEvent.RequestCompaction -> _uiState.update {
                            it.copy(statusBadge = "Compacting context…", recoveryBanner = event.reason)
                        }
                        is GeminiRunEvent.WaitingForNetwork -> _uiState.update {
                            it.copy(statusBadge = "Offline — waiting to auto-resume…")
                        }
                        is GeminiRunEvent.Completed -> completedEvent = event
                        is GeminiRunEvent.FailedNeedUser -> fatalEvent = event
                    }
                }

                if (fatalEvent != null) {
                    val f = fatalEvent!!
                    agentRunDao.upsert(
                        runEntity.copy(
                            stepIndex = step,
                            status = "FAILED",
                            lastError = f.userMessage,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    _uiState.update {
                        it.copy(
                            isRunning = false,
                            statusBadge = "Paused (${f.errorCode ?: "error"})",
                            lastErrorText = f.userMessage,
                            canResumePausedRun = f.canResume
                        )
                    }
                    return
                }

                val done = completedEvent ?: return
                val res = done.result

                // Update live token + cache hit % + estimated USD (Helium rates)
                chatDao.addTokenUsage(chatId, res.usage.promptTokens, res.usage.cachedContentTokens, res.usage.outputTokens)
                val cachePct = if (res.usage.promptTokens > 0) {
                    ((res.usage.cachedContentTokens * 100L) / res.usage.promptTokens).toInt()
                } else 0
                val deltaCost = estimateUsd(done.modelId, res.usage.promptTokens, res.usage.cachedContentTokens, res.usage.outputTokens + res.usage.thoughtsTokens)
                _uiState.update {
                    it.copy(
                        activeModel = done.modelId,
                        lastPromptTokens = res.usage.promptTokens,
                        lastCachedTokens = res.usage.cachedContentTokens,
                        cacheHitPercent = cachePct,
                        estimatedCostUsd = it.estimatedCostUsd + deltaCost
                    )
                }

                // Persist EXACT rawPartsJson (keeps thoughtSignature intact for turn 2+!)
                turnDao.insert(
                    StoredTurnEntity(
                        projectId = projectId,
                        chatId = chatId,
                        runId = runId,
                        role = "model",
                        rawPartsJson = res.rawParts.toString(),
                        displayMarkdown = res.text.ifBlank {
                            res.functionCalls.joinToString("\n") { "Calling `${it.name}`…" }
                        },
                        tokenEstimate = estimator.estimate(res.rawParts.toString()),
                        modelServed = res.modelServed ?: done.modelId
                    )
                )

                // No tool calls → turn complete! Kick off background compaction if needed.
                if (res.functionCalls.isEmpty()) {
                    agentRunDao.upsert(runEntity.copy(status = "COMPLETED", stepIndex = step, updatedAt = System.currentTimeMillis()))
                    _uiState.update {
                        it.copy(isRunning = false, statusBadge = "Ready", streamingText = "")
                    }
                    if (assembled.shouldTriggerBackgroundSummary) {
                        pool.pickLeastUsedKeyForModel("gemini-3.5-flash-lite")?.let { k ->
                            bgScope.launch { summarizer.compactOldTurns(chatId, k.apiKey) }
                        }
                    }
                    return
                }

                // Execute each requested tool call with circuit breaker & approval gate
                for (fc in res.functionCalls) {
                    val toolSig = "${fc.name}:${fc.args}"
                    _uiState.update { it.copy(statusBadge = "Tool: ${fc.name}…") }

                    val rawResult = if (sameToolFailStreak >= 3 && toolSig == lastToolSignature) {
                        "CIRCUIT_BREAKER: Repeated failure calling ${fc.name}. Inspect schema/console logs first or ask the user."
                    } else {
                        executeToolCall(
                            fc = fc,
                            runId = runId,
                            projectId = projectId,
                            chatId = chatId,
                            appVersion = appVersion,
                            activeModel = done.modelId,
                            preset = preset,
                            untaintedSafeAuto = allowAllThisRun && !sawUntrustedWeb,
                            sawUntrustedWeb = sawUntrustedWeb,
                            onGrantAllThisRun = { allowAllThisRun = true }
                        )
                    }

                    if (fc.name == "fetch_url" || fc.name == "search_web") {
                        sawUntrustedWeb = true
                    }

                    if (rawResult.startsWith("ERROR") || rawResult.startsWith("MCP_TOOL_ERROR")) {
                        if (toolSig == lastToolSignature) sameToolFailStreak++ else sameToolFailStreak = 1
                        lastToolSignature = toolSig
                        recentErrorCount++
                    } else {
                        sameToolFailStreak = 0
                    }

                    val scrubbed = scrubber.scrubFreshOutput(rawResult, preset.maxSingleToolOutputChars)
                    val responseObj = buildJsonObject { put("result", scrubbed) }
                    val responsePartsJson = sanitizer.buildFunctionResponseTurn(fc.id, fc.name, responseObj)
                    val insertedRowId = turnDao.insert(
                        StoredTurnEntity(
                            projectId = projectId,
                            chatId = chatId,
                            runId = runId,
                            role = "tool_response",
                            rawPartsJson = responsePartsJson,
                            displayMarkdown = "[${fc.name}] ${scrubbed.take(260)}",
                            tokenEstimate = estimator.estimate(scrubbed),
                            isToolOutput = true,
                            toolStubSummary = scrubber.makeStubSummary(0L, fc.name, scrubbed)
                        )
                    )
                    if (insertedRowId > 0) {
                        turnDao.updateToolStub(
                            insertedRowId,
                            scrubber.makeStubSummary(insertedRowId, fc.name, scrubbed)
                        )
                    }
                }
                _uiState.update { it.copy(streamingText = "") }
            }

            // Reached maxSteps guard
            _uiState.update {
                it.copy(
                    isRunning = false,
                    statusBadge = "Paused (step limit)",
                    canResumePausedRun = true,
                    recoveryBanner = "Reached ${runEntity.maxSteps} steps safety cap. Tap Resume to continue."
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    isRunning = false,
                    statusBadge = "Error",
                    lastErrorText = e.message ?: "Unexpected agent error",
                    canResumePausedRun = true
                )
            }
        }
    }

    private suspend fun executeToolCall(
        fc: GeminiFunctionCall,
        runId: String,
        projectId: String,
        chatId: String,
        appVersion: String,
        activeModel: String,
        preset: TokenBudgetPreset,
        untaintedSafeAuto: Boolean,
        sawUntrustedWeb: Boolean,
        onGrantAllThisRun: () -> Unit
    ): String {
        val args = fc.args
        return try {
            when (fc.name) {
                "dispatch_sub_agent" -> {
                    val roleRaw = args["role"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val role = SubAgentRole.fromId(roleRaw)
                        ?: return "ERROR: Unknown role '$roleRaw'. Use modeler_3d | scripter_luau | ui_builder | qa_verifier | researcher."
                    val brief = args["task_brief"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val difficulty = args["difficulty"]?.jsonPrimitive?.contentOrNull ?: role.defaultDifficulty

                    val report = subAgentRunner.execute(
                        parentRunId = runId,
                        projectId = projectId,
                        role = role,
                        taskBrief = brief,
                        difficulty = difficulty,
                        onStatusUpdate = { s -> _uiState.update { it.copy(statusBadge = s) } },
                        onUsageDelta = { modelId, usage ->
                            chatDao.addTokenUsage(chatId, usage.promptTokens, usage.cachedContentTokens, usage.outputTokens)
                            val delta = estimateUsd(modelId, usage.promptTokens, usage.cachedContentTokens, usage.outputTokens + usage.thoughtsTokens)
                            _uiState.update { it.copy(estimatedCostUsd = it.estimatedCostUsd + delta) }
                        },
                        onRequestApproval = { tool, target, preview ->
                            if (untaintedSafeAuto) ApprovalDecision.ALLOW_ONCE
                            else requestOverlayApproval(tool, target, preview, sawUntrustedWeb)
                        }
                    )

                    _uiState.update {
                        it.copy(
                            subAgentTrace = (it.subAgentTrace + SubAgentTraceEntry(
                                id = UUID.randomUUID().toString(),
                                role = role,
                                brief = brief.take(120),
                                difficulty = difficulty.uppercase(),
                                report = report
                            )).takeLast(12)
                        )
                    }
                    json.encodeToString(SubAgentReport.serializer(), report)
                }
                "ask_user" -> {
                    val question = args["question"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val options = args["options_csv"]?.jsonPrimitive?.contentOrNull
                        .orEmpty()
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .take(4)
                    val deferred = CompletableDeferred<String>()
                    _uiState.update {
                        it.copy(
                            statusBadge = "Waiting for your choice…",
                            pendingQuestion = PendingUserQuestion(question, options, deferred)
                        )
                    }
                    val chosen = deferred.await()
                    _uiState.update { it.copy(pendingQuestion = null) }
                    "USER_CHOICE: $chosen"
                }
                "update_memory_card" -> {
                    val title = args["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        .ifBlank { "Game Blueprint" }
                    val content = args["content"]?.jsonPrimitive?.contentOrNull.orEmpty().take(4_000)
                    val existing = memoryCardDao.findByTitle(projectId, title)
                    val card = MemoryCardEntity(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        projectId = projectId,
                        title = title,
                        content = content,
                        pinned = true,
                        updatedAt = System.currentTimeMillis()
                    )
                    memoryCardDao.upsert(card)
                    "Saved pinned memory card '$title' (${content.length} chars)."
                }
                "get_archived_output" -> {
                    val rowId = args["row_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        ?: return "ERROR: Invalid numeric row_id."
                    val turn = turnDao.getByRowId(rowId)
                        ?: return "Archived output #$rowId not found."
                    turn.rawPartsJson.take(14_000)
                }
                "read_skill" -> skillRepo.readSkillMarkdown(args["skill_id"]?.jsonPrimitive?.contentOrNull.orEmpty())
                "save_skill" -> {
                    val id = args["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val name = args["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val desc = args["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val tags = args["tags_csv"]?.jsonPrimitive?.contentOrNull ?: "roblox,custom"
                    val body = args["markdown_body"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val decision = requestOverlayApproval(
                        toolName = "save_skill",
                        targetLabel = "Skills Library ($id)",
                        previewArgs = desc,
                        untrustedWebTainted = sawUntrustedWeb
                    )
                    if (decision == ApprovalDecision.DENY) return "DENIED_BY_USER"
                    skillRepo.saveSkill(id, name, desc, tags, body, sourcePack = "ai_created")
                    invalidateSystemPrefix()
                    "Saved skill '$id'. It will appear in your skill index next session."
                }
                "search_history" -> summarizer.recallHistory(projectId, args["query"]?.jsonPrimitive?.contentOrNull.orEmpty())
                "get_app_info" -> {
                    val skillCount = skillRepo.getEnabledSkills().size
                    val mcpStatus = mcpHub.liveStatusLine()
                    val keyCount = pool.getAccounts().count { it.enabled }
                    "ForgeFloat v$appVersion | Active Model: $activeModel | Keys: $keyCount | Preset: ${preset.label} | Enabled Skills: $skillCount | $mcpStatus"
                }
                else -> "ERROR: Unknown tool '${fc.name}'."
            }
        } catch (e: Exception) {
            "ERROR executing ${fc.name}: ${e.message}"
        }
    }

    private suspend fun requestOverlayApproval(
        toolName: String,
        targetLabel: String,
        previewArgs: String,
        untrustedWebTainted: Boolean
    ): ApprovalDecision {
        val deferred = CompletableDeferred<ApprovalDecision>()
        _uiState.update {
            it.copy(
                statusBadge = "Approval needed: $toolName",
                pendingApproval = PendingApproval(toolName, targetLabel, previewArgs, untrustedWebTainted, deferred)
            )
        }
        val decision = deferred.await()
        _uiState.update { it.copy(pendingApproval = null) }
        return decision
    }

    private fun chooseHeliumThinkingLevel(
        preset: TokenBudgetPreset,
        overrideLevel: ThinkingLevel?,
        promptHint: String,
        step: Int,
        errorStreak: Int
    ): ThinkingLevel {
        if (overrideLevel != null) return overrideLevel
        if (preset.id == "eco") return ThinkingLevel.LOW
        val lower = promptHint.lowercase()
        val isHard = listOf("architect", "datastore", "security", "exploit", "debug", "refactor", "system")
            .any { it in lower }
        return when {
            preset.id == "deep" && errorStreak >= 2 -> ThinkingLevel.XHIGH
            preset.id == "deep" || isHard -> ThinkingLevel.HIGH
            step > 1 && errorStreak == 0 -> ThinkingLevel.LOW
            else -> ThinkingLevel.MEDIUM // Avoids Helium's costly HIGH default on routine edits!
        }
    }

    private suspend fun getOrBuildStaticPrompt(appVersion: String): String {
        val skills = skillRepo.getEnabledSkills()
        val hash = skills.hashCode()
        val cached = cachedStaticSystemPrompt
        if (cached != null && hash == cachedSkillsHash) return cached
        val built = ForgeSystemPrompts.buildMainManagerPrompt(appVersion, skills)
        cachedStaticSystemPrompt = built
        cachedSkillsHash = hash
        return built
    }

    private fun estimateUsd(modelId: String, prompt: Long, cached: Long, output: Long): Double {
        val nonCachedIn = (prompt - cached).coerceAtLeast(0L)
        return when {
            modelId.startsWith("gemini-helium") ->
                (nonCachedIn * 1.50 + cached * 0.075 + output * 7.50) / 1_000_000.0
            modelId.startsWith("gemini-3.5-flash-lite") ->
                (nonCachedIn * 0.30 + cached * 0.03 + output * 2.50) / 1_000_000.0
            else ->
                (nonCachedIn * 1.50 + cached * 0.15 + output * 7.50) / 1_000_000.0
        }
    }
}
