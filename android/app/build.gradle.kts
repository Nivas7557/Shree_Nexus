import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Compute incremental build number (e.g., 5 -> 0.0.5, 57 -> 0.5.7) from -PNEXUS_BUILD_NUMBER, APP_VERSION_CODE, or CI run number
val nexusBuildNumber: Int = (
    project.findProperty("NEXUS_BUILD_NUMBER")?.toString()?.toIntOrNull()
        ?: System.getenv("APP_VERSION_CODE")?.toIntOrNull()
        ?: System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        ?: 6
    ).coerceAtLeast(1)

// Resolve app versionName from CI APP_VERSION_NAME when present, otherwise format from nexusBuildNumber
val nexusVersionName: String =
    System.getenv("APP_VERSION_NAME")?.takeIf { it.isNotBlank() }
        ?: "${nexusBuildNumber / 100}.${(nexusBuildNumber / 10) % 10}.${nexusBuildNumber % 10}"

// Resolve permanent signing keystore from CI private-storage env vars first, then tracked local fallback
data class ResolvedSigning(
    val storeFile: File,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String
)

fun resolvePermanentSigning(): ResolvedSigning {
    val ciKeystorePath = System.getenv("RELEASE_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
    val ciStorePass = System.getenv("RELEASE_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    if (ciKeystorePath != null && ciStorePass != null) {
        val ciFile = file(ciKeystorePath)
        if (ciFile.exists()) {
            val ciAlias = System.getenv("RELEASE_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "shreenexus"
            val ciKeyPass = System.getenv("RELEASE_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: ciStorePass
            return ResolvedSigning(
                storeFile = ciFile,
                storePassword = ciStorePass,
                keyAlias = ciAlias,
                keyPassword = ciKeyPass
            )
        }
    }

    val certTextFile = listOf(
        file("${projectDir}/shreenexus_signing_cert.txt"),
        file("${rootDir}/debug.keystore.base64")
    ).firstOrNull { it.exists() }

    val decodedFile = file("${layout.buildDirectory.get().asFile}/signing/shreenexus-permanent.keystore")
    if (certTextFile != null) {
        val decodedBytes = Base64.getMimeDecoder().decode(certTextFile.readText())
        decodedFile.parentFile.mkdirs()
        if (!decodedFile.exists() || !decodedFile.readBytes().contentEquals(decodedBytes)) {
            decodedFile.writeBytes(decodedBytes)
        }
        return ResolvedSigning(decodedFile, "android", "androiddebugkey", "android")
    }
    val rawKeystore = file("${rootDir}/debug.keystore")
    if (rawKeystore.exists()) {
        return ResolvedSigning(rawKeystore, "android", "androiddebugkey", "android")
    }
    error("Permanent signing cert (RELEASE_KEYSTORE_PATH or app/shreenexus_signing_cert.txt) is missing! Cannot sign build.")
}

val resolvedSigning: ResolvedSigning = resolvePermanentSigning()

android {
    namespace = "tv.shree.nexus"
    compileSdk = 35

    defaultConfig {
        applicationId = "shree.nexustv"
        minSdk = 26
        targetSdk = 35
        versionCode = nexusBuildNumber
        versionName = nexusVersionName
        val nexusGithubRepo = (System.getenv("GITHUB_REPOSITORY") ?: "Nivas7557/Shree_Nexus_New")
            .trim()
            .replace("\"", "")
            .ifBlank { "Nivas7557/Shree_Nexus_New" }
        buildConfigField("String", "DEFAULT_GITHUB_REPO", "\"$nexusGithubRepo\"")
        resourceConfigurations += listOf("en")

        // Keep only ARM ABIs (phones + Android TVs) inside one clean universal APK (no ABI split conflicts)
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    // Single permanent signing certificate used across both debug and release builds for seamless in-place updates
    signingConfigs {
        create("nexusSigning") {
            storeFile = resolvedSigning.storeFile
            storePassword = resolvedSigning.storePassword
            keyAlias = resolvedSigning.keyAlias
            keyPassword = resolvedSigning.keyPassword
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("nexusSigning")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("nexusSigning")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi"
        )
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "META-INF/*.kotlin_module"
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Upgraded Compose BOM (Compose 1.7.8) to resolve Android 14 TV LazyLayoutPinnableItem double-release crash
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")

    // Universal Media3 ExoPlayer + HLS (.m3u8) + DASH (.mpd) + FFmpeg Universal Audio (DD+ 5.1 / AC3 / DTS / TrueHD / FLAC / Opus / ALAC)
    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.0")
    implementation("androidx.media3:media3-ui:1.5.0")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")

    // AndroidX WebKit for WebView DocumentStartScript & local Orbot proxy fallback
    implementation("androidx.webkit:webkit:1.12.1")

    // Official WireGuard Android GoBackend & cryptographic tunnel engine (real VpnService + per-app split tunneling)
    implementation("com.wireguard.android:tunnel:1.0.20260102")

    // Core library desugaring for WireGuard tunnel & dynamic NewPipeExtractor .dex plugins
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.4")
}
