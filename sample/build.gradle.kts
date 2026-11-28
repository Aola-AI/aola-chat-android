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
        informational += setOf("GradleDependency", "AndroidGradlePluginVersion")
    }
}

dependencies {
    implementation(project(":chat"))
}
