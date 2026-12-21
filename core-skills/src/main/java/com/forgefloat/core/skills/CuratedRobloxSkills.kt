package com.forgefloat.core.skills

import com.forgefloat.core.data.db.SkillEntity

/**
 * 5 high-impact, zero-fluff curated skills identified during the final quality audit.
 * Paired with Hard3DModelingSkills (4 skills), these avoid overlapping bloat and keep
 * the active default set lean (~20–24 non-overlapping skills).
 */
object CuratedRobloxSkills {
    val all: List<SkillEntity> = listOf(
        SkillEntity(
            id = "stitch-to-roblox-gui",
            name = "Google Stitch → Roblox GUI Bridge",
            description = "Translate Google Stitch HTML/CSS/design tokens into responsive Roblox ScreenGui & UDim2 layouts.",
            tagsCsv = "stitch,ui,gui,roblox,layout",
            sourcePack = "bundled_curated",
            enabled = true,
            alwaysLoad = false,
            markdownBody = """
                # Google Stitch → Roblox GUI Translation Rules
                - **Asset Retrieval**: Always use Stitch MCP `download_file` (never fetch raw `downloadUrl` directly).
                - **Layout Mapping**:
                  - CSS `display: flex` (row/column) → `UIListLayout` with `FillDirection`, `Padding`, `HorizontalAlignment`, `VerticalAlignment`.
                  - CSS `display: grid` → `UIGridLayout` with `CellSize` and `CellPadding` using Scale.
                - **Sizing**: Convert fixed `px` into `UDim2.fromScale(...)` relative to the parent frame + `UIAspectRatioConstraint` so HUDs never clip across phone aspect ratios.
                - **Visual Styling**:
                  - `border-radius` → `UICorner`
                  - `border` → `UIStroke` (`ApplyStrokeMode.Border`)
                  - `linear-gradient` → `UIGradient`
                  - `font-family` / weight → `Font.new(...)` + `TextScaled = true` + `UITextSizeConstraint`
                - **Touch Safety**: Keep interactive buttons at least 44px effective height on mobile and clear of bottom-left thumbstick / bottom-right jump button zones.
            """.trimIndent()
        ),
        SkillEntity(
            id = "roblox-game-feel-juice",
            name = "Roblox Game Feel & Juice",
            description = "Hit-stop, micro camera shake, spring button tweens, floating numbers, pitch-randomized SFX, and 15s onboarding.",
            tagsCsv = "roblox,juice,polish,feel,tween,sfx",
            sourcePack = "bundled_curated",
            enabled = true,
            alwaysLoad = false,
            markdownBody = """
                # Game Feel & Juice Checklist
                - **First 15 Seconds**: Spawn the player facing an obvious glowing objective or first reward with zero walls of text.
                - **UI Feedback**: Add subtle `TweenService` hover/press scale pop (0.94 on press, spring back to 1.0 over 0.12s `Enum.EasingStyle.Back`).
                - **Combat / Impact**: Brief hit-stop flash (`Highlight` or white frame for 0.04–0.07s) + small damped camera shake on crits/hits.
                - **Floating Feedback**: Spawn pooled billboard numbers (`+10`, `CRIT!`) that rise and fade with `Quad` easing.
                - **Audio Variation**: Randomize `Sound.PlaybackSpeed` between `0.92` and `1.08` on repeated footsteps, swings, and coin pickups to avoid robotic repetition.
            """.trimIndent()
        ),
        SkillEntity(
            id = "roblox-anti-regression",
            name = "Roblox Anti-Regression Guard",
            description = "Prevent breaking working systems: inspect callers first, protect live DataStore keys/Remotes, use SchemaVersion.",
            tagsCsv = "roblox,safety,refactor,datastore,remotes",
            sourcePack = "bundled_curated",
            enabled = true,
            alwaysLoad = true,
            markdownBody = """
                # Anti-Regression Rules (Mandatory)
                1. **Inspect Before Renaming**: Search all callers/listeners before renaming any `ModuleScript`, `RemoteEvent`, `RemoteFunction`, or Attribute.
                2. **DataStore Compatibility**: Never silently rename or delete existing saved DataStore keys. Bump `SchemaVersion` and write an idempotent migration step for older player data.
                3. **Minimal Diffs**: Prefer targeted edits (`saf_patch` or narrow script patches) over rewriting entire working files.
                4. **Verify After Changes**: Re-check console errors and dependent flows via `qa_verifier` after touching core systems.
            """.trimIndent()
        ),
        SkillEntity(
            id = "roblox-rig-animation-workflow",
            name = "Roblox Rig & Animation Workflow",
            description = "R15/R6 Motor6D, Animator, AnimationTrack priorities, and RuANIMATOR MCP discovery.",
            tagsCsv = "roblox,animation,rig,motor6d,r15,r6",
            sourcePack = "bundled_curated",
            enabled = true,
            alwaysLoad = false,
            markdownBody = """
                # Rig & Animation Rules
                - **Discover First**: Always call `search_mcp_tools("anim")` before attempting animation edits so you use Rustudio's built-in `RuANIMATOR` tools accurately.
                - **Joints & Loading**: Use `Motor6D` for articulated rigs and load tracks exclusively through `Humanoid:FindFirstChildOfClass("Animator")`, never deprecated `Humanoid:LoadAnimation()`.
                - **Track Priorities**:
                  - `Core` / `Idle` for breathing/ambient loops
                  - `Movement` for walk/run/jump
                  - `Action`–`Action4` for attacks, emotes, reloads, and overrides
                - **Cleanup**: Stop/destroy temporary tracks on unequip, death, or `CharacterRemoving` to prevent stuck poses or memory leaks.
            """.trimIndent()
        ),
        SkillEntity(
            id = "roblox-low-end-mobile-qa",
            name = "Low-End Android & Mobile QA",
            description = "Touch-zone clearance, TextScaled constraints, particle/instance budgets, WaitForChild timeouts, StreamingEnabled safety.",
            tagsCsv = "roblox,mobile,qa,performance,android",
            sourcePack = "bundled_curated",
            enabled = true,
            alwaysLoad = false,
            markdownBody = """
                # Low-End Mobile QA Checklist
                - **Touch Controls**: Never place clickable HUD buttons over the bottom-left thumbstick or bottom-right jump button areas.
                - **Typography**: Pair `TextScaled = true` with `UITextSizeConstraint` (`MinTextSize`, `MaxTextSize`) so labels stay sharp on 720p phones and tablets alike.
                - **Instance & Particle Budgets**: Reuse/pool VFX, avoid unbounded `while true` loops spawning parts, and cap concurrent particle emitters.
                - **Safe Yielding**: Always pass a timeout to `WaitForChild(name, 10)` on client scripts and guard `nil` returns when `StreamingEnabled` is on.
                - **Frame Budget**: Prefer `CollectionService` tags + single centralized listeners over hundreds of duplicate per-part scripts.
            """.trimIndent()
        )
    )
}
