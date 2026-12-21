# Engineering Decisions (`ForgeFloat`)

## 1. Repository & Visibility
- **Repo**: `https://github.com/flyupdown677-a11y/ForgeFloat` (created as `--public` per user request).
- **Secrets safety**: `local.properties`, keystores, and raw AI Studio conversation dumps are excluded via `.gitignore` and never committed.

## 2. APK Signing Strategy for Public CI Build
- We build `app-debug.apk` (`./gradlew :app:assembleDebug`) in GitHub Actions so the APK is signed with the standard Android debug certificate and immediately installable on any Android device without committing private release keystores to a public GitHub repository.
- Unit tests (`./gradlew testDebugUnitTest`) run in the same workflow before uploading artifacts and publishing the release.

## 3. Gradle & Android SDK Alignment
- We check exact Maven artifact availability on Google Maven / Maven Central (and adjust `compileSdk` / AGP / Kotlin / Compose BOM / KSP / Hilt versions if any late-2026 version tag is unavailable or incompatible on `ubuntu-latest` GitHub Actions runners).
- We ship a standard Gradle Wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.properties`, and jar) so anyone can clone and build reproducibly.

## 4. Resource Completeness
- Added adaptive vector launcher icons (`ic_launcher`, `ic_launcher_round`) in `app/src/main/res/` using the dark ForgeFloat `#0A0E14` / `#22D3EE` cyan game-dev palette.
- Set `room.schemaLocation` via KSP arg in `:core-data/build.gradle.kts` (or `exportSchema = false` if no schema JSONs committed yet — decided to configure KSP `room.schemaLocation` cleanly so Room exports schemas without warnings!).

## 5. Quality & Scope
- Strictly 9 modules (`:app`, `:core-ui`, `:core-data`, `:core-gemini`, `:core-memory`, `:core-mcp`, `:core-skills`, `:core-web`, `:core-agent`). No `:core-media`, no `:core-router`, no Ktor server, no OpenAI-compatible bloat.
