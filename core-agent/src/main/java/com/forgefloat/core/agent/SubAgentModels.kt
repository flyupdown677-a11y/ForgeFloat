package com.forgefloat.core.agent

import kotlinx.serialization.Serializable

enum class SubAgentRole(
    val id: String,
    val displayName: String,
    val defaultDifficulty: String,
    val pinnedSkillIds: List<String>,
    val canWriteMcp: Boolean
) {
    MODELER_3D(
        id = "modeler_3d",
        displayName = "3D Modeler",
        defaultDifficulty = "HARD", // Locked to HARD precision by default!
        pinnedSkillIds = listOf(
            "roblox-3d-hard-precision",
            "roblox-3d-procedural-luau",
            "roblox-3d-mesh-pbr-blender",
            "roblox-rig-animation-workflow"
        ),
        canWriteMcp = true
    ),
    SCRIPTER_LUAU(
        id = "scripter_luau",
        displayName = "Luau Scripter",
        defaultDifficulty = "MEDIUM",
        pinnedSkillIds = listOf(
            "roblox-luau-core",
            "roblox-anti-regression",
            "roblox-game-feel-juice"
        ),
        canWriteMcp = true
    ),
    UI_BUILDER(
        id = "ui_builder",
        displayName = "Mobile UI Builder",
        defaultDifficulty = "MEDIUM",
        pinnedSkillIds = listOf(
            "roblox-luau-core",
            "stitch-to-roblox-gui",
            "roblox-low-end-mobile-qa"
        ),
        canWriteMcp = true
    ),
    QA_VERIFIER(
        id = "qa_verifier",
        displayName = "QA Verifier",
        defaultDifficulty = "HARD",
        pinnedSkillIds = listOf(
            "roblox-3d-qa-inspection",
            "roblox-3d-hard-precision",
            "roblox-low-end-mobile-qa"
        ),
        canWriteMcp = false // Read-only critic — reports defects ONLY to Main Agent!
    ),
    RESEARCHER(
        id = "researcher",
        displayName = "Web Researcher",
        defaultDifficulty = "LOW",
        pinnedSkillIds = emptyList(),
        canWriteMcp = false // Quarantined from MCP write tools!
    );

    companion object {
        fun fromId(raw: String): SubAgentRole? = entries.firstOrNull { it.id.equals(raw.trim(), true) }
    }
}

@Serializable
data class SubAgentReport(
    val roleId: String,
    val difficulty: String,
    val status: String,              // OK | PASS | FAIL | PARTIAL | ERROR
    val summary: String,
    val artifactIds: List<String> = emptyList(),
    val defects: List<String> = emptyList(),
    val stepsTaken: Int = 0
)

data class SubAgentTraceEntry(
    val id: String,
    val role: SubAgentRole,
    val brief: String,
    val difficulty: String,
    val report: SubAgentReport,
    val timestamp: Long = System.currentTimeMillis()
)
