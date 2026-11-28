plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ai.aola.chat"
    compileSdk = 35

    defaultConfig {
        minSdk = 21
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkDependencies = true
        // compileSdk is pinned to 35 on purpose; this check only nags about newer releases
        // and depends on what the network says today, so it would make the build flaky.
        disable += "GradleDependency"
    }
}

dependencies {
    testImplementation(libs.junit)
    // Test-only: on the JVM the Android stubs of org.json do nothing. Not shipped.
    testImplementation(libs.orgJson)
}
