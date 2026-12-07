import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Compute incremental build number (e.g., 5 -> 0.0.5, 57 -> 0.5.7) from -PNEXUS_BUILD_NUMBER or CI run number
val nexusBuildNumber: Int = (
    project.findProperty("NEXUS_BUILD_NUMBER")?.toString()?.toIntOrNull()
        ?: System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        ?: 6
    ).coerceAtLeast(1)

val nexusVersionName: String =
    "${nexusBuildNumber / 100}.${(nexusBuildNumber / 10) % 10}.${nexusBuildNumber % 10}"

// Resolve permanent signing keystore deterministically from tracked app/shreenexus_signing_cert.txt
fun resolvePermanentKeystore(): File {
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
        return decodedFile
    }
    val rawKeystore = file("${rootDir}/debug.keystore")
    if (rawKeystore.exists()) return rawKeystore
    error("Permanent signing cert (app/shreenexus_signing_cert.txt) is missing! Cannot sign incremental update.")
}

val permanentKeystoreFile: File = resolvePermanentKeystore()

android {
    namespace = "tv.shree.nexus"
    compileSdk = 35

    defaultConfig {
        applicationId = "tv.shree.nexus"
        minSdk = 26
        targetSdk = 35
        versionCode = nexusBuildNumber
        versionName = nexusVersionName
        resourceConfigurations += listOf("en")

        // Keep only ARM ABIs (phones + Android TVs) inside one clean universal APK (no ABI split conflicts)
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    // Single permanent signing certificate used across both debug and release builds for seamless in-place updates
    signingConfigs {
        create("nexusSigning") {
            storeFile = permanentKeystoreFile
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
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
    }

    kotlinOptions {
        jvmTarget = "17"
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
    implementation(platform("androidx.compose:compose-bom:2024.11.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")

    // Lightweight Media3 ExoPlayer + HLS (.m3u8) + DASH (.mpd)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
}
