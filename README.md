# ForgeFloat — Floating Android AI Game-Making Assistant

**ForgeFloat** is a lightweight, pure-Gemini native Android floating overlay app (Kotlin + Jetpack Compose) designed to work directly on top of **Rustudio** (Roblox game-making mobile app).

## 9-Module Clean Architecture
No `:core-router`, no `:core-media`, no Ktor embedded server, and no OpenAI-compatible bloat:

1. `:app` — Foreground Floating Overlay Service (4-state UI) + 5-tab companion app (`Projects`, `MCP Hub`, `Skills`, `Memory`, `Models`).
2. `:core-ui` — Dark game-dev Material 3 design system, reusable IDE cards, and Markdown + Luau syntax highlighter.
3. `:core-data` — Room DB v2 (`MIGRATION_1_2`) with FTS4 search, `ActiveSessionStore`, Keystore AES-GCM secret vault, and default Rustudio + Google Stitch seeders.
4. `:core-gemini` — Pure Gemini resilient engine (`400`, `403`, `404`, `429`, `499`, `503`, `MALFORMED_FUNCTION_CALL`, `MAX_TOKENS`, `thoughtSignature` preservation) with DataStore-backed Multi-Account Key Pool:
   - **Account-First** failover on `429` RPM/RPD & `403` (stays on `gemini-helium` across all enabled keys first).
   - **Model-First** failover on `503` / `404`: `gemini-helium` → `gemini-3.8-flash` → `gemini-4-hydrogen` → `gemini-3.5-flash-lite`.
   - Background summaries pinned to `gemini-3.5-flash-lite` on the least-used key.
5. `:core-memory` — Rolling summaries, `ToolOutputScrubber`, `PrefixLockBuilder` (implicit caching), and FTS4 recall.
6. `:core-mcp` — Dual-era Streamable HTTP client (`2026-07-28` + stateful `2025-11-25`), custom `authHeaderName`/`authHeaderPrefix` (Rustudio `127.0.0.1:44755` & Google Stitch `X-Goog-Api-Key`), lazy FTS4 meta-router for 547 tools, `type: "image"` → `McpImageBlock` (no raw base64 text bloat), and `SafProjectFallback` with `patchFile`.
7. `:core-skills` — `SKILL.md` repository, `GitHubSkillSyncer`, `Hard3DModelingSkills` (4 HARD precision skills), and `CuratedRobloxSkills` (5 curated high-impact skills):
   - `stitch-to-roblox-gui`
   - `roblox-game-feel-juice`
   - `roblox-anti-regression`
   - `roblox-rig-animation-workflow`
   - `roblox-low-end-mobile-qa`
8. `:core-web` — Native Gemini `googleSearch` + `urlContext` client (`GeminiNativeResearchClient`) plus SSRF-safe `WebToolsRepository`.
9. `:core-agent` — Strict Hub-and-Spoke multi-agent orchestrator (`Main Manager` → isolated `modeler_3d`, `scripter_luau`, `ui_builder`, `qa_verifier`, `researcher`). Includes `ask_user`, `update_memory_card`, `get_archived_output`, and `saf_patch`. Zero `list_artifacts` / Nano Banana 3 dead fields.

## First-Run Notes
- Build environment in this workspace: OpenJDK 21 + Android SDK (`android-37.0`, `build-tools 36.0.0 / 37.0.0`).
- `gradle.properties` and `local.properties` are already configured for this machine.
- On first build in Android Studio (or Gradle), verify `compileSdk` matches your installed SDK (`37` vs `37.1`) and add your Gemini API key(s) + Stitch API key inside the app's **Models** and **MCP Hub** tabs.
