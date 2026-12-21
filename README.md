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

## Download & Install (APK)
1. Download **`ForgeFloat-v0.1.0.apk`** from the latest public release:
   https://github.com/flyupdown677-a11y/ForgeFloat/releases/latest
2. Install on your Android device (Android 8.0+ / API 26+).
3. Grant **Display over other apps** permission and optionally disable battery optimization so Android keeps the floating overlay alive over Rustudio.
4. Open the **Models** tab to add one or more Gemini API keys (Account-First rotation across `gemini-helium`), then open the **MCP** tab to connect **Rustudio** (`http://127.0.0.1:44755/mcp`) and optionally **Google Stitch** (`X-Goog-Api-Key`).

## First-Run Notes
- Build environment: OpenJDK 21 + Gradle 9.6.0 + GitHub Actions CI (`.github/workflows/build-apk.yml`).
- Local `local.properties` is excluded from Git; CI builds and publishes `ForgeFloat-v0.1.0.apk` automatically.
