pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (providers.gradleProperty("includeAndroid").orNull == "true") google()
        mavenCentral()
    }
}

rootProject.name = "klassify"
include(":klassify-sdk", ":klassify-cli", ":klassify-recipe-runner")
if (providers.gradleProperty("includeAndroid").orNull == "true") {
    include(":klassify-mediapipe-android")
}
