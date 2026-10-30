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
        // GeckoView (the Firefox engine) is published only on Mozilla's Maven.
        maven("https://maven.mozilla.org/maven2/") {
            content { includeGroupByRegex("org\\.mozilla.*") }
        }
        // NewPipeExtractor (YouTube streams for Save video / audio) is published only on JitPack.
        maven("https://jitpack.io") {
            // Also its nanojson fork (group "com.github.TeamNewPipe", capitals): the regex ignores case.
            content { includeGroupByRegex("(?i)com\\.github\\.teamnewpipe.*") }
        }
    }
}

rootProject.name = "Dhaal"
include(":app")
