import java.io.FileInputStream
import java.net.URI
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.roborazzi)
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
}.orElse("").get().ifBlank { "yusixian/yorozuya" }

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        FileInputStream(file).use { load(it) }
    }
}

val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) {
        FileInputStream(file).use { load(it) }
    }
}

val cloudBaseUrl: String = (
    System.getenv("YOROZUYA_CLOUD_BASE_URL")
        ?: localProps.getProperty("yorozuya.cloudBaseUrl")
        ?: ""
    ).trim().trimEnd('/')

val releaseStoreFilePath: String = (
    System.getenv("YOROZUYA_KEYSTORE_PATH")
        ?: keystoreProps.getProperty("storeFile")
        ?: ""
    ).trim()
val releaseStorePassword: String = (
    System.getenv("YOROZUYA_KEYSTORE_PASSWORD")
        ?: keystoreProps.getProperty("storePassword")
        ?: ""
    ).trim()
val releaseKeyAlias: String = (
    System.getenv("YOROZUYA_KEY_ALIAS")
        ?: keystoreProps.getProperty("keyAlias")
        ?: ""
    ).trim()
val releaseKeyPassword: String = (
    System.getenv("YOROZUYA_KEY_PASSWORD")
        ?: keystoreProps.getProperty("keyPassword")
        ?: ""
    ).trim()
val hasReleaseSigning = releaseStoreFilePath.isNotEmpty() &&
    releaseStorePassword.isNotEmpty() &&
    releaseKeyAlias.isNotEmpty() &&
    releaseKeyPassword.isNotEmpty()

android {
    namespace = "dev.yorozuya.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.yorozuya.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 72
        versionName = "0.1.71"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
        buildConfigField("String", "REPO_SLUG", "\"$gitRepoSlug\"")
        buildConfigField("String", "CLOUD_BASE_URL", "\"$cloudBaseUrl\"")

        resourceConfigurations += listOf("zh", "zh-rCN", "ja", "en")

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    packaging {
        jniLibs {
            // minSdk 26 默认以 STORED 未压缩方式打包 .so；开启压缩打包可显著降低 APK 体积，安装时系统自动解压
            useLegacyPackaging = true
            // 仅打包 arm64-v8a 与 x86_64，排除未启用 ABI 避免与 sherpa-onnx x86 内置 libonnxruntime.so 冲突
            excludes += setOf("lib/x86/**", "lib/armeabi-v7a/**")
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/*.version",
                "META-INF/CHANGES",
                "META-INF/README.md",
                "META-INF/DEPENDENCIES",
                "META-INF/NOTICE*",
                "META-INF/LICENSE*",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
                "kotlin/**/*.kotlin_builtins",
            )
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFilePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperties["robolectric.pixelCopyRenderMode"] = "hardware"
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
        lintConfig = file("lint.xml")
        textReport = true
        htmlReport = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

roborazzi {
    outputDir.set(file("src/test/snapshots/images"))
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
    implementation(libs.androidx.material.icons.core)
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
    implementation(libs.onnxruntime.android)
    implementation(files("libs/sherpa-onnx-static-link-onnxruntime-2.0.3.aar"))
    lintChecks(libs.compose.lint.checks)

    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    androidTestImplementation(libs.junit)
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
