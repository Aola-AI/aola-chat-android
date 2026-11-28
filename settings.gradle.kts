pluginManagement {
    // Every plugin (AGP, vanniktech maven-publish) and its dependencies come from these two.
    repositories {
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "aola-chat-android"
include(":chat")
include(":sample")
