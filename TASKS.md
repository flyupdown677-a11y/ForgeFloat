# ForgeFloat Build & Release Tasks

- [x] 1. Initialize Git repository, `.gitignore`, `DECISIONS.md`, and initial commit
- [x] 2. Audit and fix Android resources, launcher icon, `AndroidManifest.xml`, and Room schema config across all 9 modules
- [x] 3. Audit all Kotlin files across `:core-data`, `:core-gemini`, `:core-memory`, `:core-mcp`, `:core-skills`, `:core-web`, `:core-ui`, `:core-agent`, `:app` for cross-module signature mismatches, missing imports, or extraction artifacts
- [x] 4. Verify dependency versions (`gradle/libs.versions.toml`) and configure Gradle 9.x wrapper + GitHub Actions CI workflow (`.github/workflows/build-apk.yml`)
- [x] 5. Create public GitHub repository `flyupdown677-a11y/ForgeFloat` and push code
- [x] 6. Run GitHub Actions APK build (`assembleDebug` + unit tests), monitor logs, fix any compile/resource/Hilt/KSP/Compose errors, and re-run until CI succeeds 100%
- [x] 7. Publish public GitHub Release (`v0.1.0`) with the built installable APK attached and update `README.md` with download/install instructions
- [x] 8. Final verification of public repo visibility, release asset download availability, clean git status, and documentation
