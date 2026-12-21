package com.forgefloat.core.agent

import com.forgefloat.core.data.db.ProjectDao
import com.forgefloat.core.data.db.TurnDao
import com.forgefloat.core.gemini.*
import com.forgefloat.core.mcp.McpHubManager
import com.forgefloat.core.mcp.McpImageBlock
import com.forgefloat.core.mcp.SafProjectFallback
import com.forgefloat.core.skills.SkillRepository
import com.forgefloat.core.web.GeminiNativeResearchClient
import kotlinx.serialization.json.*
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IsolatedSubAgentRunner @Inject constructor(
    private val geminiRunner: ResilientGeminiRunner,
    private val pool: GeminiAccountPoolManager,
    private val sanitizer: GeminiHistorySanitizer,
    private val projectDao: ProjectDao,
    private val turnDao: TurnDao,
    private val mcpHub: McpHubManager,
    private val safFallback: SafProjectFallback,
    private val skillRepo: SkillRepository,
    private val nativeResearch: GeminiNativeResearchClient,
    private val json: Json
) {
    suspend fun execute(
        parentRunId: String,
        projectId: String,
        role: SubAgentRole,
        taskBrief: String,
        difficulty: String,
        onStatusUpdate: (String) -> Unit,
        onUsageDelta: suspend (modelId: String, GeminiUsage) -> Unit,
        onRequestApproval: suspend (tool: String, target: String, preview: String) -> ApprovalDecision
    ): SubAgentReport {
        // 1. RESEARCHER: Native Gemini Google Search + URL Context (zero custom functionDeclarations!)
        if (role == SubAgentRole.RESEARCHER) {
            onStatusUpdate("[researcher] Searching Google & reading URLs…")
            val slot = pool.pickBestPair(ModelCapabilityProfile.DEFAULT_CHAIN)?.first
                ?: return SubAgentReport(role.id, difficulty, "ERROR", "No healthy Gemini API key available.", stepsTaken = 0)
            val urls = Regex("https?://[^\\s)>\"']+").findAll(taskBrief).map { it.value }.distinct().toList()
            return runCatching {
                val res = nativeResearch.research(slot.apiKey, taskBrief, urls, ModelCapabilityProfile.DEFAULT_CHAIN)
                pool.recordSuccess(slot.slotName, res.modelUsed)
                SubAgentReport(role.id, difficulty.uppercase(), "OK", res.answerMarkdown.take(2_400), stepsTaken = 1)
            }.getOrElse {
                SubAgentReport(role.id, difficulty.uppercase(), "ERROR", "Research failed: ${it.message}", stepsTaken = 1)
            }
        }

        // 2. Completely sealed context — zero visibility into user chat or sibling sub-agents!
        val isolatedHistory = mutableListOf<GeminiMessageInput>()
        val pinnedSkillBodies = buildString {
            for (skillId in role.pinnedSkillIds) {
                val md = skillRepo.readSkillMarkdown(skillId)
                if (!md.startsWith("Skill '")) { appendLine(md); appendLine() }
            }
        }
        val systemPrompt = ForgeSystemPrompts.buildSubAgentPrompt(
            role = role,
            difficulty = difficulty,
            pinnedSkillBodies = pinnedSkillBodies
        )
        isolatedHistory.add(GeminiMessageInput("user", sanitizer.buildTextTurn("## Assigned Task Brief\n$taskBrief")))

        val thinkLevel = when {
            difficulty.equals("HARD", true) && role in setOf(SubAgentRole.MODELER_3D, SubAgentRole.QA_VERIFIER) -> ThinkingLevel.HIGH
            else -> ThinkingLevel.MEDIUM
        }
        val toolsJson = SubAgentToolPolicy.toolsForSubAgent(role)
        val cfg = ReliabilityConfig(modelChain = ModelCapabilityProfile.DEFAULT_CHAIN)

        var step = 0
        var finalSummary = ""
        val maxSubSteps = 10

        while (step < maxSubSteps) {
            step++
            onStatusUpdate("[${role.id} · ${difficulty.uppercase()}] Step $step/$maxSubSteps…")
            var completed: GeminiRunEvent.Completed? = null
            var failed: GeminiRunEvent.FailedNeedUser? = null

            geminiRunner.executeWithRecovery(
                runId = "${parentRunId}_${role.id}",
                config = cfg,
                systemInstruction = systemPrompt,
                initialHistory = isolatedHistory,
                toolsJson = toolsJson,
                thinkingLevel = thinkLevel,
                onCompactHistory = { isolatedHistory.takeLast(4) }
            ).collect { ev ->
                when (ev) {
                    is GeminiRunEvent.Completed -> completed = ev
                    is GeminiRunEvent.FailedNeedUser -> failed = ev
                    is GeminiRunEvent.Recovering -> onStatusUpdate("[${role.id}] ${ev.statusText}")
                    is GeminiRunEvent.ModelChanged -> onStatusUpdate("[${role.id}] → ${ev.modelId}")
                    else -> Unit
                }
            }

            if (failed != null) {
                return SubAgentReport(role.id, difficulty.uppercase(), "ERROR", failed!!.userMessage, stepsTaken = step)
            }

            val done = completed ?: break
            onUsageDelta(done.modelId, done.result.usage) // Roll sub-agent tokens & cost into chat totals!
            isolatedHistory.add(GeminiMessageInput("model", done.result.rawParts.toString()))

            if (done.result.functionCalls.isEmpty()) {
                finalSummary = done.result.text.trim()
                break
            }

            val pendingImages = mutableListOf<McpImageBlock>()
            for (fc in done.result.functionCalls) {
                val (outText, images) = runTool(role, projectId, fc, onRequestApproval)
                pendingImages.addAll(images)
                isolatedHistory.add(
                    GeminiMessageInput(
                        "user",
                        sanitizer.buildFunctionResponseTurn(fc.id, fc.name, buildJsonObject { put("result", outText.take(9_000)) })
                    )
                )
            }

            // Pass captured MCP screenshots as real Gemini inlineData Parts (never raw base64 text!)
            if (pendingImages.isNotEmpty()) {
                val imgParts = buildJsonArray {
                    add(buildJsonObject {
                        put("text", "Visual inspection screenshot(s) returned by the tool call above:")
                    })
                    pendingImages.take(3).forEach { img ->
                        add(buildJsonObject {
                            put("inlineData", buildJsonObject {
                                put("mimeType", img.mimeType)
                                put("data", img.base64Data)
                            })
                        })
                    }
                }
                isolatedHistory.add(GeminiMessageInput("user", imgParts.toString()))
            }
        }

        val upper = finalSummary.uppercase()
        val status = when {
            role == SubAgentRole.QA_VERIFIER && "VERDICT: FAIL" in upper -> "FAIL"
            role == SubAgentRole.QA_VERIFIER && "VERDICT: PASS" in upper -> "PASS"
            finalSummary.isBlank() -> "PARTIAL"
            else -> "OK"
        }
        val defects = if (status == "FAIL") {
            finalSummary.lines().filter { it.trimStart().matches(Regex("^(\\d+\\.|-)\\s+.*")) }.take(8)
        } else emptyList()

        return SubAgentReport(role.id, difficulty.uppercase(), status, finalSummary.take(1_800), defects = defects, stepsTaken = step)
    }

    private suspend fun runTool(
        role: SubAgentRole,
        projectId: String,
        fc: GeminiFunctionCall,
        onRequestApproval: suspend (String, String, String) -> ApprovalDecision
    ): Pair<String, List<McpImageBlock>> {
        val args = fc.args
        return try {
            when (fc.name) {
                "search_mcp_tools" -> mcpHub.searchTools(
                    args["query"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    args["server_id"]?.jsonPrimitive?.contentOrNull
                ) to emptyList()
                "get_mcp_tool_schema" -> mcpHub.getToolSchema(
                    args["server_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    args["tool_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                ) to emptyList()
                "call_mcp_tool" -> {
                    val serverId = args["server_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val toolName = args["tool_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val rawArgs = args["arguments_json"]?.jsonPrimitive?.contentOrNull ?: "{}"
                    val parsed = json.parseToJsonElement(rawArgs).jsonObject
                    val mutating = mcpHub.requiresApproval(serverId, toolName)
                    if (!role.canWriteMcp && mutating) return "BLOCKED: '${role.id}' is READ-ONLY." to emptyList()
                    if (mutating) {
                        val d = onRequestApproval("[${role.id}] $toolName", serverId, rawArgs.take(360))
                        if (d == ApprovalDecision.DENY) return "DENIED_BY_USER" to emptyList()
                    }
                    val res = mcpHub.callToolStructured(serverId, toolName, parsed)
                    val text = if (res.isError) "MCP_TOOL_ERROR: ${res.text}" else res.text
                    text to res.images
                }
                "get_archived_output" -> {
                    val rowId = args["row_id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                        ?: return "ERROR: Invalid numeric row_id." to emptyList()
                    val turn = turnDao.getByRowId(rowId)
                        ?: return "Archived output #$rowId not found." to emptyList()
                    turn.rawPartsJson.take(14_000) to emptyList()
                }
                "saf_patch" -> {
                    if (!role.canWriteMcp) return "BLOCKED: '${role.id}' is READ-ONLY." to emptyList()
                    val uri = projectDao.getById(projectId)?.safFolderUri ?: return "No SAF folder linked." to emptyList()
                    val docId = args["document_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val findBlock = args["find_block"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val replaceBlock = args["replace_block"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val d = onRequestApproval("[${role.id}] saf_patch", docId, "- ${findBlock.take(120)}\n+ ${replaceBlock.take(120)}")
                    if (d == ApprovalDecision.DENY) return "DENIED_BY_USER" to emptyList()
                    safFallback.patchFile(uri, docId, findBlock, replaceBlock) to emptyList()
                }
                "read_skill" -> skillRepo.readSkillMarkdown(args["skill_id"]?.jsonPrimitive?.contentOrNull.orEmpty()) to emptyList()
                else -> "FORBIDDEN_OR_UNKNOWN_TOOL: ${fc.name}" to emptyList()
            }
        } catch (e: Exception) {
            "ERROR: ${e.message}" to emptyList()
        }
    }
}
