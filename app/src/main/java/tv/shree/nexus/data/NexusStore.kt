package tv.shree.nexus.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.AudioEnhanceMode
import tv.shree.nexus.model.AppUiStyleMode
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.BrowserHistoryItem
import tv.shree.nexus.model.BrowserNavMode
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.BrowserVpnMode
import tv.shree.nexus.model.CompiledSettingDefaults
import tv.shree.nexus.model.CrystalQualityMode
import tv.shree.nexus.model.DecoderPriority
import tv.shree.nexus.model.DownloadValidity
import tv.shree.nexus.model.DownloadedStreamRecord
import tv.shree.nexus.model.IptvPlaylistSource
import tv.shree.nexus.model.IptvSourceType
import tv.shree.nexus.model.LiveTvAspectPreset
import tv.shree.nexus.model.LiveTvBufferProfile
import tv.shree.nexus.model.LiveTvChannel
import tv.shree.nexus.model.LiveTvRemoteAction
import tv.shree.nexus.model.LiveTvStartupMode
import tv.shree.nexus.model.LiveTvUiMode
import tv.shree.nexus.model.LiveTvUserAgentPreset
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.PipCorner
import tv.shree.nexus.model.PlayerRemoteAction
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.SearchEnginePreset
import tv.shree.nexus.model.StreamQualityCap
import tv.shree.nexus.model.ThemeSurfaceStyle
import tv.shree.nexus.model.ThemeVibranceMode
import tv.shree.nexus.model.TvUiMode
import tv.shree.nexus.model.UiIconStyle
import tv.shree.nexus.model.VideoSubSection
import tv.shree.nexus.model.VpnSortOption
import tv.shree.nexus.model.WatchHistoryItem
import java.io.File
import java.util.concurrent.Executors

/**
 * Lightweight zero-dependency persistence layer (SharedPreferences + org.json + app cacheDir).
 * Everything user-facing is dynamic and persisted across sessions with zero APK bloat.
 * All JSON serialization and mutation writes are funneled through a single-thread FIFO IO executor
 * so video playback frames and TV D-Pad animations never stall on Main Thread disk/JSON work.
 */
