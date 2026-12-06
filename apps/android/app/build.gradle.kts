import java.net.URI
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val generatedSpecAssetsDir = layout.buildDirectory.dir("generated/specAssets")

val syncSpecPrompts = tasks.register<Copy>("syncSpecPrompts") {
    description = "Copies packages/spec/presets/prompts.json (SSOT) into generated Android assets."
    from(rootProject.layout.projectDirectory.file("../../packages/spec/presets/prompts.json"))
    into(generatedSpecAssetsDir.map { it.dir("spec") })
}

val sherpaOnnxAarFile = layout.projectDirectory.file("libs/sherpa-onnx-static-link-onnxruntime-2.0.3.aar").asFile
val ensureSherpaOnnxAar = tasks.register("ensureSherpaOnnxAar") {
    description = "Downloads prebuilt sherpa-onnx Android AAR into app/libs if missing."
    outputs.file(sherpaOnnxAarFile)
    doLast {
        if (!sherpaOnnxAarFile.exists() || sherpaOnnxAarFile.length() == 0L) {
            sherpaOnnxAarFile.parentFile.mkdirs()
            val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-static-link-onnxruntime-2.0.3.aar"
            URI(url).toURL().openStream().use { input ->
                sherpaOnnxAarFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }
}

val gitSha: String = providers.exec {
    commandLine("git", "rev-parse", "--short", "HEAD")
}.standardOutput.asText.map { it.trim().ifEmpty { "dev" } }.orElse("dev").get()

val gitRepoSlug: String = providers.exec {
    commandLine("git", "remote", "get-url", "origin")
    isIgnoreExitValue = true
}.standardOutput.asText.map { raw ->
    val trimmed = raw.trim().removeSuffix(".git")
    Regex("github\\.com[:/]([^/]+/[^/]+)$").find(trimmed)?.groupValues?.get(1).orEmpty()
}.orElse("").get()

android {
    namespace = "dev.yorozuya.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.yorozuya.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 32
        versionName = "0.1.31"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
        buildConfigField("String", "REPO_SLUG", "\"$gitRepoSlug\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(generatedSpecAssetsDir)
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

tasks.named("preBuild") {
    dependsOn(syncSpecPrompts, ensureSherpaOnnxAar)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.window)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.exifinterface)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)
    implementation(libs.commons.compress)
    implementation(libs.mlkit.text.recognition.japanese)
    implementation(libs.mlkit.translate)
    implementation(files("libs/sherpa-onnx-static-link-onnxruntime-2.0.3.aar"))

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.junit)
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
