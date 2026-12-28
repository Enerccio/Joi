// The Android app of Joi (see DESIGN.md → The Android app, manual/developer/android-app.md). Three modules, as the iOS app's Swift packages:
// protocol (generated from the JSON Schemas by KotlinGenerator in joi-protocol), client (the server's API, no Android) and app.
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

rootProject.name = "joi-android"
include(":protocol", ":client", ":app")
