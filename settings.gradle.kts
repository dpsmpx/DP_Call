pluginManagement {
    repositories {
        google()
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

rootProject.name = "DP_Call"
include(":app")
include(":archive-core")
// Separate application ID and manifest, never linked into the ordinary app.
if (providers.gradleProperty("localLlmQa").orNull == "true") include(":llm-qa")