class NexusStore(context: Context) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("shree_nexus_prefs_v2", Context.MODE_PRIVATE)

    companion object {
        // Shared single-thread FIFO writer across all NexusStore instances so helper callers never spawn extra IO threads
        private val writeLock = Any()
        private val cacheLock = Any()
        private val ioWriter = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "NexusStore-IO").apply { isDaemon = true }
        }

        @Volatile private var cachedPrefsRef: SharedPreferences? = null
        @Volatile private var cachedSettings: NexusSettingsState? = null
        @Volatile private var cachedBlockedSelectorsByHost: Map<String, Set<String>>? = null
        @Volatile private var cachedPausedShieldHosts: Set<String>? = null
        @Volatile private var cachedBookmarks: List<BrowserBookmark>? = null
        @Volatile private var cachedBrowserHistory: List<BrowserHistoryItem>? = null
        @Volatile private var cachedSavedStreams: List<SavedStream>? = null
        @Volatile private var cachedWatchHistory: List<WatchHistoryItem>? = null
        @Volatile private var cachedDownloadedStreams: List<DownloadedStreamRecord>? = null
        @Volatile private var cachedIptvSources: List<IptvPlaylistSource>? = null
        @Volatile private var cachedLiveTvFavorites: Set<String>? = null
        @Volatile private var cachedRecentLiveChannels: List<String>? = null
        @Volatile private var cachedYouTubeChannels: List<tv.shree.nexus.model.YourTubeChannelPin>? = null
        @Volatile private var cachedYourTubeSearches: List<String>? = null
        @Volatile private var cachedYourTubeWatches: List<tv.shree.nexus.model.YourTubeVideoItem>? = null
        @Volatile private var cachedTotalBlockedCount: Int? = null
        @Volatile private var cachedTotalStreamsCaptured: Int? = null
        @Volatile private var cachedLastVideoSubSection: VideoSubSection? = null

        private fun ensureCacheForPrefs(prefs: SharedPreferences) {
            if (cachedPrefsRef !== prefs) {
                synchronized(cacheLock) {
                    if (cachedPrefsRef !== prefs) {
                        cachedPrefsRef = prefs
                        cachedSettings = null
                        cachedBlockedSelectorsByHost = null
                        cachedPausedShieldHosts = null
                        cachedBookmarks = null
                        cachedBrowserHistory = null
                        cachedSavedStreams = null
                        cachedWatchHistory = null
                        cachedDownloadedStreams = null
                        cachedIptvSources = null
                        cachedLiveTvFavorites = null
                        cachedRecentLiveChannels = null
                        cachedYouTubeChannels = null
                        cachedYourTubeSearches = null
                        cachedYourTubeWatches = null
                        cachedTotalBlockedCount = null
                        cachedTotalStreamsCaptured = null
                        cachedLastVideoSubSection = null
                    }
                }
            }
        }
    }

    init {
        ensureCacheForPrefs(prefs)
    }

    // Queue a persistence block onto the shared serialized background writer without blocking the caller thread
    private fun enqueueWrite(block: () -> Unit) {
        ioWriter.execute {
            synchronized(writeLock) {
                runCatching { block() }
            }
        }
    }

    internal fun flushPendingWritesForTest() {
        ioWriter.submit {}.get()
    }

    // Load all user preferences (layout, theme, shield, AI+ enhance, UA mode, and ExoPlayer tuning) with safe defaults
    fun loadSettings(): NexusSettingsState {
        ensureCacheForPrefs(prefs)
        cachedSettings?.let { return it }
        // One-time safe migration: ensure ShreeVPN defaults to OFF on existing installs (users can enable manually in Settings > ShreeVPN)
        val needsVpnReset = !prefs.getBoolean("browser_vpn_v4_default_off", false)
        val needsAiOffMigration = !prefs.getBoolean("ai_enhance_default_off_v3", false)
        val needsDecoderAutoMigration = !prefs.getBoolean("decoder_auto_default_v1", false)
        val needsAudioNormOffMigration = !prefs.getBoolean("audio_norm_default_off_v1", false)
        val needsPlayerDownMigration = !prefs.getBoolean("migrated_player_down_controls_v1", false)
        val rawPlayerDown = prefs.getString("player_key_down", CompiledSettingDefaults.playerKeyDownId)
            ?: CompiledSettingDefaults.playerKeyDownId
        val resolvedPlayerDown = if (needsPlayerDownMigration && rawPlayerDown == "playback_tools") {
            "show_controls"
        } else {
            rawPlayerDown
        }
        val prevAiMode = prefs.getString("ai_enhance_mode", null)
        val resetAiToOff = needsAiOffMigration && (prevAiMode == null || prevAiMode == AiEnhanceMode.AI_AUTO.id)
        if (needsVpnReset || needsAiOffMigration || needsDecoderAutoMigration || needsAudioNormOffMigration || needsPlayerDownMigration) {
            enqueueWrite {
                val editor = prefs.edit()
                if (needsVpnReset) {
                    editor.putBoolean("browser_vpn_enabled", false)
                        .putBoolean("browser_vpn_auto_bookmarks", false)
                        .putBoolean("browser_vpn_v4_default_off", true)
                }
                if (needsAiOffMigration) {
                    editor.putBoolean("ai_enhance_default_off_v3", true)
                    if (resetAiToOff) {
                        editor.putBoolean("ai_enhance_enabled", CompiledSettingDefaults.aiEnhanceEnabled)
                            .putString("ai_enhance_mode", CompiledSettingDefaults.aiEnhanceModeId)
                    }
                }
                if (needsDecoderAutoMigration) {
                    editor.putBoolean("decoder_auto_default_v1", true)
                    if (prefs.getString("player_decoder_priority", null) == DecoderPriority.HW_FIRST.id) {
                        editor.putString("player_decoder_priority", DecoderPriority.AUTO.id)
                    }
                    if (prefs.getString("livetv_decoder_priority", null) == DecoderPriority.HW_FIRST.id) {
                        editor.putString("livetv_decoder_priority", DecoderPriority.AUTO.id)
                    }
                }
                if (needsAudioNormOffMigration) {
                    editor.putBoolean("audio_norm_default_off_v1", true)
                        .putBoolean("audio_loudness_norm", false)
                }
                if (needsPlayerDownMigration) {
                    editor.putString("player_key_down", resolvedPlayerDown)
                        .putBoolean("migrated_player_down_controls_v1", true)
                }
                editor.apply()
            }
        }
        val savedDialogueBoost = prefs.getBoolean("dialogue_boost_enabled", CompiledSettingDefaults.dialogueBoostEnabled)
        val savedAudioEnhanceMode = prefs.getString("audio_enhance_mode", null)
            ?: if (savedDialogueBoost) AudioEnhanceMode.VOICE_CLARITY.id else CompiledSettingDefaults.audioEnhanceModeId
        val resolvedPluginRepo = prefs.getString("media_plugin_repo", CompiledSettingDefaults.mediaPluginRepo)
            ?.trim()
            ?.ifBlank { CompiledSettingDefaults.mediaPluginRepo }
            ?: CompiledSettingDefaults.mediaPluginRepo
        val resolvedVirtualCursor = prefs.getBoolean("virtual_cursor", CompiledSettingDefaults.virtualCursorEnabled)
        val resolvedBrowserNavMode = prefs.getString("browser_nav_mode", null)
            ?: if (prefs.contains("virtual_cursor") && !resolvedVirtualCursor) {
                BrowserNavMode.DPAD_ONLY.id
            } else {
                CompiledSettingDefaults.browserNavModeId
            }
        return NexusSettingsState(
            sidebarRatio = prefs.getFloat("sidebar_ratio", CompiledSettingDefaults.sidebarRatio).coerceIn(0.18f, 0.30f),
            autoHideSidebarInFullscreen = prefs.getBoolean("auto_hide_sidebar", CompiledSettingDefaults.autoHideSidebarInFullscreen),
            themePresetId = prefs.getString("theme_preset", CompiledSettingDefaults.themePresetId)
                ?: CompiledSettingDefaults.themePresetId,
            themeSurfaceStyleId = prefs.getString("theme_surface_style", CompiledSettingDefaults.themeSurfaceStyleId)
                ?: CompiledSettingDefaults.themeSurfaceStyleId,
            themeVibranceModeId = prefs.getString("theme_vibrance_mode", ThemeVibranceMode.BALANCED.id)
                ?: ThemeVibranceMode.BALANCED.id,
            crystalQualityModeId = prefs.getString("crystal_quality_mode", CrystalQualityMode.AUTO.id)
                ?: CrystalQualityMode.AUTO.id,
            appUiStyleModeId = prefs.getString("app_ui_style_mode", AppUiStyleMode.OPEN_CANVAS.id)
                ?: AppUiStyleMode.OPEN_CANVAS.id,
            showLivePlayerStats = prefs.getBoolean("show_live_player_stats", false),
            oledBlackMode = prefs.getBoolean("oled_black_mode", false),
            dynamicAmbientTint = prefs.getBoolean("dynamic_ambient_tint", true),
            searchEngineId = prefs.getString("search_engine", CompiledSettingDefaults.searchEngineId)
                ?: CompiledSettingDefaults.searchEngineId,
            shieldEnabled = prefs.getBoolean("shield_enabled", CompiledSettingDefaults.shieldEnabled),
            aggressiveAdBlock = prefs.getBoolean("aggressive_ad_block", false),
            popupBlockEnabled = prefs.getBoolean("popup_block", CompiledSettingDefaults.popupBlockEnabled),
            elementBlockMode = prefs.getBoolean("element_block", false),
            virtualCursorEnabled = resolvedVirtualCursor,
            browserNavModeId = resolvedBrowserNavMode,
            cursorSpeed = prefs.getFloat("cursor_speed", CompiledSettingDefaults.cursorSpeed).coerceIn(10f, 32f),
            aiEnhanceEnabled = if (resetAiToOff) {
                CompiledSettingDefaults.aiEnhanceEnabled
            } else {
                prefs.getBoolean("ai_enhance_enabled", CompiledSettingDefaults.aiEnhanceEnabled)
            },
            aiEnhanceModeId = if (resetAiToOff) {
                CompiledSettingDefaults.aiEnhanceModeId
            } else {
                prefs.getString("ai_enhance_mode", CompiledSettingDefaults.aiEnhanceModeId)
                    ?: CompiledSettingDefaults.aiEnhanceModeId
            },
            aiEnhanceStrength = prefs.getFloat("ai_enhance_strength", 1.0f).coerceIn(0.55f, 1.25f),
            dialogueBoostEnabled = savedDialogueBoost,
            audioEnhanceModeId = savedAudioEnhanceMode,
            audioBoostDb = prefs.getInt("audio_boost_db", 0).coerceIn(0, 6),
            streamQualityCapId = prefs.getString("stream_quality_cap", CompiledSettingDefaults.streamQualityCapId)
                ?: CompiledSettingDefaults.streamQualityCapId,
            desktopUserAgent = prefs.getBoolean("desktop_user_agent", CompiledSettingDefaults.desktopUserAgent),
            minBufferSec = prefs.getInt("player_min_buffer_sec", 5).coerceIn(2, 120),
            maxBufferSec = prefs.getInt("player_max_buffer_sec", 60).coerceIn(15, 300),
            startBufferMs = prefs.getInt("player_start_buffer_ms", 1200).coerceIn(500, 10_000),
            rebufferMs = prefs.getInt("player_rebuffer_ms", 2200).coerceIn(1000, 15_000),
            bufferSizeMb = prefs.getInt("player_buffer_size_mb", 0).coerceIn(0, 512),
            seekStepSec = prefs.getInt("player_seek_step_sec", 10).coerceIn(5, 60),
            decoderPriorityId = if (needsDecoderAutoMigration && prefs.getString("player_decoder_priority", null) == DecoderPriority.HW_FIRST.id) {
                DecoderPriority.AUTO.id
            } else {
                prefs.getString("player_decoder_priority", DecoderPriority.AUTO.id)
                    ?: DecoderPriority.AUTO.id
            },
            subtitleScale = prefs.getFloat("player_subtitle_scale", 1.05f).coerceIn(0.75f, 1.8f),
            autoResumeEnabled = prefs.getBoolean("player_auto_resume", true),
            fullscreenBrightness = prefs.getFloat("player_fullscreen_brightness", -1f),
            liveTvBufferProfileId = prefs.getString("livetv_buffer_profile", LiveTvBufferProfile.BALANCED.id)
                ?: LiveTvBufferProfile.BALANCED.id,
            liveTvAspectPresetId = prefs.getString("livetv_aspect_preset", LiveTvAspectPreset.FIT.id)
                ?: LiveTvAspectPreset.FIT.id,
            liveTvDecoderPriorityId = if (needsDecoderAutoMigration && prefs.getString("livetv_decoder_priority", null) == DecoderPriority.HW_FIRST.id) {
                DecoderPriority.AUTO.id
            } else {
                prefs.getString("livetv_decoder_priority", DecoderPriority.AUTO.id)
                    ?: DecoderPriority.AUTO.id
            },
            liveTvUserAgentId = prefs.getString("livetv_user_agent", LiveTvUserAgentPreset.CHROME_DESKTOP.id)
                ?: LiveTvUserAgentPreset.CHROME_DESKTOP.id,
            liveTvStartupModeId = prefs.getString("livetv_startup_mode", LiveTvStartupMode.MANUAL.id)
                ?: LiveTvStartupMode.MANUAL.id,
            liveTvTimeshiftMinutes = prefs.getInt("livetv_timeshift_minutes", 10).coerceIn(0, 20),
            liveTvDirectFullscreenOnSelect = prefs.getBoolean("livetv_direct_fullscreen", false),
            liveTvAutoReconnect = prefs.getBoolean("livetv_auto_reconnect", true),
            liveTvAutoSkipDead = prefs.getBoolean("livetv_auto_skip_dead", true),
            audioLoudnessNormEnabled = if (needsAudioNormOffMigration) false else prefs.getBoolean("audio_loudness_norm", false),
            liveTvLoadTimeoutSec = prefs.getInt("livetv_load_timeout_sec", CompiledSettingDefaults.liveTvLoadTimeoutSec).coerceIn(5, 30),
            liveTvMaxAutoRetries = prefs.getInt("livetv_max_auto_retries", CompiledSettingDefaults.liveTvMaxAutoRetries).coerceIn(0, 5),
            liveTvAutoRetryDelaySec = prefs.getInt("livetv_auto_retry_delay_sec", CompiledSettingDefaults.liveTvAutoRetryDelaySec).coerceIn(1, 8),
            liveTvAutoPlayLast = prefs.getBoolean("livetv_auto_play_last", false),
            liveTvMiniPreviewEnabled = prefs.getBoolean("livetv_mini_preview", true),
            liveTvOsdTimeoutSec = prefs.getInt("livetv_osd_timeout_sec", 5).coerceIn(3, 15),
            liveTvShowChannelNumbers = prefs.getBoolean("livetv_show_ch_numbers", true),
            liveTvLastSourceId = prefs.getString("livetv_last_source_id", "") ?: "",
            liveTvLastChannelUrl = prefs.getString("livetv_last_channel_url", "") ?: "",
            liveTvLastChannelName = prefs.getString("livetv_last_channel_name", "") ?: "",
            liveTvLastCategory = prefs.getString("livetv_last_category", "All") ?: "All",
            transcoderEnabled = prefs.getBoolean("exp_transcoder_enabled", CompiledSettingDefaults.transcoderEnabled),
            transcoderServerUrl = prefs.getString("exp_transcoder_url", "") ?: "",
            transcoderAccessToken = prefs.getString("exp_transcoder_token", "") ?: "",
            browserVpnEnabled = if (needsVpnReset) false else prefs.getBoolean("browser_vpn_enabled", false),
            browserVpnModeId = prefs.getString("browser_vpn_mode", BrowserVpnMode.AUTO_COUNTRY.id)
                ?: BrowserVpnMode.AUTO_COUNTRY.id,
            browserVpnCountryCode = prefs.getString("browser_vpn_country", "AUTO") ?: "AUTO",
            browserVpnProxyHost = prefs.getString("browser_vpn_proxy_host", "127.0.0.1") ?: "127.0.0.1",
            browserVpnProxyPort = prefs.getInt("browser_vpn_proxy_port", 8118).coerceIn(1, 65535),
            browserVpnAutoBookmarks = if (needsVpnReset) false else prefs.getBoolean("browser_vpn_auto_bookmarks", false),
            browserVpnBlockWebRtc = prefs.getBoolean("browser_vpn_block_webrtc", true),
            tvUiModeId = prefs.getString("tv_ui_mode", CompiledSettingDefaults.tvUiModeId)
                ?: CompiledSettingDefaults.tvUiModeId,
            displayScalePresetId = prefs.getString("display_scale_preset", CompiledSettingDefaults.displayScalePresetId)
                ?: CompiledSettingDefaults.displayScalePresetId,
            customDisplayScale = tv.shree.nexus.model.quantizeDisplayScale(
                prefs.getFloat("custom_display_scale", CompiledSettingDefaults.customDisplayScale)
            ),
            leanbackAutoCollapseRail = prefs.getBoolean("leanback_auto_collapse_rail_v2", CompiledSettingDefaults.leanbackAutoCollapseRail),
            leanbackOverscanSafeArea = prefs.getBoolean("leanback_overscan_safe_area", CompiledSettingDefaults.leanbackOverscanSafeArea),
            leanbackShowRemoteHints = prefs.getBoolean("leanback_show_remote_hints", CompiledSettingDefaults.leanbackShowRemoteHints),
            uiIconStyleId = prefs.getString("ui_icon_style", CompiledSettingDefaults.uiIconStyleId)
                ?: CompiledSettingDefaults.uiIconStyleId,
            liveTvUiModeId = prefs.getString("livetv_ui_mode", CompiledSettingDefaults.liveTvUiModeId)
                ?: CompiledSettingDefaults.liveTvUiModeId,
            browserMaxTabs = prefs.getInt("browser_max_tabs", CompiledSettingDefaults.browserMaxTabs).coerceIn(1, 3),
            browserAutoCleanCache = prefs.getBoolean("browser_auto_clean_cache", CompiledSettingDefaults.browserAutoCleanCache),
            browserPauseInactiveTabs = prefs.getBoolean("browser_pause_inactive_tabs", CompiledSettingDefaults.browserPauseInactiveTabs),
            sidebarAnimateLogo = prefs.getBoolean("sidebar_animate_logo", CompiledSettingDefaults.sidebarAnimateLogo),
            githubReleaseRepo = prefs.getString("updater_github_repo", null)
                ?.trim()
                ?.takeIf {
                    it.isNotBlank() &&
                        !it.equals("Nivas7557/ShreeNexus", ignoreCase = true) &&
                        !it.equals("Nivas7557/Shree_Nexus", ignoreCase = true) &&
                        !it.equals("Nivas7557/Shree_Nexus_New", ignoreCase = true)
                }
                ?: tv.shree.nexus.BuildConfig.DEFAULT_GITHUB_REPO,
            joinBetaUpdates = prefs.getBoolean("updater_join_beta", CompiledSettingDefaults.joinBetaUpdates),
            autoCheckAppUpdates = prefs.getBoolean("updater_auto_check_apk", CompiledSettingDefaults.autoCheckAppUpdates),
            skippedUpdateTag = prefs.getString("updater_skipped_tag", "") ?: "",
            autoSyncContentLists = prefs.getBoolean("updater_auto_sync_content", CompiledSettingDefaults.autoSyncContentLists),
            contentSyncIntervalHours = prefs.getInt("updater_sync_interval_hours", CompiledSettingDefaults.contentSyncIntervalHours).coerceIn(24, 168),
            contentSyncWifiOnly = prefs.getBoolean("updater_sync_wifi_only", CompiledSettingDefaults.contentSyncWifiOnly),
            youtubeModeId = prefs.getString("youtube_mode_id", CompiledSettingDefaults.youtubeModeId)
                ?: CompiledSettingDefaults.youtubeModeId,
            smartTubeChannelId = prefs.getString("smarttube_channel_id", CompiledSettingDefaults.smartTubeChannelId)
                ?: CompiledSettingDefaults.smartTubeChannelId,
            mediaPluginRepo = resolvedPluginRepo,
            savedPluginRepos = parseSavedPluginRepos(
                raw = prefs.getString("saved_media_plugin_repos", null),
                activeRepo = resolvedPluginRepo
            ),
            pipAutoEnterOnHome = prefs.getBoolean("pip_auto_enter_on_home", CompiledSettingDefaults.pipAutoEnterOnHome),
            videoMiniPopupEnabled = prefs.getBoolean("video_mini_popup_enabled", CompiledSettingDefaults.videoMiniPopupEnabled),
            pipCornerId = prefs.getString("pip_corner_id", CompiledSettingDefaults.pipCornerId)
                ?: CompiledSettingDefaults.pipCornerId,
            liveTvPipOnHome = prefs.getBoolean("livetv_pip_on_home", CompiledSettingDefaults.liveTvPipOnHome),
            browserVpnSortId = prefs.getString("browser_vpn_sort_id", VpnSortOption.PING_ASC.id)
                ?: VpnSortOption.PING_ASC.id,
            browserVpnAutoPingOnOpen = prefs.getBoolean("browser_vpn_auto_ping_on_open", true),
            liveKeyUpId = prefs.getString("live_key_up", CompiledSettingDefaults.liveKeyUpId)
                ?: CompiledSettingDefaults.liveKeyUpId,
            liveKeyDownId = prefs.getString("live_key_down", CompiledSettingDefaults.liveKeyDownId)
                ?: CompiledSettingDefaults.liveKeyDownId,
            liveKeyLeftId = prefs.getString("live_key_left", CompiledSettingDefaults.liveKeyLeftId)
                ?: CompiledSettingDefaults.liveKeyLeftId,
            liveKeyRightId = prefs.getString("live_key_right", CompiledSettingDefaults.liveKeyRightId)
                ?: CompiledSettingDefaults.liveKeyRightId,
            liveKeyOkId = prefs.getString("live_key_ok", CompiledSettingDefaults.liveKeyOkId)
                ?: CompiledSettingDefaults.liveKeyOkId,
            liveKeyMenuId = prefs.getString("live_key_menu", CompiledSettingDefaults.liveKeyMenuId)
                ?: CompiledSettingDefaults.liveKeyMenuId,
            liveKeyChannelUpId = prefs.getString("live_key_ch_up", CompiledSettingDefaults.liveKeyChannelUpId)
                ?: CompiledSettingDefaults.liveKeyChannelUpId,
            liveKeyChannelDownId = prefs.getString("live_key_ch_down", CompiledSettingDefaults.liveKeyChannelDownId)
                ?: CompiledSettingDefaults.liveKeyChannelDownId,
            liveKeyPlayPauseId = prefs.getString("live_key_play_pause", CompiledSettingDefaults.liveKeyPlayPauseId)
                ?: CompiledSettingDefaults.liveKeyPlayPauseId,
            liveKeyRewindId = prefs.getString("live_key_rewind", CompiledSettingDefaults.liveKeyRewindId)
                ?: CompiledSettingDefaults.liveKeyRewindId,
            liveKeyFastForwardId = prefs.getString("live_key_ff", CompiledSettingDefaults.liveKeyFastForwardId)
                ?: CompiledSettingDefaults.liveKeyFastForwardId,
            playerKeyLeftId = prefs.getString("player_key_left", CompiledSettingDefaults.playerKeyLeftId)
                ?: CompiledSettingDefaults.playerKeyLeftId,
            playerKeyRightId = prefs.getString("player_key_right", CompiledSettingDefaults.playerKeyRightId)
                ?: CompiledSettingDefaults.playerKeyRightId,
            playerKeyUpId = prefs.getString("player_key_up", CompiledSettingDefaults.playerKeyUpId)
                ?: CompiledSettingDefaults.playerKeyUpId,
            playerKeyDownId = resolvedPlayerDown,
            playerKeyOkId = prefs.getString("player_key_ok", CompiledSettingDefaults.playerKeyOkId)
                ?: CompiledSettingDefaults.playerKeyOkId,
            playerKeyMenuId = prefs.getString("player_key_menu", CompiledSettingDefaults.playerKeyMenuId)
                ?: CompiledSettingDefaults.playerKeyMenuId,
            playerKeyPlayPauseId = prefs.getString("player_key_play_pause", CompiledSettingDefaults.playerKeyPlayPauseId)
                ?: CompiledSettingDefaults.playerKeyPlayPauseId,
            playerKeyRewindId = prefs.getString("player_key_rewind", CompiledSettingDefaults.playerKeyRewindId)
                ?: CompiledSettingDefaults.playerKeyRewindId,
            playerKeyFastForwardId = prefs.getString("player_key_ff", CompiledSettingDefaults.playerKeyFastForwardId)
                ?: CompiledSettingDefaults.playerKeyFastForwardId
        ).also { loaded ->
            synchronized(cacheLock) {
                if (cachedSettings == null) cachedSettings = loaded
            }
        }
    }

    /**
     * Restore settings to the compile-time DEFAULT_SETTINGS.txt defaults while keeping IPTV channel history.
     */
    fun resetSettingsToCompiledDefaults(current: NexusSettingsState): NexusSettingsState {
        val reset = NexusSettingsState.fromCompiledDefaults(preservingHistoryFrom = current)
        saveSettings(reset)
        return reset
    }

    // Parse saved plugin repository slugs from newline-delimited preferences while always keeping default & active repo
    private fun parseSavedPluginRepos(raw: String?, activeRepo: String): List<String> {
        val defaultRepo = CompiledSettingDefaults.mediaPluginRepo
        val parsed = raw.orEmpty()
            .lineSequence()
            .map { it.trim() }
            .filter { it.contains("/") && it.length >= 3 }
            .toList()
        return (listOf(defaultRepo, activeRepo) + parsed)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    // Persist updated user settings asynchronously on the background IO writer to keep UI transitions at 60fps
    fun saveSettings(state: NexusSettingsState) {
        synchronized(cacheLock) { cachedSettings = state }
        enqueueWrite {
            prefs.edit()
                .putFloat("sidebar_ratio", state.sidebarRatio)
                .putBoolean("auto_hide_sidebar", state.autoHideSidebarInFullscreen)
                .putString("theme_preset", state.themePresetId)
                .putString("theme_surface_style", state.themeSurfaceStyleId)
                .putString("theme_vibrance_mode", state.themeVibranceModeId)
                .putString("crystal_quality_mode", state.crystalQualityModeId)
                .putString("app_ui_style_mode", state.appUiStyleModeId)
                .putBoolean("show_live_player_stats", state.showLivePlayerStats)
                .putBoolean("oled_black_mode", state.oledBlackMode)
                .putBoolean("dynamic_ambient_tint", state.dynamicAmbientTint)
                .putString("search_engine", state.searchEngineId)
                .putBoolean("shield_enabled", state.shieldEnabled)
                .putBoolean("aggressive_ad_block", state.aggressiveAdBlock)
                .putBoolean("popup_block", state.popupBlockEnabled)
                .putBoolean("element_block", state.elementBlockMode)
                .putBoolean("virtual_cursor", state.virtualCursorEnabled)
                .putString("browser_nav_mode", state.browserNavModeId)
                .putFloat("cursor_speed", state.cursorSpeed)
                .putBoolean("ai_enhance_enabled", state.aiEnhanceEnabled)
                .putString("ai_enhance_mode", state.aiEnhanceModeId)
                .putFloat("ai_enhance_strength", state.aiEnhanceStrength.coerceIn(0.55f, 1.25f))
                .putBoolean("dialogue_boost_enabled", state.dialogueBoostEnabled)
                .putString("audio_enhance_mode", state.audioEnhanceModeId)
                .putInt("audio_boost_db", state.audioBoostDb.coerceIn(0, 6))
                .putString("stream_quality_cap", state.streamQualityCapId)
                .putBoolean("desktop_user_agent", state.desktopUserAgent)
                .putInt("player_min_buffer_sec", state.minBufferSec)
                .putInt("player_max_buffer_sec", state.maxBufferSec)
                .putInt("player_start_buffer_ms", state.startBufferMs)
                .putInt("player_rebuffer_ms", state.rebufferMs)
                .putInt("player_buffer_size_mb", state.bufferSizeMb)
                .putInt("player_seek_step_sec", state.seekStepSec)
                .putString("player_decoder_priority", state.decoderPriorityId)
                .putFloat("player_subtitle_scale", state.subtitleScale)
                .putBoolean("player_auto_resume", state.autoResumeEnabled)
                .putFloat("player_fullscreen_brightness", state.fullscreenBrightness)
                .putString("livetv_buffer_profile", state.liveTvBufferProfileId)
                .putString("livetv_aspect_preset", state.liveTvAspectPresetId)
                .putString("livetv_decoder_priority", state.liveTvDecoderPriorityId)
                .putString("livetv_user_agent", state.liveTvUserAgentId)
                .putString("livetv_startup_mode", state.liveTvStartupModeId)
                .putInt("livetv_timeshift_minutes", state.liveTvTimeshiftMinutes)
                .putBoolean("livetv_direct_fullscreen", state.liveTvDirectFullscreenOnSelect)
                .putBoolean("livetv_auto_reconnect", state.liveTvAutoReconnect)
                .putBoolean("livetv_auto_skip_dead", state.liveTvAutoSkipDead)
                .putBoolean("audio_loudness_norm", state.audioLoudnessNormEnabled)
                .putInt("livetv_load_timeout_sec", state.liveTvLoadTimeoutSec.coerceIn(5, 30))
                .putInt("livetv_max_auto_retries", state.liveTvMaxAutoRetries.coerceIn(0, 5))
                .putInt("livetv_auto_retry_delay_sec", state.liveTvAutoRetryDelaySec.coerceIn(1, 8))
                .putBoolean("livetv_auto_play_last", state.liveTvAutoPlayLast)
                .putBoolean("livetv_mini_preview", state.liveTvMiniPreviewEnabled)
                .putInt("livetv_osd_timeout_sec", state.liveTvOsdTimeoutSec)
                .putBoolean("livetv_show_ch_numbers", state.liveTvShowChannelNumbers)
                .putString("livetv_last_source_id", state.liveTvLastSourceId)
                .putString("livetv_last_channel_url", state.liveTvLastChannelUrl)
                .putString("livetv_last_channel_name", state.liveTvLastChannelName)
                .putString("livetv_last_category", state.liveTvLastCategory)
                .putBoolean("exp_transcoder_enabled", state.transcoderEnabled)
                .putString("exp_transcoder_url", state.transcoderServerUrl)
                .putString("exp_transcoder_token", state.transcoderAccessToken)
                .putBoolean("browser_vpn_enabled", state.browserVpnEnabled)
                .putString("browser_vpn_mode", state.browserVpnModeId)
                .putString("browser_vpn_country", state.browserVpnCountryCode)
                .putString("browser_vpn_proxy_host", state.browserVpnProxyHost)
                .putInt("browser_vpn_proxy_port", state.browserVpnProxyPort)
                .putBoolean("browser_vpn_auto_bookmarks", state.browserVpnAutoBookmarks)
                .putBoolean("browser_vpn_block_webrtc", state.browserVpnBlockWebRtc)
                .putBoolean("browser_block_3p_redirects", state.browserBlockThirdPartyRedirects)
                .putString("tv_ui_mode", state.tvUiModeId)
                .putString("display_scale_preset", state.displayScalePresetId)
                .putFloat("custom_display_scale", tv.shree.nexus.model.quantizeDisplayScale(state.customDisplayScale))
                .putBoolean("leanback_auto_collapse_rail_v2", state.leanbackAutoCollapseRail)
                .putBoolean("leanback_overscan_safe_area", state.leanbackOverscanSafeArea)
                .putBoolean("leanback_show_remote_hints", state.leanbackShowRemoteHints)
                .putString("ui_icon_style", state.uiIconStyleId)
                .putString("livetv_ui_mode", state.liveTvUiModeId)
                .putInt("browser_max_tabs", state.browserMaxTabs.coerceIn(1, 3))
                .putBoolean("browser_auto_clean_cache", state.browserAutoCleanCache)
                .putBoolean("browser_pause_inactive_tabs", state.browserPauseInactiveTabs)
                .putBoolean("sidebar_animate_logo", state.sidebarAnimateLogo)
                .putString("updater_github_repo", state.githubReleaseRepo.trim())
                .putBoolean("updater_join_beta", state.joinBetaUpdates)
                .putBoolean("updater_auto_check_apk", state.autoCheckAppUpdates)
                .putString("updater_skipped_tag", state.skippedUpdateTag.trim())
                .putBoolean("updater_auto_sync_content", state.autoSyncContentLists)
                .putInt("updater_sync_interval_hours", state.contentSyncIntervalHours.coerceIn(24, 168))
                .putBoolean("updater_sync_wifi_only", state.contentSyncWifiOnly)
                .putString("youtube_mode_id", state.youtubeModeId)
                .putString("smarttube_channel_id", state.smartTubeChannelId)
                .putString("media_plugin_repo", state.mediaPluginRepo.trim())
                .putString(
                    "saved_media_plugin_repos",
                    state.savedPluginRepos.map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString("\n")
                )
                .putBoolean("pip_auto_enter_on_home", state.pipAutoEnterOnHome)
                .putBoolean("video_mini_popup_enabled", state.videoMiniPopupEnabled)
                .putString("pip_corner_id", state.pipCornerId)
                .putBoolean("livetv_pip_on_home", state.liveTvPipOnHome)
                .putString("browser_vpn_sort_id", state.browserVpnSortId)
                .putBoolean("browser_vpn_auto_ping_on_open", state.browserVpnAutoPingOnOpen)
                .putString("live_key_up", state.liveKeyUpId)
                .putString("live_key_down", state.liveKeyDownId)
                .putString("live_key_left", state.liveKeyLeftId)
                .putString("live_key_right", state.liveKeyRightId)
                .putString("live_key_ok", state.liveKeyOkId)
                .putString("live_key_menu", state.liveKeyMenuId)
                .putString("live_key_ch_up", state.liveKeyChannelUpId)
                .putString("live_key_ch_down", state.liveKeyChannelDownId)
                .putString("live_key_play_pause", state.liveKeyPlayPauseId)
                .putString("live_key_rewind", state.liveKeyRewindId)
                .putString("live_key_ff", state.liveKeyFastForwardId)
                .putString("player_key_left", state.playerKeyLeftId)
                .putString("player_key_right", state.playerKeyRightId)
                .putString("player_key_up", state.playerKeyUpId)
                .putString("player_key_down", state.playerKeyDownId)
                .putString("player_key_ok", state.playerKeyOkId)
                .putString("player_key_menu", state.playerKeyMenuId)
                .putString("player_key_play_pause", state.playerKeyPlayPauseId)
                .putString("player_key_rewind", state.playerKeyRewindId)
                .putString("player_key_ff", state.playerKeyFastForwardId)
                .apply()
        }
    }

    // Read and increment lifetime ad/tracker block counter for the ShreeSurf stats dashboard
    fun getTotalBlockedCount(): Int {
        ensureCacheForPrefs(prefs)
        return cachedTotalBlockedCount ?: synchronized(cacheLock) {
            cachedTotalBlockedCount ?: prefs.getInt("lifetime_blocked_count", 0).also { cachedTotalBlockedCount = it }
        }
    }

    fun incrementTotalBlocked(delta: Int = 1): Int {
        val next = synchronized(cacheLock) {
            val base = cachedTotalBlockedCount ?: prefs.getInt("lifetime_blocked_count", 0)
            (base + delta).also { cachedTotalBlockedCount = it }
        }
        enqueueWrite { prefs.edit().putInt("lifetime_blocked_count", next).apply() }
        return next
    }

    // Read and increment lifetime media stream capture counter for StreamRadar stats
    fun getTotalStreamsCaptured(): Int {
        ensureCacheForPrefs(prefs)
        return cachedTotalStreamsCaptured ?: synchronized(cacheLock) {
            cachedTotalStreamsCaptured ?: prefs.getInt("lifetime_streams_captured", 0).also {
                cachedTotalStreamsCaptured = it
            }
        }
    }

    fun incrementTotalStreamsCaptured(): Int {
        val next = synchronized(cacheLock) {
            val base = cachedTotalStreamsCaptured ?: prefs.getInt("lifetime_streams_captured", 0)
            (base + 1).also { cachedTotalStreamsCaptured = it }
        }
        enqueueWrite { prefs.edit().putInt("lifetime_streams_captured", next).apply() }
        return next
    }

    // Load user-created Speed Dial bookmarks from JSON storage
    fun loadBookmarks(): List<BrowserBookmark> {
        ensureCacheForPrefs(prefs)
        cachedBookmarks?.let { return it }
        val raw = prefs.getString("browser_bookmarks_json", null)
            ?: return emptyList<BrowserBookmark>().also { cachedBookmarks = it }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val url = obj.optString("url")
                    if (url.isNotBlank()) {
                        add(
                            BrowserBookmark(
                                id = obj.optString("id"),
                                title = obj.optString("title", url),
                                url = url,
                                useVpn = obj.optBoolean("useVpn", false)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList()).also { loaded ->
            synchronized(cacheLock) { if (cachedBookmarks == null) cachedBookmarks = loaded }
        }
    }

    // Save up to 40 browser bookmarks as JSON on background IO thread (including per-bookmark VPN flag)
    fun saveBookmarks(bookmarks: List<BrowserBookmark>) {
        val snapshot = bookmarks.take(40)
        synchronized(cacheLock) { cachedBookmarks = snapshot }
        enqueueWrite {
            val arr = JSONArray()
            snapshot.forEach { b ->
                arr.put(
                    JSONObject().apply {
                        put("id", b.id)
                        put("title", b.title)
                        put("url", b.url)
                        put("useVpn", b.useVpn)
                    }
                )
            }
            prefs.edit().putString("browser_bookmarks_json", arr.toString()).apply()
        }
    }

    // Load persisted browsing history (capped at 150 items to keep memory ultra-low)
    fun getBrowserHistory(): List<BrowserHistoryItem> {
        ensureCacheForPrefs(prefs)
        cachedBrowserHistory?.let { return it }
        val raw = prefs.getString("browser_history_json", null)
            ?: return emptyList<BrowserHistoryItem>().also { cachedBrowserHistory = it }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val url = obj.optString("url")
                    if (url.isNotBlank() && url != BrowserTab.START_PAGE_URL) {
                        add(
                            BrowserHistoryItem(
                                id = obj.optString("id"),
                                title = obj.optString("title", url),
                                url = url,
                                timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList()).also { loaded ->
            synchronized(cacheLock) { if (cachedBrowserHistory == null) cachedBrowserHistory = loaded }
        }
    }

    // Internal helper that writes browser history JSON (must be called under writeLock)
    private fun writeBrowserHistoryLocked(history: List<BrowserHistoryItem>) {
        val arr = JSONArray()
        history.take(150).forEach { h ->
            arr.put(
                JSONObject().apply {
                    put("id", h.id)
                    put("title", h.title)
                    put("url", h.url)
                    put("timestamp", h.timestamp)
                }
            )
        }
        prefs.edit().putString("browser_history_json", arr.toString()).apply()
    }

    // Save browser history as JSON capped at 150 items on background IO thread
    fun saveBrowserHistory(history: List<BrowserHistoryItem>) {
        val snapshot = history.take(150)
        synchronized(cacheLock) { cachedBrowserHistory = snapshot }
        enqueueWrite { writeBrowserHistoryLocked(snapshot) }
    }

    // Add a single visited page to history atomically so immediate reads reflect the visit right away
    fun recordBrowserHistory(title: String, url: String) {
        if (url.isBlank() || url == BrowserTab.START_PAGE_URL || url == "about:blank") return
        val updatedSnapshot = synchronized(cacheLock) {
            val current = getBrowserHistory().toMutableList()
            current.removeAll { it.url.equals(url, ignoreCase = true) }
            val cleanTitle = title.ifBlank { runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault(url) }
            current.add(0, BrowserHistoryItem(title = cleanTitle.take(64), url = url))
            current.take(150).also { cachedBrowserHistory = it }
        }
        enqueueWrite { writeBrowserHistoryLocked(updatedSnapshot) }
    }

    // Delete a single history record atomically on memory mirror + serialized IO writer
    fun deleteBrowserHistoryItem(id: String) {
        val updatedSnapshot = synchronized(cacheLock) {
            getBrowserHistory().filterNot { it.id == id }.also { cachedBrowserHistory = it }
        }
        enqueueWrite { writeBrowserHistoryLocked(updatedSnapshot) }
    }

    // Clear all browsing history on memory mirror + serialized IO writer
    fun clearBrowserHistory() {
        synchronized(cacheLock) { cachedBrowserHistory = emptyList() }
        enqueueWrite {
            prefs.edit().remove("browser_history_json").apply()
        }
    }

    // Load saved browser streams (with their auth/referer headers, origin page, and thumbnail path)
    fun loadSavedStreams(): List<SavedStream> {
        ensureCacheForPrefs(prefs)
        cachedSavedStreams?.let { return it }
        val raw = prefs.getString("saved_streams_json", null)
            ?: return emptyList<SavedStream>().also { cachedSavedStreams = it }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        SavedStream(
                            id = obj.optString("id"),
                            title = obj.optString("title", "Saved Stream"),
                            url = obj.optString("url"),
                            format = obj.optString("format", "STREAM"),
                            headers = jsonToMap(obj.optJSONObject("headers")),
                            savedAt = obj.optLong("savedAt", System.currentTimeMillis()),
                            originPageUrl = obj.optString("originPageUrl", ""),
                            telegramSourceUrl = obj.optString("telegramSourceUrl", ""),
                            thumbnailPath = obj.optString("thumbnailPath", "")
                        )
                    )
                }
            }.filter { it.url.isNotBlank() }
        }.getOrDefault(emptyList()).also { loaded ->
            synchronized(cacheLock) { if (cachedSavedStreams == null) cachedSavedStreams = loaded }
        }
    }

    // Persist up to 100 captured streams asynchronously along with HTTP headers, origin metadata, and thumbnail path
    fun saveSavedStreams(streams: List<SavedStream>) {
        val snapshot = streams.take(100)
        synchronized(cacheLock) { cachedSavedStreams = snapshot }
        enqueueWrite {
            val arr = JSONArray()
            snapshot.forEach { s ->
                arr.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("title", s.title)
                        put("url", s.url)
                        put("format", s.format)
                        put("headers", mapToJson(s.headers))
                        put("savedAt", s.savedAt)
                        if (s.originPageUrl.isNotBlank()) put("originPageUrl", s.originPageUrl)
                        if (s.telegramSourceUrl.isNotBlank()) put("telegramSourceUrl", s.telegramSourceUrl)
                        if (s.thumbnailPath.isNotBlank()) put("thumbnailPath", s.thumbnailPath)
                    }
                )
            }
            prefs.edit().putString("saved_streams_json", arr.toString()).apply()
        }
    }

    // Identify YourTube streams so they stay strictly inside YourTube Home and never pollute Video Player Continue Watching
    fun isYourTubeMedia(uri: String, format: String, originPageUrl: String): Boolean {
        val f = format.trim()
        if (f.startsWith("YT", ignoreCase = true)) return true
        val lowOrigin = originPageUrl.lowercase()
        if (lowOrigin.contains("youtube.com") || lowOrigin.contains("youtu.be")) return true
        val lowUri = uri.lowercase()
        return lowUri.contains("googlevideo.com") || lowUri.contains("youtube.com") || lowUri.contains("youtu.be")
    }

    // Load recent playback history for the Continue Watching resume section (strictly excluding YourTube streams)
    fun loadWatchHistory(): List<WatchHistoryItem> {
        ensureCacheForPrefs(prefs)
        cachedWatchHistory?.let { return it }
        val raw = prefs.getString("watch_history_json", null)
            ?: return emptyList<WatchHistoryItem>().also { cachedWatchHistory = it }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val uri = obj.optString("uri")
                    val format = obj.optString("format", "VIDEO")
                    val originPageUrl = obj.optString("originPageUrl", "")
                    if (uri.isNotBlank() && !isYourTubeMedia(uri, format, originPageUrl)) {
                        add(
                            WatchHistoryItem(
                                uri = uri,
                                title = obj.optString("title", "Video"),
                                format = format,
                                headers = jsonToMap(obj.optJSONObject("headers")),
                                positionMs = obj.optLong("positionMs", 0L),
                                durationMs = obj.optLong("durationMs", 0L),
                                updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                                originPageUrl = originPageUrl,
                                telegramSourceUrl = obj.optString("telegramSourceUrl", "")
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList()).also { loaded ->
            synchronized(cacheLock) { if (cachedWatchHistory == null) cachedWatchHistory = loaded }
        }
    }

    // Save up to 40 recently played media items asynchronously so periodic 5s video progress saves never stutter playback
    fun saveWatchHistory(items: List<WatchHistoryItem>) {
        val snapshot = items
            .filterNot { isYourTubeMedia(it.uri, it.format, it.originPageUrl) }
            .take(40)
        synchronized(cacheLock) { cachedWatchHistory = snapshot }
        enqueueWrite {
            val arr = JSONArray()
            snapshot.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("uri", item.uri)
                        put("title", item.title)
                        put("format", item.format)
                        put("headers", mapToJson(item.headers))
                        put("positionMs", item.positionMs)
                        put("durationMs", item.durationMs)
                        put("updatedAt", item.updatedAt)
                        if (item.originPageUrl.isNotBlank()) put("originPageUrl", item.originPageUrl)
                        if (item.telegramSourceUrl.isNotBlank()) put("telegramSourceUrl", item.telegramSourceUrl)
                    }
                )
            }
            prefs.edit().putString("watch_history_json", arr.toString()).apply()
        }
    }

    // Remember last active Video Player library tab across module switches and app restarts
    fun loadLastVideoSubSection(): VideoSubSection {
        ensureCacheForPrefs(prefs)
        cachedLastVideoSubSection?.let { return it }
        val name = prefs.getString("last_video_sub_section", null)
        return (VideoSubSection.entries.firstOrNull { it.name == name } ?: VideoSubSection.LOCAL_VIDEOS).also {
            cachedLastVideoSubSection = it
        }
    }

    fun saveLastVideoSubSection(section: VideoSubSection) {
        cachedLastVideoSubSection = section
        enqueueWrite { prefs.edit().putString("last_video_sub_section", section.name).apply() }
    }

    // Load offline downloaded stream records along with their validity & watch-count metadata
    fun loadDownloadedStreams(): List<DownloadedStreamRecord> {
        ensureCacheForPrefs(prefs)
        cachedDownloadedStreams?.let { return it }
        val raw = prefs.getString("downloaded_streams_json", null)
            ?: return emptyList<DownloadedStreamRecord>().also { cachedDownloadedStreams = it }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val path = obj.optString("localFilePath")
                    if (path.isNotBlank()) {
                        add(
                            DownloadedStreamRecord(
                                id = obj.optString("id"),
                                sourceUrl = obj.optString("sourceUrl"),
                                localFilePath = path,
                                title = obj.optString("title", "Downloaded Video"),
                                format = obj.optString("format", "MP4"),
                                validityId = obj.optString("validityId", DownloadValidity.ONE_WEEK.id),
                                downloadedAt = obj.optLong("downloadedAt", System.currentTimeMillis()),
                                expiresAt = if (obj.has("expiresAt") && !obj.isNull("expiresAt")) obj.optLong("expiresAt") else null,
                                maxWatches = if (obj.has("maxWatches") && !obj.isNull("maxWatches")) obj.optInt("maxWatches") else null,
                                completedWatches = obj.optInt("completedWatches", 0),
                                fileSizeBytes = obj.optLong("fileSizeBytes", 0L)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList()).also { loaded ->
            synchronized(cacheLock) { if (cachedDownloadedStreams == null) cachedDownloadedStreams = loaded }
        }
    }

    // Persist offline downloaded stream records asynchronously as JSON
    fun saveDownloadedStreams(records: List<DownloadedStreamRecord>) {
        val snapshot = records.take(100)
        synchronized(cacheLock) { cachedDownloadedStreams = snapshot }
        enqueueWrite {
            val arr = JSONArray()
            snapshot.forEach { r ->
                arr.put(
                    JSONObject().apply {
                        put("id", r.id)
                        put("sourceUrl", r.sourceUrl)
                        put("localFilePath", r.localFilePath)
                        put("title", r.title)
                        put("format", r.format)
                        put("validityId", r.validityId)
                        put("downloadedAt", r.downloadedAt)
                        if (r.expiresAt != null) put("expiresAt", r.expiresAt) else put("expiresAt", JSONObject.NULL)
                        if (r.maxWatches != null) put("maxWatches", r.maxWatches) else put("maxWatches", JSONObject.NULL)
                        put("completedWatches", r.completedWatches)
                        put("fileSizeBytes", r.fileSizeBytes)
                    }
                )
            }
            prefs.edit().putString("downloaded_streams_json", arr.toString()).apply()
        }
    }

    // Load user-configured IPTV playlist sources (M3U URL, Local M3U file, Xtream Codes)
    fun loadIptvSources(): List<IptvPlaylistSource> {
        ensureCacheForPrefs(prefs)
        cachedIptvSources?.let { return it }
        val raw = prefs.getString("iptv_sources_json", null)
            ?: return emptyList<IptvPlaylistSource>().also { cachedIptvSources = it }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id")
                    if (id.isNotBlank()) {
                        add(
                            IptvPlaylistSource(
                                id = id,
                                name = obj.optString("name", "My IPTV"),
                                typeId = obj.optString("typeId", IptvSourceType.M3U_URL.id),
                                url = obj.optString("url"),
                                username = obj.optString("username"),
                                password = obj.optString("password"),
                                epgUrl = obj.optString("epgUrl"),
                                localFilePath = obj.optString("localFilePath"),
                                lastChannelCount = obj.optInt("lastChannelCount", 0),
                                updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList()).also { loaded ->
            synchronized(cacheLock) { if (cachedIptvSources == null) cachedIptvSources = loaded }
        }
    }

    // Persist user-configured IPTV playlist sources asynchronously as JSON
    fun saveIptvSources(sources: List<IptvPlaylistSource>) {
        val snapshot = sources.take(25)
        synchronized(cacheLock) { cachedIptvSources = snapshot }
        enqueueWrite {
            val arr = JSONArray()
            snapshot.forEach { s ->
                arr.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("name", s.name)
                        put("typeId", s.typeId)
                        put("url", s.url)
                        put("username", s.username)
                        put("password", s.password)
                        put("epgUrl", s.epgUrl)
                        put("localFilePath", s.localFilePath)
                        put("lastChannelCount", s.lastChannelCount)
                        put("updatedAt", s.updatedAt)
                    }
                )
            }
            prefs.edit().putString("iptv_sources_json", arr.toString()).apply()
        }
    }

    // Load & persist Live TV favorite channel stream URLs
    fun loadLiveTvFavorites(): Set<String> {
        ensureCacheForPrefs(prefs)
        return cachedLiveTvFavorites ?: synchronized(cacheLock) {
            cachedLiveTvFavorites ?: (prefs.getStringSet("live_tv_favorites", emptySet())?.toSet() ?: emptySet()).also {
                cachedLiveTvFavorites = it
            }
        }
    }

    // Persist Live TV favorite channel stream URLs with a safe upper cap on the background IO writer
    fun saveLiveTvFavorites(favorites: Set<String>) {
        val snapshot = favorites.take(500).toSet()
        synchronized(cacheLock) { cachedLiveTvFavorites = snapshot }
        enqueueWrite {
            prefs.edit().putStringSet("live_tv_favorites", snapshot).apply()
        }
    }

    // Fast app cacheDir snapshot of parsed IPTV channels so Live TV opens instantaneously on launch
    private fun channelCacheFile(sourceId: String): File {
        val safeId = sourceId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(appContext.cacheDir, "iptv_channels_$safeId.json")
    }

    fun loadCachedChannels(sourceId: String): List<LiveTvChannel> {
        if (sourceId.isBlank()) return emptyList()
        val file = channelCacheFile(sourceId)
        if (!file.exists() || file.length() > 24L * 1024L * 1024L) return emptyList()
        return runCatching {
            val out = ArrayList<LiveTvChannel>(256)
            val seenIds = HashSet<String>(512)
            file.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.mark(8)
                val firstChar = reader.read()
                reader.reset()
                if (firstChar == '['.code) {
                    // Stream legacy JSON array snapshots with JsonReader to prevent 24MB+ String OOM on TV devices
                    JsonReader(reader).use { jr ->
                        jr.isLenient = true
                        jr.beginArray()
                        var i = 0
                        while (jr.hasNext() && out.size < 15_000) {
                            if (jr.peek() != JsonToken.BEGIN_OBJECT) {
                                jr.skipValue()
                                continue
                            }
                            var streamUrl = ""
                            var rawId = ""
                            var name = ""
                            var group = "General"
                            var logo = ""
                            var tvgId = ""
                            var channelNo = i + 1
                            val headers = LinkedHashMap<String, String>()
                            jr.beginObject()
                            while (jr.hasNext()) {
                                val key = jr.nextName()
                                if (jr.peek() == JsonToken.NULL) {
                                    jr.nextNull()
                                    continue
                                }
                                when (key) {
                                    "u" -> streamUrl = runCatching { jr.nextString() }.getOrDefault("")
                                    "i" -> rawId = runCatching { jr.nextString() }.getOrDefault("")
                                    "n" -> name = runCatching { jr.nextString() }.getOrDefault("")
                                    "g" -> group = runCatching { jr.nextString() }.getOrDefault("General")
                                    "l" -> logo = runCatching { jr.nextString() }.getOrDefault("")
                                    "t" -> tvgId = runCatching { jr.nextString() }.getOrDefault("")
                                    "c" -> channelNo = runCatching { jr.nextInt() }.getOrDefault(i + 1)
                                    "h" -> if (jr.peek() == JsonToken.BEGIN_OBJECT) {
                                        jr.beginObject()
                                        while (jr.hasNext()) {
                                            val hk = jr.nextName()
                                            if (jr.peek() == JsonToken.STRING) {
                                                headers[hk] = jr.nextString()
                                            } else {
                                                jr.skipValue()
                                            }
                                        }
                                        jr.endObject()
                                    } else {
                                        jr.skipValue()
                                    }
                                    else -> jr.skipValue()
                                }
                            }
                            jr.endObject()
                            if (streamUrl.isNotBlank()) {
                                val resolvedId = rawId.ifBlank { "${sourceId}_$i" }
                                val uniqueId = if (seenIds.add(resolvedId)) resolvedId else "${resolvedId}_$i"
                                out.add(
                                    LiveTvChannel(
                                        id = uniqueId,
                                        name = name.ifBlank { "Channel ${i + 1}" },
                                        streamUrl = streamUrl,
                                        groupTitle = group.ifBlank { "General" },
                                        logoUrl = logo,
                                        tvgId = tvgId,
                                        headers = headers,
                                        sourceId = sourceId,
                                        channelNumber = channelNo
                                    )
                                )
                            }
                            i++
                        }
                        if (jr.peek() == JsonToken.END_ARRAY) jr.endArray()
                    }
                } else {
                    // Low-RAM streaming JSONL cache (1 small JSONObject per line -> zero giant String heap spike!)
                    var idx = 0
                    var line: String?
                    while (reader.readLine().also { line = it } != null && out.size < 15_000) {
                        val trimmed = line?.trim().orEmpty()
                        if (trimmed.isEmpty() || !trimmed.startsWith("{")) continue
                        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: continue
                        val streamUrl = obj.optString("u")
                        if (streamUrl.isNotBlank()) {
                            val rawId = obj.optString("i", "${sourceId}_$idx")
                            val uniqueId = if (seenIds.add(rawId)) rawId else "${rawId}_$idx"
                            out.add(
                                LiveTvChannel(
                                    id = uniqueId,
                                    name = obj.optString("n", "Channel ${idx + 1}"),
                                    streamUrl = streamUrl,
                                    groupTitle = obj.optString("g", "General"),
                                    logoUrl = obj.optString("l"),
                                    tvgId = obj.optString("t"),
                                    headers = jsonToMap(obj.optJSONObject("h")),
                                    sourceId = sourceId,
                                    channelNumber = obj.optInt("c", idx + 1)
                                )
                            )
                            idx++
                        }
                    }
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    fun saveCachedChannels(sourceId: String, channels: List<LiveTvChannel>) {
        if (sourceId.isBlank()) return
        runCatching {
            val target = channelCacheFile(sourceId)
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.bufferedWriter(Charsets.UTF_8).use { writer ->
                channels.take(15_000).forEach { ch ->
                    val obj = JSONObject().apply {
                        put("i", ch.id)
                        put("n", ch.name)
                        put("u", ch.streamUrl)
                        put("g", ch.groupTitle)
                        if (ch.logoUrl.isNotBlank()) put("l", ch.logoUrl)
                        if (ch.tvgId.isNotBlank()) put("t", ch.tvgId)
                        if (ch.headers.isNotEmpty()) put("h", mapToJson(ch.headers))
                        put("c", ch.channelNumber)
                    }
                    writer.write(obj.toString())
                    writer.newLine()
                }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    // Delete cached channel JSON snapshot and any imported local M3U file for a removed IPTV source
    fun deleteCachedChannels(sourceId: String) {
        if (sourceId.isBlank()) return
        runCatching { channelCacheFile(sourceId).delete() }
        deleteLocalPlaylistFile(sourceId)
    }

    // Delete imported local M3U copy stored in filesDir/iptv_playlists so removed playlists never leak storage
    fun deleteLocalPlaylistFile(sourceId: String) {
        if (sourceId.isBlank()) return
        val dir = File(appContext.filesDir, "iptv_playlists")
        runCatching { File(dir, "playlist_$sourceId.m3u").delete() }
        val safeId = sourceId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        runCatching { File(dir, "playlist_$safeId.m3u").delete() }
    }

    // Retrieve custom CSS selectors blocked by the user for a specific website host
    fun getBlockedSelectors(host: String): Set<String> {
        if (host.isBlank()) return emptySet()
        return getAllBlockedSelectorsByHost()[host.lowercase()] ?: emptySet()
    }

    // Return all persisted per-host custom blocked CSS selectors for pre-load DOCUMENT_START injection (cached in RAM)
    fun getAllBlockedSelectorsByHost(): Map<String, Set<String>> {
        ensureCacheForPrefs(prefs)
        cachedBlockedSelectorsByHost?.let { return it }
        val result = mutableMapOf<String, Set<String>>()
        prefs.all.forEach { (key, value) ->
            if (key.startsWith("blocked_css_")) {
                val host = key.removePrefix("blocked_css_")
                val set = (value as? Set<*>)?.mapNotNull { it as? String }?.toSet().orEmpty()
                if (host.isNotBlank() && set.isNotEmpty()) {
                    result[host] = set
                }
            }
        }
        return result.toMap().also { loaded ->
            synchronized(cacheLock) { if (cachedBlockedSelectorsByHost == null) cachedBlockedSelectorsByHost = loaded }
        }
    }

    // Permanently save a picked CSS element selector to hide on future visits to this host (bounded to 40 hosts)
    fun addBlockedSelector(host: String, selector: String) {
        if (host.isBlank() || selector.isBlank()) return
        val cleanHost = host.lowercase()
        val key = "blocked_css_$cleanHost"
        val updatedSet: Set<String> = synchronized(cacheLock) {
            val existingMap = getAllBlockedSelectorsByHost().toMutableMap()
            val current = existingMap[cleanHost]?.toMutableSet() ?: mutableSetOf()
            if (current.size >= 40) return
            current.add(selector)
            existingMap[cleanHost] = current
            cachedBlockedSelectorsByHost = existingMap
            current.toSet()
        }
        enqueueWrite {
            prefs.edit().putStringSet(key, updatedSet).apply()
            val cssKeys = prefs.all.keys.filter { it.startsWith("blocked_css_") }
            if (cssKeys.size > 40) {
                val editor = prefs.edit()
                cssKeys.drop(40).forEach { editor.remove(it) }
                editor.apply()
                synchronized(cacheLock) { cachedBlockedSelectorsByHost = null }
            }
        }
    }

    // Reset all custom blocked element rules for the given host
    fun clearBlockedSelectors(host: String) {
        if (host.isBlank()) return
        val cleanHost = host.lowercase()
        synchronized(cacheLock) {
            val existingMap = cachedBlockedSelectorsByHost?.toMutableMap()
            if (existingMap != null) {
                existingMap.remove(cleanHost)
                cachedBlockedSelectorsByHost = existingMap
            }
        }
        enqueueWrite { prefs.edit().remove("blocked_css_$cleanHost").apply() }
    }

    // Enforce long-term bounds on SharedPreferences host sets under writeLock so pruning never races with active writes
    fun prunePreferencesBounds() {
        enqueueWrite {
            val cssKeys = prefs.all.keys.filter { it.startsWith("blocked_css_") }
            if (cssKeys.size > 40) {
                val editor = prefs.edit()
                cssKeys.drop(40).forEach { editor.remove(it) }
                editor.apply()
                synchronized(cacheLock) { cachedBlockedSelectorsByHost = null }
            }
            val paused = getPausedShieldHosts()
            if (paused.size > 50) {
                val trimmed = paused.take(50).toSet()
                prefs.edit().putStringSet("shield_paused_hosts", trimmed).apply()
                synchronized(cacheLock) { cachedPausedShieldHosts = trimmed }
            }
        }
    }

    // Per-Site ShreeShield Pause Allowlist: allows pausing ShreeShield for one specific site without disabling global protection
    fun getPausedShieldHosts(): Set<String> {
        ensureCacheForPrefs(prefs)
        cachedPausedShieldHosts?.let { return it }
        val loaded = prefs.getStringSet("shield_paused_hosts", emptySet())
            ?.map { it.lowercase().removePrefix("www.") }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()
        synchronized(cacheLock) {
            if (cachedPausedShieldHosts == null) cachedPausedShieldHosts = loaded
        }
        return loaded
    }

    fun isShieldPausedForHost(host: String): Boolean {
        val clean = host.lowercase().removePrefix("www.")
        if (clean.isBlank()) return false
        return clean in getPausedShieldHosts()
    }

    // Toggle per-site Shield pause and return true if the site is now PAUSED (Shields Down)
    fun toggleShieldPausedForHost(host: String): Boolean {
        val clean = host.lowercase().removePrefix("www.")
        if (clean.isBlank()) return false
        val (bounded, nowPaused) = synchronized(cacheLock) {
            val next = getPausedShieldHosts().toMutableSet()
            val paused = if (clean in next) {
                next.remove(clean)
                false
            } else {
                next.add(clean)
                true
            }
            val capped = next.take(50).toSet()
            cachedPausedShieldHosts = capped
            capped to paused
        }
        enqueueWrite { prefs.edit().putStringSet("shield_paused_hosts", bounded).apply() }
        return nowPaused
    }

    // Load & persist recently watched Live TV channel stream URLs (most recent first, up to 8)
    fun loadRecentLiveChannels(): List<String> {
        ensureCacheForPrefs(prefs)
        cachedRecentLiveChannels?.let { return it }
        val raw = prefs.getString("livetv_recent_channels_json", null)
            ?: return emptyList<String>().also { cachedRecentLiveChannels = it }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val url = arr.optString(i)
                    if (url.isNotBlank()) add(url)
                }
            }
        }.getOrDefault(emptyList()).also { loaded ->
            synchronized(cacheLock) { if (cachedRecentLiveChannels == null) cachedRecentLiveChannels = loaded }
        }
    }

    fun saveRecentLiveChannels(urls: List<String>) {
        val capped = urls.distinct().take(8)
        synchronized(cacheLock) { cachedRecentLiveChannels = capped }
        enqueueWrite {
            val arr = JSONArray()
            capped.forEach { arr.put(it) }
            prefs.edit().putString("livetv_recent_channels_json", arr.toString()).apply()
        }
    }

    // Track timestamps and concise summaries for silent APK release checks & background AdBlock/IPTV sync
    fun getLastApkCheckAtMs(): Long = prefs.getLong("updater_last_apk_check_ms", 0L)
    fun setLastApkCheckAtMs(ts: Long) = enqueueWrite { prefs.edit().putLong("updater_last_apk_check_ms", ts).apply() }

    fun getLastAdBlockSyncAtMs(): Long = prefs.getLong("updater_last_adblock_sync_ms", 0L)
    fun setLastAdBlockSyncAtMs(ts: Long) = enqueueWrite { prefs.edit().putLong("updater_last_adblock_sync_ms", ts).apply() }

    fun getLastIptvSyncAtMs(): Long = prefs.getLong("updater_last_iptv_sync_ms", 0L)
    fun setLastIptvSyncAtMs(ts: Long) = enqueueWrite { prefs.edit().putLong("updater_last_iptv_sync_ms", ts).apply() }

    fun getLastContentSyncSummary(): String = prefs.getString("updater_last_sync_summary", "") ?: ""
    fun setLastContentSyncSummary(summary: String) =
        enqueueWrite { prefs.edit().putString("updater_last_sync_summary", summary.take(120)).apply() }

    // Helper: serialize a String->String header map to JSONObject
    private fun mapToJson(map: Map<String, String>): JSONObject {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj
    }

    // Helper: deserialize a JSONObject back into a String->String header map
    private fun jsonToMap(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val result = mutableMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            result[k] = obj.optString(k)
        }
        return result
    }

    // Load & persist pinned YourTube channels for zero-RAM official RSS feeds
    fun loadYouTubeChannels(): List<tv.shree.nexus.model.YourTubeChannelPin> {
        ensureCacheForPrefs(prefs)
        cachedYouTubeChannels?.let { return it }
        val raw = prefs.getString("youtube_pinned_channels_json", null)
            ?: return emptyList<tv.shree.nexus.model.YourTubeChannelPin>().also { cachedYouTubeChannels = it }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val channelId = obj.optString("channelId").trim()
                    val title = obj.optString("title").trim()
                    if (channelId.isNotBlank() && title.isNotBlank()) {
                        add(
                            tv.shree.nexus.model.YourTubeChannelPin(
                                channelId = channelId,
                                title = title,
                                handle = obj.optString("handle").trim(),
                                addedAtMs = obj.optLong("addedAtMs", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList()).also { loaded ->
            synchronized(cacheLock) { if (cachedYouTubeChannels == null) cachedYouTubeChannels = loaded }
        }
    }

    fun saveYouTubeChannels(channels: List<tv.shree.nexus.model.YourTubeChannelPin>) {
        val snapshot = channels.distinctBy { it.channelId }.take(50)
        synchronized(cacheLock) { cachedYouTubeChannels = snapshot }
        enqueueWrite {
            val arr = JSONArray()
            snapshot.forEach { ch ->
                arr.put(
                    JSONObject().apply {
                        put("channelId", ch.channelId)
                        put("title", ch.title)
                        put("handle", ch.handle)
                        put("addedAtMs", ch.addedAtMs)
                    }
                )
            }
            prefs.edit().putString("youtube_pinned_channels_json", arr.toString()).apply()
        }
    }

    // Persist installed dynamic YouTube extractor .dex plugin metadata & last sync timestamp
    fun getYouTubePluginVersion(): String = prefs.getString("yt_dex_plugin_version", "") ?: ""
    fun setYouTubePluginVersion(version: String) =
        enqueueWrite { prefs.edit().putString("yt_dex_plugin_version", version.trim()).apply() }

    fun getLastYouTubePluginCheckAtMs(): Long = prefs.getLong("yt_dex_plugin_checked_ms", 0L)
    fun setLastYouTubePluginCheckAtMs(ts: Long) =
        enqueueWrite { prefs.edit().putLong("yt_dex_plugin_checked_ms", ts).apply() }

    // Lean YourTube search history (strictly capped at 6 entries, zero bloat)
    fun loadYourTubeSearchHistory(): List<String> {
        ensureCacheForPrefs(prefs)
        cachedYourTubeSearches?.let { return it }
        val raw = prefs.getString("yourtube_recent_searches_json", null)
            ?: return emptyList<String>().also { cachedYourTubeSearches = it }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val q = arr.optString(i).trim()
                    if (q.isNotBlank()) add(q)
                }
            }.take(6)
        }.getOrDefault(emptyList()).also { loaded ->
            synchronized(cacheLock) { if (cachedYourTubeSearches == null) cachedYourTubeSearches = loaded }
        }
    }

    fun saveYourTubeSearchHistory(queries: List<String>) {
        val deduped = mutableListOf<String>()
        for (raw in queries) {
            val q = raw.trim()
            if (q.isNotBlank() && deduped.none { it.equals(q, ignoreCase = true) }) {
                deduped.add(q)
                if (deduped.size >= 6) break
            }
        }
        val snapshot = deduped.toList()
        synchronized(cacheLock) { cachedYourTubeSearches = snapshot }
        enqueueWrite {
            val arr = JSONArray()
            snapshot.forEach { arr.put(it) }
            prefs.edit().putString("yourtube_recent_searches_json", arr.toString()).apply()
        }
    }

    // Lean YourTube watch history for Home Continue Watching (strictly capped at 6 items = 2 rows x 3 thumbnails)
    fun loadYourTubeWatchHistory(): List<tv.shree.nexus.model.YourTubeVideoItem> {
        ensureCacheForPrefs(prefs)
        cachedYourTubeWatches?.let { return it }
        val raw = prefs.getString("yourtube_recent_watches_json", null)
            ?: return emptyList<tv.shree.nexus.model.YourTubeVideoItem>().also { cachedYourTubeWatches = it }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val videoId = obj.optString("videoId").trim()
                    val title = obj.optString("title").trim()
                    if (videoId.isNotBlank() && title.isNotBlank()) {
                        add(
                            tv.shree.nexus.model.YourTubeVideoItem(
                                videoId = videoId,
                                title = title,
                                channelName = obj.optString("channelName").trim().ifBlank { "YourTube" },
                                channelId = obj.optString("channelId").trim(),
                                publishedLabel = obj.optString("publishedLabel").trim(),
                                durationLabel = obj.optString("durationLabel").trim(),
                                thumbnailUrl = obj.optString("thumbnailUrl").trim()
                                    .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
                                lastPositionMs = obj.optLong("lastPositionMs", 0L).coerceAtLeast(0L),
                                durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L)
                            )
                        )
                    }
                }
            }.distinctBy { it.videoId }.take(6)
        }.getOrDefault(emptyList()).also { loaded ->
            synchronized(cacheLock) { if (cachedYourTubeWatches == null) cachedYourTubeWatches = loaded }
        }
    }

    // Internal helper to persist YourTube watch history JSON (must be called under writeLock)
    private fun writeYourTubeWatchHistoryLocked(items: List<tv.shree.nexus.model.YourTubeVideoItem>) {
        val arr = JSONArray()
        items.distinctBy { it.videoId }.take(6).forEach { v ->
            arr.put(
                JSONObject().apply {
                    put("videoId", v.videoId)
                    put("title", v.title)
                    put("channelName", v.channelName)
                    put("channelId", v.channelId)
                    put("publishedLabel", v.publishedLabel)
                    put("durationLabel", v.durationLabel)
                    put("thumbnailUrl", v.thumbnailUrl)
                    if (v.lastPositionMs > 0L) put("lastPositionMs", v.lastPositionMs)
                    if (v.durationMs > 0L) put("durationMs", v.durationMs)
                }
            )
        }
        prefs.edit().putString("yourtube_recent_watches_json", arr.toString()).apply()
    }

    // Save YourTube Home Continue Watching items asynchronously on background IO writer
    fun saveYourTubeWatchHistory(items: List<tv.shree.nexus.model.YourTubeVideoItem>) {
        val snapshot = items.distinctBy { it.videoId }.take(6)
        synchronized(cacheLock) { cachedYourTubeWatches = snapshot }
        enqueueWrite { writeYourTubeWatchHistoryLocked(snapshot) }
    }

    // Update resume timestamp for a watched YourTube video atomically off the Main Thread
    fun updateYourTubeWatchProgress(videoId: String, positionMs: Long, durationMs: Long) {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) return
        val updatedSnapshot = synchronized(cacheLock) {
            val current = loadYourTubeWatchHistory()
            val match = current.find { it.videoId == cleanId } ?: return
            val updatedItem = match.copy(
                lastPositionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(match.durationMs)
            )
            (listOf(updatedItem) + current.filterNot { it.videoId == cleanId }).take(6).also {
                cachedYourTubeWatches = it
            }
        }
        enqueueWrite { writeYourTubeWatchHistoryLocked(updatedSnapshot) }
    }
}
