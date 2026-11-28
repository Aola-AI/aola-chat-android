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

// The published library must have no runtime dependencies. Fails if the release runtime
// classpath resolves any artifact.
val verifyNoRuntimeDependencies by tasks.registering {
    val classpath = configurations.named("releaseRuntimeClasspath")
    doLast {
        val found = classpath.get().incoming.resolutionResult.allComponents
            .filter { it.id !is ProjectComponentIdentifier }
            .map { it.id.displayName }
        check(found.isEmpty()) { "Library has runtime dependencies: $found" }
    }
}

tasks.named("check") { dependsOn(verifyNoRuntimeDependencies) }
