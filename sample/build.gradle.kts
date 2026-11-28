import com.android.build.api.artifact.SingleArtifact
import java.io.ByteArrayOutputStream
import java.io.File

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

    buildTypes {
        // For CI only: a release build that R8 shrinks with nothing but the library's own consumer
        // rules. Naming a rules file of its own (with no rules) keeps AGP from adding its default
        // proguard-android-optimize.txt, which keeps every annotation and would hide a missing
        // library rule. It proves that an app which shrinks its build needs no rule of its own for
        // the chat: see verifyMinifiedBridge.
        create("minified") {
            initWith(getByName("release"))
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles("minified-rules.pro")
            matchingFallbacks += listOf("release")
        }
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

/**
 * WebView shows the page only methods that carry the runtime annotation `@JavascriptInterface`,
 * and R8 drops annotations unless a rule keeps them. Reads the minified sample's dex with the
 * SDK's dexdump and fails unless the card bridge's `postMessage` kept its name and that annotation.
 */
abstract class VerifyMinifiedBridge : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    @get:Internal
    abstract val sdkDirectory: DirectoryProperty

    @get:Input
    abstract val buildToolsVersion: Property<String>

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun verify() {
        val apks = apkDirectory.get().asFile.listFiles { f -> f.name.endsWith(".apk") }.orEmpty()
        check(apks.isNotEmpty()) { "No APK in ${apkDirectory.get().asFile}" }
        val dexdump = dexdump()
        for (apk in apks) {
            val out = ByteArrayOutputStream()
            exec.exec {
                commandLine(dexdump.absolutePath, "-a", apk.absolutePath)
                standardOutput = out
            }
            var method: String? = null
            var named = false
            var annotated = false
            for (line in out.toString("UTF-8").lineSequence()) {
                val start = Regex("^Annotations on method #\\d+ '([^']*)'").find(line)
                if (start != null) {
                    method = start.groupValues[1]
                    named = named || method == "postMessage"
                } else if (line.startsWith("Annotations on") || line.startsWith("Class #")) {
                    method = null
                } else if (method == "postMessage" &&
                    line.contains("VISIBILITY_RUNTIME Landroid/webkit/JavascriptInterface;")
                ) {
                    annotated = true
                }
            }
            check(annotated) {
                "${apk.name}: in the R8-shrunk sample the card bridge's postMessage " +
                    (if (named) "has lost" else "has no annotations, not even") +
                    " its @JavascriptInterface annotation, so WebView would hide it from the chat page. " +
                    "chat/consumer-rules.pro must keep it (-keepattributes RuntimeVisibleAnnotations)."
            }
            logger.lifecycle("${apk.name}: postMessage keeps its name and its @JavascriptInterface annotation")
        }
    }

    private fun dexdump(): File {
        val buildTools = sdkDirectory.get().asFile.resolve("build-tools")
        val preferred = buildTools.resolve("${buildToolsVersion.get()}/dexdump")
        if (preferred.canExecute()) return preferred
        // Any installed version reads the dex that R8 writes for minSdk 24.
        return buildTools.listFiles().orEmpty()
            .map { it.resolve("dexdump") }
            .filter { it.canExecute() }
            .maxByOrNull { it.parentFile.name }
            ?: error("No dexdump in $buildTools: install the Android SDK Build-Tools")
    }
}

androidComponents {
    onVariants(selector().withBuildType("minified")) { variant ->
        tasks.register<VerifyMinifiedBridge>("verifyMinifiedBridge") {
            group = "verification"
            description = "Checks that the card bridge survives R8 with only the library's consumer rules."
            apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            sdkDirectory.set(androidComponents.sdkComponents.sdkDirectory)
            buildToolsVersion.set(android.buildToolsVersion)
        }
    }
}
