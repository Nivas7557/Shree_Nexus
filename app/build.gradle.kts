import java.util.Base64
import kotlin.math.abs
import kotlin.math.roundToInt

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Resolve monotonic CI versionCode first so gradle.properties floor (NEXUS_BUILD_NUMBER=6) never overrides CI builds
val ciVersionCode: Int? = providers.environmentVariable("APP_VERSION_CODE").orNull?.trim()?.toIntOrNull()
val propBuildNumber: Int? = providers.gradleProperty("NEXUS_BUILD_NUMBER").orNull?.trim()?.toIntOrNull()
val ciRunNumber: Int? = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.trim()?.toIntOrNull()
val nexusBuildNumber: Int = (
    ciVersionCode
        ?: propBuildNumber
        ?: ciRunNumber
        ?: 6
    ).coerceAtLeast(1)

// Resolve app versionName from Gradle property or CI APP_VERSION_NAME when present, otherwise format from nexusBuildNumber
val nexusVersionName: String = (
    providers.gradleProperty("NEXUS_VERSION_NAME").orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: providers.environmentVariable("APP_VERSION_NAME").orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: "${nexusBuildNumber / 100}.${(nexusBuildNumber / 10) % 10}.${nexusBuildNumber % 10}"
    ).removePrefix("v").removePrefix("V")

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

    // Single permanent signing certificate used across release builds; debug uses platform debug.keystore
    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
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
            signingConfig = signingConfigs.getByName("debugConfig")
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
        aidl = false
        renderScript = false
        shaders = false
        viewBinding = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    packaging {
        // Compress native .so libraries (e.g. libffmpegJNI.so) inside the APK (~1.36 MB savings across arm64/armeabi-v7a)
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/*.version",
                "/META-INF/CHANGES",
                "/META-INF/README.md",
                "/META-INF/INDEX.LIST",
                "/META-INF/proguard/*",
                "META-INF/*.kotlin_module",
                "kotlin-tooling-metadata.json",
                "DebugProbesKt.bin"
            )
        }
    }

    sourceSets {
        getByName("main") {
            kotlin.srcDir(layout.buildDirectory.dir("generated/source/shreeDefaults/kotlin"))
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi"
        )
    }
}

val shreeDefaultsConfigFile = rootProject.file("DEFAULT_SETTINGS.txt")
val shreeDefaultsOutDir = layout.buildDirectory.dir("generated/source/shreeDefaults/kotlin")

val generateShreeDefaults by tasks.registering {
    val configFile = shreeDefaultsConfigFile
    val outputDir = shreeDefaultsOutDir.get().asFile
    if (configFile.exists()) {
        inputs.file(configFile)
    }
    outputs.dir(outputDir)
    doLast {
        val parsed = linkedMapOf<String, String>()
        if (configFile.exists()) {
            configFile.readLines().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("-") || line.startsWith("=")) return@forEach
                val eqIdx = line.indexOf('=')
                if (eqIdx > 0) {
                    val key = line.substring(0, eqIdx).trim().lowercase()
                    val rawVal = line.substring(eqIdx + 1)
                        .substringBefore('#')
                        .trim()
                        .removeSurrounding("\"")
                        .trim()
                    if (key.isNotEmpty() && rawVal.isNotEmpty()) {
                        parsed[key] = rawVal
                    }
                }
            }
        }

        fun pick(keyContains: String, fallback: String): String {
            val target = keyContains.lowercase()
            return parsed.entries.firstOrNull { it.key.endsWith(target) || it.key.contains(target) }?.value ?: fallback
        }

        fun mapOnOff(key: String, defaultOn: Boolean): Boolean {
            return when (pick(key, if (defaultOn) "a" else "b").lowercase()) {
                "a", "on", "true", "yes", "1" -> true
                "b", "off", "false", "no", "0" -> false
                else -> defaultOn
            }
        }

        fun mapLiveKey(key: String, fallbackChoice: String): String {
            return when (pick(key, fallbackChoice).lowercase()) {
                "a", "channel_up" -> "channel_up"
                "b", "channel_down" -> "channel_down"
                "c", "play_pause" -> "play_pause"
                "d", "timeshift_back" -> "timeshift_back"
                "e", "timeshift_forward" -> "timeshift_forward"
                "f", "open_guide" -> "open_guide"
                "g", "open_epg" -> "open_epg"
                "h", "show_osd" -> "show_osd"
                "i", "toggle_favorite" -> "toggle_favorite"
                "j", "reload_stream" -> "reload_stream"
                "k", "system_pip" -> "system_pip"
                "l", "none" -> "none"
                else -> mapLiveKey("__fallback__", fallbackChoice)
            }
        }

        fun mapPlayerKey(key: String, fallbackChoice: String): String {
            return when (pick(key, fallbackChoice).lowercase()) {
                "a", "play_pause" -> "play_pause"
                "b", "seek_back" -> "seek_back"
                "c", "seek_forward" -> "seek_forward"
                "d", "show_controls" -> "show_controls"
                "e", "playback_tools" -> "playback_tools"
                "f", "audio_tracks" -> "audio_tracks"
                "g", "subtitles" -> "subtitles"
                "h", "brightness_control" -> "brightness_control"
                "i", "ai_enhance_toggle" -> "ai_enhance_toggle"
                "j", "system_pip" -> "system_pip"
                "k", "mini_popup" -> "mini_popup"
                "l", "none" -> "none"
                else -> mapPlayerKey("__fallback__", fallbackChoice)
            }
        }

        val themeSurfaceStyleId = when (pick("1. appearance -> i) theme", "a").lowercase()) {
            "b", "solid_glass" -> "solid_glass"
            else -> "aurora_gradient"
        }
        val themePresetId = when (pick("1. appearance -> ii) color theme", "a").lowercase()) {
            "b", "northern_aurora" -> "northern_aurora"
            "c", "ocean_glass" -> "ocean_glass"
            "d", "aurora_slate" -> "aurora_slate"
            "e", "twilight_amber" -> "twilight_amber"
            "f", "rose_mist" -> "rose_mist"
            "g", "botanical_jade" -> "botanical_jade"
            "h", "obsidian_platinum" -> "obsidian_platinum"
            else -> "emerald_garden"
        }
        val uiIconStyleId = when (pick("1. appearance -> iii) ui icon style", "a").lowercase()) {
            "b", "smart_focus" -> "smart_focus"
            "c", "normal" -> "normal"
            else -> "colorful"
        }
        val liveTvUiModeId = when (pick("1. appearance -> iv) live tv ui", "a").lowercase()) {
            "b", "glass_curtain" -> "glass_curtain"
            "c", "zen_two_pane" -> "zen_two_pane"
            "d", "classic_split" -> "classic_split"
            else -> "cinema_stage"
        }
        val rawScale = pick("1. appearance -> v) display scaling", "b").lowercase()
        val (displayScalePresetId, customDisplayScale) = when (rawScale) {
            "a", "small", "0.8", "0.80", "0.8x" -> "small" to 0.80f
            "b", "normal", "1", "1.0", "1.00", "1x" -> "normal" to 1.00f
            "c", "large", "1.2", "1.20", "1.2x" -> "large" to 1.20f
            else -> {
                val numeric = rawScale.removeSuffix("x").toFloatOrNull()?.coerceIn(0.70f, 1.30f) ?: 1.00f
                val snapped = ((((numeric - 0.70f) / 0.05f).roundToInt()) * 0.05f + 0.70f).coerceIn(0.70f, 1.30f)
                val preset = when {
                    abs(snapped - 0.80f) < 0.01f -> "small"
                    abs(snapped - 1.00f) < 0.01f -> "normal"
                    abs(snapped - 1.20f) < 0.01f -> "large"
                    else -> "custom"
                }
                preset to snapped
            }
        }

        val tvUiModeId = when (pick("2. tv & navigation -> i) leanback interface mode", "b").lowercase()) {
            "a", "auto" -> "auto"
            "c", "standard" -> "standard"
            else -> "leanback"
        }
        val leanbackAutoCollapseRail = mapOnOff("2. tv & navigation -> ii)", false)
        val leanbackOverscanSafeArea = mapOnOff("2. tv & navigation -> iii)", false)
        val leanbackShowRemoteHints = mapOnOff("2. tv & navigation -> iv)", true)
        val sidebarAnimateLogo = mapOnOff("2. tv & navigation -> v)", false)
        val sidebarRatio = when (pick("2. tv & navigation -> vi) sidebar width ratio", "b").lowercase()) {
            "a", "0.18" -> 0.18f
            "c", "0.25" -> 0.25f
            "d", "0.30", "0.3" -> 0.30f
            else -> 0.21f
        }

        val pipAutoEnterOnHome = mapOnOff("3. remote & pip -> i)", true)
        val videoMiniPopupEnabled = mapOnOff("3. remote & pip -> ii)", false)
        val pipCornerId = when (pick("3. remote & pip -> iii)", "d").lowercase()) {
            "a", "top_start" -> "top_start"
            "b", "top_end" -> "top_end"
            "c", "bottom_start" -> "bottom_start"
            else -> "bottom_end"
        }
        val liveTvPipOnHome = mapOnOff("3. remote & pip -> iv)", false)

        val liveKeyUpId = mapLiveKey("3. remote & pip -> v)", "a")
        val liveKeyDownId = mapLiveKey("3. remote & pip -> vi)", "b")
        val liveKeyLeftId = mapLiveKey("3. remote & pip -> vii)", "f")
        val liveKeyRightId = mapLiveKey("3. remote & pip -> viii)", "h")
        val liveKeyOkId = mapLiveKey("3. remote & pip -> ix)", "h")
        val liveKeyMenuId = mapLiveKey("3. remote & pip -> x)", "g")
        val liveKeyChannelUpId = mapLiveKey("3. remote & pip -> xi)", "a")
        val liveKeyChannelDownId = mapLiveKey("3. remote & pip -> xii)", "b")
        val liveKeyPlayPauseId = mapLiveKey("3. remote & pip -> xiii)", "c")
        val liveKeyRewindId = mapLiveKey("3. remote & pip -> xiv)", "d")
        val liveKeyFastForwardId = mapLiveKey("3. remote & pip -> xv)", "e")

        val playerKeyLeftId = mapPlayerKey("3. remote & pip -> xvi)", "b")
        val playerKeyRightId = mapPlayerKey("3. remote & pip -> xvii)", "c")
        val playerKeyUpId = mapPlayerKey("3. remote & pip -> xviii)", "d")
        val playerKeyDownId = mapPlayerKey("3. remote & pip -> xix)", "d")
        val playerKeyOkId = mapPlayerKey("3. remote & pip -> xx)", "a")
        val playerKeyMenuId = mapPlayerKey("3. remote & pip -> xxi)", "e")
        val playerKeyPlayPauseId = mapPlayerKey("3. remote & pip -> xxii)", "a")
        val playerKeyRewindId = mapPlayerKey("3. remote & pip -> xxiii)", "b")
        val playerKeyFastForwardId = mapPlayerKey("3. remote & pip -> xxiv)", "c")

        val aiEnhanceModeId = when (pick("4. video & ai+ -> i)", "a").lowercase()) {
            "b", "ai_auto" -> "ai_auto"
            "c", "cinema_hdr" -> "cinema_hdr"
            "d", "vivid_oled" -> "vivid_oled"
            "e", "crisp_4k" -> "crisp_4k"
            "f", "night_clarity" -> "night_clarity"
            else -> "off"
        }
        val aiEnhanceEnabled = aiEnhanceModeId != "off"
        val audioEnhanceModeId = when (pick("4. video & ai+ -> ii)", "a").lowercase()) {
            "b", "auto" -> "auto"
            "c", "studio_hifi" -> "studio_hifi"
            "d", "cinema_surround" -> "cinema_surround"
            "e", "voice_clarity" -> "voice_clarity"
            "f", "cinema_bass" -> "cinema_bass"
            "g", "night_loudness" -> "night_loudness"
            else -> "off"
        }
        val dialogueBoostEnabled = audioEnhanceModeId == "voice_clarity"
        val streamQualityCapId = when (pick("4. video & ai+ -> iii)", "a").lowercase()) {
            "b", "1080p" -> "1080p"
            "c", "720p" -> "720p"
            "d", "540p" -> "540p"
            "e", "480p" -> "480p"
            "f", "360p" -> "360p"
            else -> "auto"
        }
        val autoHideSidebarInFullscreen = mapOnOff("4. video & ai+ -> iv)", true)
        val liveTvLoadTimeoutSec = when (pick("4. video & ai+ -> v)", "b").lowercase()) {
            "a", "6", "6s" -> 6
            "b", "10", "10s" -> 10
            "c", "15", "15s" -> 15
            "d", "25", "25s" -> 25
            else -> pick("4. video & ai+ -> v)", "10").removeSuffix("s").toIntOrNull()?.coerceIn(5, 30) ?: 10
        }
        val liveTvMaxAutoRetries = when (pick("4. video & ai+ -> vi)", "c").lowercase()) {
            "a", "0" -> 0
            "b", "1" -> 1
            "c", "2" -> 2
            "d", "3" -> 3
            "e", "5" -> 5
            else -> pick("4. video & ai+ -> vi)", "2").toIntOrNull()?.coerceIn(0, 5) ?: 2
        }
        val liveTvAutoRetryDelaySec = when (pick("4. video & ai+ -> vii)", "b").lowercase()) {
            "a", "1", "1s" -> 1
            "b", "2", "2s" -> 2
            "c", "4", "4s" -> 4
            else -> pick("4. video & ai+ -> vii)", "2").removeSuffix("s").toIntOrNull()?.coerceIn(1, 8) ?: 2
        }

        val youtubeModeId = when (pick("5. yourtube -> i)", "a").lowercase()) {
            "b", "in_app_dex" -> "in_app_dex"
            else -> "smarttube_hybrid"
        }
        val smartTubeChannelId = when (pick("5. yourtube -> ii)", "a").lowercase()) {
            "b", "beta" -> "beta"
            else -> "stable"
        }
        val rawPluginRepo = pick("5. yourtube -> iii)", "default")
            .replace("\"", "")
            .trim()
        val mediaPluginRepo = if (rawPluginRepo.isBlank() || rawPluginRepo.equals("default", ignoreCase = true)) {
            "Nivas7557/Shree_Media_Plugins"
        } else {
            rawPluginRepo
        }

        val searchEngineId = when (pick("6. browser & shield -> i)", "a").lowercase()) {
            "b", "google" -> "google"
            "c", "startpage" -> "startpage"
            "d", "bing" -> "bing"
            else -> "ddg"
        }
        val desktopUserAgent = when (pick("6. browser & shield -> ii)", "a").lowercase()) {
            "b", "mobile", "false" -> false
            else -> true
        }
        val browserMaxTabs = when (pick("6. browser & shield -> iii)", "c").lowercase()) {
            "a", "1" -> 1
            "b", "2" -> 2
            else -> 3
        }
        val cursorSpeed = when (pick("6. browser & shield -> iv)", "b").lowercase()) {
            "a", "gentle", "14" -> 14f
            "c", "fast", "26" -> 26f
            else -> 18f
        }
        val browserAutoCleanCache = mapOnOff("6. browser & shield -> v)", true)
        val browserPauseInactiveTabs = mapOnOff("6. browser & shield -> vi)", true)
        val shieldEnabled = mapOnOff("6. browser & shield -> vii)", true)
        val popupBlockEnabled = mapOnOff("6. browser & shield -> viii)", true)
        val virtualCursorEnabled = mapOnOff("6. browser & shield -> ix)", true)
        val browserNavModeId = when (pick("6. browser & shield -> x)", "a").lowercase()) {
            "b", "dpad_only", "dpad" -> "dpad_only"
            else -> "auto_cursor"
        }

        val transcoderEnabled = mapOnOff("7. beta labs -> i)", false)

        val joinBetaUpdates = mapOnOff("8. updates & sync -> i)", false)
        val autoCheckAppUpdates = mapOnOff("8. updates & sync -> ii)", true)
        val autoSyncContentLists = mapOnOff("8. updates & sync -> iii)", true)
        val contentSyncIntervalHours = when (pick("8. updates & sync -> iv)", "a").lowercase()) {
            "b", "72", "3d" -> 72
            "c", "168", "7d" -> 168
            else -> 24
        }
        val contentSyncWifiOnly = mapOnOff("8. updates & sync -> v)", true)

        val outFile = outputDir.resolve("tv/shree/nexus/model/CompiledSettingDefaults.kt")
        outFile.parentFile.mkdirs()
        outFile.writeText(
            """
            package tv.shree.nexus.model

            /**
             * Auto-generated at compile time from root DEFAULT_SETTINGS.txt.
             * Edit DEFAULT_SETTINGS.txt and rebuild to customize compiled defaults.
             */
            object CompiledSettingDefaults {
                const val themeSurfaceStyleId: String = "$themeSurfaceStyleId"
                const val themePresetId: String = "$themePresetId"
                const val uiIconStyleId: String = "$uiIconStyleId"
                const val liveTvUiModeId: String = "$liveTvUiModeId"
                const val displayScalePresetId: String = "$displayScalePresetId"
                const val customDisplayScale: Float = ${customDisplayScale}f

                const val tvUiModeId: String = "$tvUiModeId"
                const val leanbackAutoCollapseRail: Boolean = $leanbackAutoCollapseRail
                const val leanbackOverscanSafeArea: Boolean = $leanbackOverscanSafeArea
                const val leanbackShowRemoteHints: Boolean = $leanbackShowRemoteHints
                const val sidebarAnimateLogo: Boolean = $sidebarAnimateLogo
                const val sidebarRatio: Float = ${sidebarRatio}f

                const val pipAutoEnterOnHome: Boolean = $pipAutoEnterOnHome
                const val videoMiniPopupEnabled: Boolean = $videoMiniPopupEnabled
                const val pipCornerId: String = "$pipCornerId"
                const val liveTvPipOnHome: Boolean = $liveTvPipOnHome

                const val liveKeyUpId: String = "$liveKeyUpId"
                const val liveKeyDownId: String = "$liveKeyDownId"
                const val liveKeyLeftId: String = "$liveKeyLeftId"
                const val liveKeyRightId: String = "$liveKeyRightId"
                const val liveKeyOkId: String = "$liveKeyOkId"
                const val liveKeyMenuId: String = "$liveKeyMenuId"
                const val liveKeyChannelUpId: String = "$liveKeyChannelUpId"
                const val liveKeyChannelDownId: String = "$liveKeyChannelDownId"
                const val liveKeyPlayPauseId: String = "$liveKeyPlayPauseId"
                const val liveKeyRewindId: String = "$liveKeyRewindId"
                const val liveKeyFastForwardId: String = "$liveKeyFastForwardId"

                const val playerKeyLeftId: String = "$playerKeyLeftId"
                const val playerKeyRightId: String = "$playerKeyRightId"
                const val playerKeyUpId: String = "$playerKeyUpId"
                const val playerKeyDownId: String = "$playerKeyDownId"
                const val playerKeyOkId: String = "$playerKeyOkId"
                const val playerKeyMenuId: String = "$playerKeyMenuId"
                const val playerKeyPlayPauseId: String = "$playerKeyPlayPauseId"
                const val playerKeyRewindId: String = "$playerKeyRewindId"
                const val playerKeyFastForwardId: String = "$playerKeyFastForwardId"

                const val aiEnhanceEnabled: Boolean = $aiEnhanceEnabled
                const val aiEnhanceModeId: String = "$aiEnhanceModeId"
                const val audioEnhanceModeId: String = "$audioEnhanceModeId"
                const val dialogueBoostEnabled: Boolean = $dialogueBoostEnabled
                const val streamQualityCapId: String = "$streamQualityCapId"
                const val autoHideSidebarInFullscreen: Boolean = $autoHideSidebarInFullscreen
                const val liveTvLoadTimeoutSec: Int = $liveTvLoadTimeoutSec
                const val liveTvMaxAutoRetries: Int = $liveTvMaxAutoRetries
                const val liveTvAutoRetryDelaySec: Int = $liveTvAutoRetryDelaySec

                const val youtubeModeId: String = "$youtubeModeId"
                const val smartTubeChannelId: String = "$smartTubeChannelId"
                const val mediaPluginRepo: String = "$mediaPluginRepo"

                const val searchEngineId: String = "$searchEngineId"
                const val desktopUserAgent: Boolean = $desktopUserAgent
                const val browserMaxTabs: Int = $browserMaxTabs
                const val cursorSpeed: Float = ${cursorSpeed}f
                const val browserAutoCleanCache: Boolean = $browserAutoCleanCache
                const val browserPauseInactiveTabs: Boolean = $browserPauseInactiveTabs
                const val shieldEnabled: Boolean = $shieldEnabled
                const val popupBlockEnabled: Boolean = $popupBlockEnabled
                const val virtualCursorEnabled: Boolean = $virtualCursorEnabled
                const val browserNavModeId: String = "$browserNavModeId"

                const val transcoderEnabled: Boolean = $transcoderEnabled

                const val joinBetaUpdates: Boolean = $joinBetaUpdates
                const val autoCheckAppUpdates: Boolean = $autoCheckAppUpdates
                const val autoSyncContentLists: Boolean = $autoSyncContentLists
                const val contentSyncIntervalHours: Int = $contentSyncIntervalHours
                const val contentSyncWifiOnly: Boolean = $contentSyncWifiOnly
            }
            """.trimIndent() + "\n"
        )
    }
}

tasks.named("preBuild") {
    dependsOn(generateShreeDefaults)
}

tasks.matching { it.name.startsWith("ksp") || it.name.startsWith("compile") }.configureEach {
    dependsOn(generateShreeDefaults)
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Upgraded Compose BOM (Compose 1.7.8) to resolve Android 14 TV LazyLayoutPinnableItem double-release crash
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")

    // Room local SQLite persistence + KSP compiler for Live TV & YourTube resume history
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // Universal Media3 ExoPlayer + HLS (.m3u8) + DASH (.mpd) + FFmpeg Universal Audio (DD+ 5.1 / AC3 / DTS / TrueHD / FLAC / Opus / ALAC)
    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.0")
    implementation("androidx.media3:media3-ui:1.5.0")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")

    // AndroidX WebKit for WebView DocumentStartScript & in-app ProxyController privacy routing
    implementation("androidx.webkit:webkit:1.12.1")

    // Core library desugaring for dynamic NewPipeExtractor .dex plugins
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.4")

    // JVM Unit & Robolectric UI testing (emulator-free verification)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation(platform("androidx.compose:compose-bom:2025.02.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
