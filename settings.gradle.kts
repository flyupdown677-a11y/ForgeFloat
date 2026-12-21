pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ForgeFloat"
include(
    ":app",
    ":core-ui",
    ":core-data",
    ":core-gemini",
    ":core-memory",
    ":core-mcp",
    ":core-skills",
    ":core-web",
    ":core-agent"
)
