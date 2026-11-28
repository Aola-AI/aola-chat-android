plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ai.aola.chat"
    compileSdk = 35

    defaultConfig {
        minSdk = 21
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
        // compileSdk is pinned to 35 on purpose; this check only nags about newer releases and
        // depends on what the network says today, so it is shown but never fails the build.
        // Every other warning still fails it.
        informational += "GradleDependency"
    }
}

dependencies {
    testImplementation(libs.junit)
    // Test-only: on the JVM the Android stubs of org.json do nothing. Not shipped.
    testImplementation(libs.orgJson)

    // Instrumented tests only (run on an emulator); never part of the published library.
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.junit)
    // Tests only: a proxy override that keeps WebView traffic on the device, and the WebView
    // version for the live test. The library itself never uses it.
    androidTestImplementation(libs.androidx.webkit)
}

// The published library must have no runtime dependencies. Fails if the release runtime
// classpath resolves any artifact. It captures the resolution result as a Provider (not the
// Configuration), so the task works with the configuration cache.
tasks.register("verifyNoRuntimeDependencies") {
    val root = configurations.named("releaseRuntimeClasspath")
        .flatMap { it.incoming.resolutionResult.rootComponent }
    doLast {
        val seen = mutableSetOf<ResolvedComponentResult>()
        val queue = ArrayDeque<ResolvedComponentResult>()
        queue.add(root.get())
        while (queue.isNotEmpty()) {
            val component = queue.removeFirst()
            if (!seen.add(component)) continue
            component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { queue.add(it.selected) }
        }
        val found = seen.filter { it.id !is ProjectComponentIdentifier }.map { it.id.displayName }
        check(found.isEmpty()) { "Library has runtime dependencies: $found" }
    }
}

tasks.named("check") { dependsOn("verifyNoRuntimeDependencies") }
