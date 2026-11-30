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

rootProject.name = "TrueNASCompanion"
include(":app")
include(":wearlink")
// The Wear OS app needs Google Play services. The F-Droid recipe deletes wear/ before building, so only include it
// when it is there.
if (file("wear").exists()) include(":wear")
include(":terminal")
project(":terminal").projectDir = file("third_party/termux-terminal")
