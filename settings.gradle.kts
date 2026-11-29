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

rootProject.name = "hive"

include(":shared:core")
include(":shared:host")
include(":server")
// The evaluation benchmark is left out of the server image, like the app.
if (file("evaluation").isDirectory) include(":evaluation")
// The server image is built without the app, because the app needs the Android SDK.
if (file("client").isDirectory) include(":client")
