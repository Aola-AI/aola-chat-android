plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "ai.aola.chat.sample"
    compileSdk = 35

    defaultConfig {
        applicationId = "ai.aola.chat.sample"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        // compileSdk and targetSdk are pinned to 35 on purpose, like the library's, and Gradle and
        // AGP to releases at least 14 days old. These checks only nag about newer releases, so
        // they are shown but never fail the build. Every other warning still fails it.
        informational += setOf("GradleDependency", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

dependencies {
    implementation(project(":chat"))
}
