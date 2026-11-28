plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.maven.publish)
}

// The release workflow passes the tag as -PVERSION=<x.y.z>; a local build is a snapshot.
version = providers.gradleProperty("VERSION").getOrElse("0.0.0-SNAPSHOT")

android {
    namespace = "ai.aola.chat"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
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
        // compileSdk is pinned to 35, and Gradle and AGP are pinned to releases at least 14 days
        // old, on purpose. These two checks only nag about newer releases and depend on what the
        // network says today, so they are shown but never fail the build. Every other warning
        // still fails it.
        informational += setOf("GradleDependency", "AndroidGradlePluginVersion")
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
// classpath resolves any artifact, or declares one that can't be resolved. It captures the
// resolution result as a Provider (not the Configuration), so the task works with the
// configuration cache.
tasks.register("verifyNoRuntimeDependencies") {
    val root = configurations.named("releaseRuntimeClasspath")
        .flatMap { it.incoming.resolutionResult.rootComponent }
    doLast {
        val seen = mutableSetOf<ResolvedComponentResult>()
        val queue = ArrayDeque<ResolvedComponentResult>()
        val unresolved = mutableListOf<String>()
        queue.add(root.get())
        while (queue.isNotEmpty()) {
            val component = queue.removeFirst()
            if (!seen.add(component)) continue
            component.dependencies.forEach {
                when (it) {
                    is ResolvedDependencyResult -> queue.add(it.selected)
                    is UnresolvedDependencyResult -> unresolved.add(it.requested.displayName)
                }
            }
        }
        val found = seen.filter { it.id !is ProjectComponentIdentifier }.map { it.id.displayName } + unresolved
        check(found.isEmpty()) { "Library has runtime dependencies: $found" }
    }
}

tasks.named("check") { dependsOn("verifyNoRuntimeDependencies") }

mavenPublishing {
    coordinates("ai.aola", "chat", version.toString())
    publishToMavenCentral(automaticRelease = true)
    signAllPublications()

    pom {
        name.set("Aola Chat")
        description.set("Aola chat for Android apps")
        url.set("https://github.com/Aola-AI/aola-chat-android")
        inceptionYear.set("2026")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/licenses/MIT")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("aola")
                name.set("Aola")
                url.set("https://github.com/Aola-AI")
            }
        }
        scm {
            url.set("https://github.com/Aola-AI/aola-chat-android")
            connection.set("scm:git:https://github.com/Aola-AI/aola-chat-android.git")
            developerConnection.set("scm:git:ssh://git@github.com/Aola-AI/aola-chat-android.git")
        }
    }
}
