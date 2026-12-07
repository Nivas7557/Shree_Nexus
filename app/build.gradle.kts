plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val nexusBuildNumber: Int = (
    project.findProperty("NEXUS_BUILD_NUMBER")?.toString()?.toIntOrNull()
        ?: System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        ?: 1
    ).coerceAtLeast(1)

val nexusVersionName: String =
    "${nexusBuildNumber / 100}.${(nexusBuildNumber / 10) % 10}.${nexusBuildNumber % 10}"

val isReleaseTask: Boolean = gradle.startParameter.taskNames.any {
    it.contains("Release", ignoreCase = true)
}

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
    }

    signingConfigs {
        create("nexusSigning") {
            val keystoreFile = file("${rootDir}/debug.keystore")
            storeFile = keystoreFile
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    splits {
        abi {
            isEnable = isReleaseTask
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = true
        }
    }

    buildTypes {
        debug {
            val keystoreFile = file("${rootDir}/debug.keystore")
            if (keystoreFile.exists()) {
                signingConfig = signingConfigs.getByName("nexusSigning")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val keystoreFile = file("${rootDir}/debug.keystore")
            signingConfig = if (keystoreFile.exists()) {
                signingConfigs.getByName("nexusSigning")
            } else {
                signingConfigs.getByName("debug")
            }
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
