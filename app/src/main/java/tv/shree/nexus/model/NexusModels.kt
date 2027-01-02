package tv.shree.nexus.model

import java.util.UUID

// Centralized Chrome User-Agent constants shared across ShreeSurf, Live TV, and stream downloaders
object NexusUserAgents {
    const val MOBILE_CHROME =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    const val DESKTOP_CHROME =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
}

// Primary top-level modules shown in the left navigation rail (Live TV leads as primary TV hub)
enum class NavDestination(val title: String, val iconType: String) {
    LIVE_TV("Live TV", "LIVE_TV"),
    VIDEO("Video Player", "VIDEO"),
    YOUTUBE("YourTube", "YOUTUBE"),
    FILES("File Manager", "FILES"),
    BROWSER("ShreeSurf", "BROWSER"),
    SETTINGS("Settings", "SETTINGS")
}

// Surface backdrop mode: layered crystal aurora glass vs deep smoked crystal
enum class ThemeSurfaceStyle(val id: String, val label: String, val subtitle: String) {
    AURORA_GRADIENT("aurora_gradient", "Crystal Aurora", "Luminous liquid-crystal glass over layered atmospheric aurora"),
    SOLID_GLASS("solid_glass", "Smoked Crystal", "Ultra-clean smoked quartz glass with razor-sharp contrast");

    companion object {
        fun fromId(id: String?): ThemeSurfaceStyle = entries.find { it.id == id } ?: AURORA_GRADIENT
    }
}

// Theme vibrance intensity selectable live in Settings -> Appearance
enum class ThemeVibranceMode(val id: String, val label: String, val subtitle: String, val multiplier: Float) {
    SOFT("soft", "Soft", "Subtle restful glow for dim rooms", 0.65f),
    BALANCED("balanced", "Balanced", "Crisp cinema pop with comfortable contrast", 1.0f),
    VIVID("vivid", "Vivid", "Bold jewel-tone radiance for bright TV impact", 1.38f);

    companion object {
        fun fromId(id: String?): ThemeVibranceMode = entries.find { it.id == id } ?: BALANCED
    }
}

// Crystal glass GPU workload tier selectable live in Settings -> Appearance (AUTO adapts to device RAM)
enum class CrystalQualityMode(val id: String, val label: String, val subtitle: String) {
    AUTO("auto", "Auto (RAM Aware)", "Adapts crystal glass refraction & gloss to your TV hardware"),
    LITE("lite", "Lite (1GB TV 60fps)", "Lean glossy crystal glass for rock-solid 60fps TV performance"),
    BALANCED("balanced", "Balanced Crystal", "Full refraction on focused cards, lean idle surfaces"),
    VIVID("vivid", "Vivid Gloss + Glints", "Multi-layer crystal refraction & specular corner glints");

    companion object {
        fun fromId(id: String?): CrystalQualityMode = entries.find { it.id == id } ?: AUTO
    }
}

// Global structural UI layout architectures selectable live in Settings -> Appearance
enum class AppUiStyleMode(val id: String, val label: String, val subtitle: String) {
    TOP_DOCK(
        id = "top_dock",
        label = "Top Bar Stage",
        subtitle = "Floating top bar with full-width canvas, underline tabs & unboxed ledger"
    ),
    OPEN_CANVAS(
        id = "open_canvas",
        label = "Editorial Rail",
        subtitle = "Frameless left text rail with hairline-separated open rows, zero boxes"
    ),
    CINEMA_CLASSIC(
        id = "cinema_classic",
        label = "Classic Cards",
        subtitle = "Traditional left rail with bordered dark glass cards for side-by-side comparison"
    );

    companion object {
        fun fromId(id: String?): AppUiStyleMode = when (id) {
            "top_dock", "pill_glass" -> TOP_DOCK
            "open_canvas" -> OPEN_CANVAS
            "cinema_classic" -> CINEMA_CLASSIC
            else -> TOP_DOCK
        }
    }
}


// Floating sub-sections inside the Video Player module
enum class VideoSubSection(val label: String, val iconType: String) {
    LOCAL_VIDEOS("Videos", "FOLDER"),
    SAVED_STREAMS("Saved Streams", "STREAM"),
    RECENT("Continue Watching", "HISTORY"),
    CAST_URL("Cast & Stream", "CAST")
}

// 9 vibrant crystal dark-cinema themes (60-30-10 rule: frosted smoked crystal + specular rim + crisp high-contrast ink)
enum class NexusThemePreset(
    val id: String,
    val label: String,
    val bgTopHex: Long,
    val bgMidHex: Long,
    val bgBottomHex: Long,
    val solidBgHex: Long,
    val glowHex: Long,
    val tertiaryGlowHex: Long,
    val accentHex: Long,
    val secondaryHex: Long
) {
    // Rich forest black with vivid emerald jade and crisp mint
    EMERALD_GARDEN(
        id = "emerald_garden",
        label = "Emerald Pulse",
        bgTopHex = 0xFF041C16,
        bgMidHex = 0xFF05241E,
        bgBottomHex = 0xFF020B09,
        solidBgHex = 0xFF051310,
        glowHex = 0xFF00C98D,
        tertiaryGlowHex = 0xFF00A8B5,
        accentHex = 0xFF00E5A0,
        secondaryHex = 0xFF5FFFD1
    ),
    // Calm botanical sage & frosted crystal dew inspired by sunlit fern glass
    CRYSTAL_FERN(
        id = "crystal_fern",
        label = "Crystal Fern",
        bgTopHex = 0xFF0C261B,
        bgMidHex = 0xFF143527,
        bgBottomHex = 0xFF05100B,
        solidBgHex = 0xFF0A1D15,
        glowHex = 0xFF3FD89B,
        tertiaryGlowHex = 0xFF7BE8B8,
        accentHex = 0xFF6EF5BD,
        secondaryHex = 0xFFD9FFF0
    ),
    // Arctic deep teal with bright turquoise and violet aurora ribbon
    NORTHERN_AURORA(
        id = "northern_aurora",
        label = "Aurora Borealis",
        bgTopHex = 0xFF041A24,
        bgMidHex = 0xFF10132E,
        bgBottomHex = 0xFF030810,
        solidBgHex = 0xFF06111A,
        glowHex = 0xFF00C9BD,
        tertiaryGlowHex = 0xFF7B61FF,
        accentHex = 0xFF19E6D6,
        secondaryHex = 0xFFA495FF
    ),
    // Deep midnight navy with electric sapphire blue and ice cyan
    OCEAN_GLASS(
        id = "ocean_glass",
        label = "Cobalt Horizon",
        bgTopHex = 0xFF05142E,
        bgMidHex = 0xFF062040,
        bgBottomHex = 0xFF020814,
        solidBgHex = 0xFF050E1E,
        glowHex = 0xFF0088FF,
        tertiaryGlowHex = 0xFF00C8FF,
        accentHex = 0xFF38B6FF,
        secondaryHex = 0xFF7BE8FF
    ),
    // Velvet indigo with rich royal amethyst and soft magenta glow
    AURORA_SLATE(
        id = "aurora_slate",
        label = "Royal Amethyst",
        bgTopHex = 0xFF140929,
        bgMidHex = 0xFF1D0D36,
        bgBottomHex = 0xFF080412,
        solidBgHex = 0xFF0F081E,
        glowHex = 0xFF9333EA,
        tertiaryGlowHex = 0xFFE846B8,
        accentHex = 0xFFB975FF,
        secondaryHex = 0xFFFF82DF
    ),
    // Warm obsidian charcoal with vivid sunset tangerine and honey gold
    TWILIGHT_AMBER(
        id = "twilight_amber",
        label = "Sunset Ember",
        bgTopHex = 0xFF211005,
        bgMidHex = 0xFF29130D,
        bgBottomHex = 0xFF0E0603,
        solidBgHex = 0xFF170B05,
        glowHex = 0xFFFF6B1A,
        tertiaryGlowHex = 0xFFFFB020,
        accentHex = 0xFFFF9240,
        secondaryHex = 0xFFFFD166
    ),
    // Midnight plum with vivid rose-pink neon and electric peach
    ROSE_MIST(
        id = "rose_mist",
        label = "Rose Quartz Neon",
        bgTopHex = 0xFF210918,
        bgMidHex = 0xFF290B20,
        bgBottomHex = 0xFF0E030A,
        solidBgHex = 0xFF170712,
        glowHex = 0xFFFF2E7A,
        tertiaryGlowHex = 0xFFFF7A66,
        accentHex = 0xFFFF5E9F,
        secondaryHex = 0xFFFFA594
    ),
    // Deep wine obsidian with rich cinema ruby crimson and warm coral
    BOTANICAL_JADE(
        id = "botanical_jade",
        label = "Cinema Ruby",
        bgTopHex = 0xFF22070E,
        bgMidHex = 0xFF2B0A14,
        bgBottomHex = 0xFF0E0306,
        solidBgHex = 0xFF18060B,
        glowHex = 0xFFE11D48,
        tertiaryGlowHex = 0xFFFF6A5B,
        accentHex = 0xFFFF4D6D,
        secondaryHex = 0xFFFF9B8A
    ),
    // True deep obsidian black with royal champagne gold and warm platinum
    OBSIDIAN_PLATINUM(
        id = "obsidian_platinum",
        label = "Obsidian Gold",
        bgTopHex = 0xFF14110A,
        bgMidHex = 0xFF0E0E12,
        bgBottomHex = 0xFF040405,
        solidBgHex = 0xFF070709,
        glowHex = 0xFFD99A26,
        tertiaryGlowHex = 0xFF8C9BB0,
        accentHex = 0xFFF7C957,
        secondaryHex = 0xFFE6EDF5
    );

    companion object {
        fun fromId(id: String?): NexusThemePreset =
            entries.find { it.id == id } ?: EMERALD_GARDEN
    }
}

// Dynamic search engine options used when typing non-URL queries in ShreeSurf
enum class SearchEnginePreset(val id: String, val label: String, val searchUrlPrefix: String) {
    DUCKDUCKGO("ddg", "DuckDuckGo", "https://duckduckgo.com/?q="),
    GOOGLE("google", "Google", "https://www.google.com/search?q="),
    STARTPAGE("startpage", "Startpage", "https://www.startpage.com/do/search?q="),
    BING("bing", "Bing", "https://www.bing.com/search?q=");

    companion object {
        fun fromId(id: String?): SearchEnginePreset =
            entries.find { it.id == id } ?: DUCKDUCKGO
    }
}

// Player buffer tuning presets selectable inside the in-player Player Settings sheet
enum class BufferProfile(
    val id: String,
    val label: String,
    val minBufferSec: Int,
    val maxBufferSec: Int,
    val startBufferMs: Int,
    val rebufferMs: Int,
    val bufferSizeMb: Int
) {
    LOW_LATENCY("low_latency", "Fast Start", 2, 30, 800, 1500, 0),
    BALANCED("balanced", "Balanced", 5, 60, 1200, 2200, 64),
    CINEMA("cinema", "Cinema Smooth", 7, 120, 1800, 3200, 128),
    ULTRA("ultra", "Ultra Stream", 10, 240, 2500, 4500, 256);

    companion object {
        fun fromId(id: String?): BufferProfile = entries.find { it.id == id } ?: BALANCED
    }
}

// ExoPlayer codec decoder priority selectable in Player Settings (HW never blocks automatic SW fallback)
enum class DecoderPriority(val id: String, val label: String) {
    HW_FIRST("hw_first", "HW + Fallback"),
    AUTO("auto", "Auto Balanced"),
    SW_FALLBACK("sw_fallback", "Software First");

    companion object {
        fun fromId(id: String?): DecoderPriority = entries.find { it.id == id } ?: AUTO
    }
}

// Real-time on-device OpenGL ES 2.0 Video Enhancement profiles with genuinely distinct look & feel (zero extra data usage)
enum class AiEnhanceMode(
    val id: String,
    val label: String,
    val shortLabel: String,
    val subtitle: String,
    val sharpness: Float,
    val shadowLift: Float,
    val highlightRoll: Float,
    val vibrance: Float,
    val clarity: Float,
    val denoise: Float = 0f,
    val blackDepth: Float = 0f,
    val skinProtect: Float = 0.85f,
    val upscaleBoost: Float = 0.85f,
    val warmth: Float = 0f
) {
    OFF(
        id = "off",
        label = "Off",
        shortLabel = "Off",
        subtitle = "Unprocessed native source video",
        sharpness = 0f,
        shadowLift = 0f,
        highlightRoll = 0f,
        vibrance = 0f,
        clarity = 0f,
        denoise = 0f,
        blackDepth = 0f,
        skinProtect = 0f,
        upscaleBoost = 0f,
        warmth = 0f
    ),
    AI_AUTO(
        id = "ai_auto",
        label = "AI Auto",
        shortLabel = "AI Auto",
        subtitle = "Auto-selects Crisp 4K (<720p), Vivid OLED (720p) or Cinema HDR (1080p+)",
        sharpness = 0.56f,
        shadowLift = 0.16f,
        highlightRoll = 0.34f,
        vibrance = 0.28f,
        clarity = 0.34f,
        denoise = 0.22f,
        blackDepth = 0.24f,
        skinProtect = 0.90f,
        upscaleBoost = 1.05f,
        warmth = 0.03f
    ),
    CINEMA_HDR(
        id = "cinema_hdr",
        label = "Cinema HDR",
        shortLabel = "Cinema HDR",
        subtitle = "Warm theatrical tone curve, silky dark shadows & natural skin tones",
        sharpness = 0.34f,
        shadowLift = 0.10f,
        highlightRoll = 0.56f,
        vibrance = 0.22f,
        clarity = 0.42f,
        denoise = 0.44f,
        blackDepth = 0.30f,
        skinProtect = 0.94f,
        upscaleBoost = 0.80f,
        warmth = 0.10f
    ),
    VIVID_OLED(
        id = "vivid_oled",
        label = "Vivid OLED",
        shortLabel = "Vivid OLED",
        subtitle = "Clean wide-gamut color pop, deep noise-free blacks & cool clarity",
        sharpness = 0.56f,
        shadowLift = 0.10f,
        highlightRoll = 0.36f,
        vibrance = 0.64f,
        clarity = 0.48f,
        denoise = 0.38f,
        blackDepth = 0.32f,
        skinProtect = 0.84f,
        upscaleBoost = 0.96f,
        warmth = -0.01f
    ),
    CRISP_4K(
        id = "crisp_4k",
        label = "Crisp 4K",
        shortLabel = "Crisp 4K",
        subtitle = "Adaptive CAS upscaling with strong dark-block & compression denoise",
        sharpness = 0.92f,
        shadowLift = 0.08f,
        highlightRoll = 0.32f,
        vibrance = 0.12f,
        clarity = 0.24f,
        denoise = 0.64f,
        blackDepth = 0.12f,
        skinProtect = 0.90f,
        upscaleBoost = 1.28f,
        warmth = -0.02f
    ),
    NIGHT_CLARITY(
        id = "night_clarity",
        label = "Night Clarity",
        shortLabel = "Night",
        subtitle = "Silky noise-free dark-scene reveal & warm eye-comfort highlights",
        sharpness = 0.26f,
        shadowLift = 0.48f,
        highlightRoll = 0.72f,
        vibrance = 0.08f,
        clarity = 0.06f,
        denoise = 0.74f,
        blackDepth = 0.0f,
        skinProtect = 0.94f,
        upscaleBoost = 0.65f,
        warmth = 0.09f
    );

    companion object {
        // Resolve current and legacy persisted mode IDs cleanly to the active 6-mode hierarchy
        fun fromId(id: String?): AiEnhanceMode = when (id) {
            "off" -> OFF
            "ai_auto" -> AI_AUTO
            "cinema_hdr", "cinema_clarity" -> CINEMA_HDR
            "vivid_oled", "vivid_hd", "vivid_hdr" -> VIVID_OLED
            "crisp_4k", "super_res", "ultra_crisp", "live_sports" -> CRISP_4K
            "night_clarity", "night_shadow", "night_soft" -> NIGHT_CLARITY
            else -> entries.find { it.id == id } ?: OFF
        }
    }
}

// Hardware-safe native Android AudioEffect DSP profiles (PreEQ + 3-Band Multi-Band Compressor + Excursion Limiter)
enum class AudioEnhanceMode(
    val id: String,
    val label: String,
    val shortLabel: String,
    val subtitle: String,
    val baseGainMb: Int,
    val bassStrength: Short,
    val virtualizerStrength: Short,
    val eqLowMb: Short,
    val eqMidLowMb: Short,
    val eqMidMb: Short,
    val eqMidHighMb: Short,
    val eqHighMb: Short
) {
    OFF(
        id = "off",
        label = "Off",
        shortLabel = "Off",
        subtitle = "100% bit-exact native audio pass-through",
        baseGainMb = 0,
        bassStrength = 0,
        virtualizerStrength = 0,
        eqLowMb = 0,
        eqMidLowMb = 0,
        eqMidMb = 0,
        eqMidHighMb = 0,
        eqHighMb = 0
    ),
    AUTO(
        id = "auto",
        label = "AI Auto",
        shortLabel = "Auto",
        subtitle = "Real-time acoustic AI adapts DSP to live audio",
        baseGainMb = 80,
        bassStrength = 100,
        virtualizerStrength = 0,
        eqLowMb = 80,
        eqMidLowMb = 40,
        eqMidMb = 120,
        eqMidHighMb = 160,
        eqHighMb = 140
    ),
    STUDIO_HIFI(
        id = "studio_hifi",
        label = "Pure Hi-Fi",
        shortLabel = "Hi-Fi",
        subtitle = "Spectrum air restore & balanced studio fidelity (0 dB bloat)",
        baseGainMb = 0,
        bassStrength = 80,
        virtualizerStrength = 0,
        eqLowMb = 40,
        eqMidLowMb = 0,
        eqMidMb = 30,
        eqMidHighMb = 120,
        eqHighMb = 200
    ),
    CINEMA_SURROUND(
        id = "cinema_surround",
        label = "Cinema Surround",
        shortLabel = "Cinema",
        subtitle = "Wide theater soundstage, dynamic punch & clear dialogue",
        baseGainMb = 120,
        bassStrength = 180,
        virtualizerStrength = 0,
        eqLowMb = 160,
        eqMidLowMb = 60,
        eqMidMb = 140,
        eqMidHighMb = 200,
        eqHighMb = 220
    ),
    VOICE_CLARITY(
        id = "voice_clarity",
        label = "Vocal Clarity",
        shortLabel = "Vocal",
        subtitle = "Forward crystal dialogue with zero speaker rattle",
        baseGainMb = 140,
        bassStrength = 0,
        virtualizerStrength = 0,
        eqLowMb = -120,
        eqMidLowMb = 20,
        eqMidMb = 260,
        eqMidHighMb = 280,
        eqHighMb = 100
    ),
    CINEMA_BASS(
        id = "cinema_bass",
        label = "Deep Bass Pro",
        shortLabel = "Bass Pro",
        subtitle = "Tight sub-harmonic punch with excursion protection",
        baseGainMb = 80,
        bassStrength = 300,
        virtualizerStrength = 0,
        eqLowMb = 260,
        eqMidLowMb = 140,
        eqMidMb = 40,
        eqMidHighMb = 120,
        eqHighMb = 160
    ),
    NIGHT_LOUDNESS(
        id = "night_loudness",
        label = "Night Dynamic",
        shortLabel = "Night",
        subtitle = "Soft-limited peaks & whisper clarity for late viewing",
        baseGainMb = 180,
        bassStrength = 0,
        virtualizerStrength = 0,
        eqLowMb = -120,
        eqMidLowMb = 80,
        eqMidMb = 220,
        eqMidHighMb = 200,
        eqHighMb = 80
    );

    companion object {
        // Resolve persisted audio DSP preset safely (maps legacy IDs cleanly)
        fun fromId(id: String?): AudioEnhanceMode = when (id) {
            "dolby_plus" -> CINEMA_SURROUND
            else -> entries.find { it.id == id } ?: OFF
        }
    }
}

// Network-layer adaptive streaming quality caps (fetches lower HLS/DASH chunks directly to prevent data waste)
enum class StreamQualityCap(
    val id: String,
    val label: String,
    val shortLabel: String,
    val subtitle: String,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxBitrateBps: Int
) {
    AUTO("auto", "Auto (Best)", "Auto", "Adaptive bitrate based on Wi-Fi speed", Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE),
    P1080("1080p", "1080p Full HD", "1080p", "Up to Full HD (~4–6 Mbps)", 1920, 1080, 6_500_000),
    P720("720p", "720p HD", "720p", "Crisp HD with moderate data (~2–3 Mbps)", 1280, 720, 3_200_000),
    P540("540p", "540p Balanced", "540p", "Smooth playback & low data (~1.5 Mbps)", 960, 540, 1_800_000),
    P480("480p", "480p Data Saver", "480p", "Saves ~65% data on mobile/hotspot", 854, 480, 1_200_000),
    P360("360p", "360p Low Data", "360p", "Ultra-low bandwidth for weak networks", 640, 360, 750_000);

    companion object {
        fun fromId(id: String?): StreamQualityCap = entries.find { it.id == id } ?: AUTO
    }
}

// Retention / auto-expiry policies for streams downloaded from the Video Player or Saved Streams
enum class DownloadValidity(
    val id: String,
    val label: String,
    val subtitle: String,
    val maxWatches: Int? = null,
    val durationMs: Long? = null
) {
    PERMANENT("permanent", "Permanent", "Keep until you delete it", null, null),
    ONE_WATCH("one_watch", "1 Full Watch", "Auto-delete after watching once", 1, null),
    TWO_WATCHES("two_watches", "2 Full Watches", "Auto-delete after 2 full watches", 2, null),
    ONE_DAY("one_day", "1 Day", "Auto-delete after 24 hours", null, 24L * 3_600_000L),
    THREE_DAYS("three_days", "3 Days", "Auto-delete after 3 days", null, 3L * 24L * 3_600_000L),
    ONE_WEEK("one_week", "1 Week", "Auto-delete after 7 days", null, 7L * 24L * 3_600_000L),
    ONE_MONTH("one_month", "1 Month", "Auto-delete after 30 days", null, 30L * 24L * 3_600_000L);

    companion object {
        fun fromId(id: String?): DownloadValidity = entries.find { it.id == id } ?: ONE_WEEK
    }
}

// Supported user-provided IPTV playlist source formats (zero hardcoded channels)
enum class IptvSourceType(val id: String, val label: String) {
    M3U_URL("m3u_url", "M3U URL"),
    M3U_LOCAL("m3u_local", "Local M3U File"),
    XTREAM("xtream", "Xtream Codes");

    companion object {
        fun fromId(id: String?): IptvSourceType = entries.find { it.id == id } ?: M3U_URL
    }
}

// Saved IPTV playlist/portal configuration added dynamically by the user
data class IptvPlaylistSource(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val typeId: String = IptvSourceType.M3U_URL.id,
    val url: String = "",
    val username: String = "",
    val password: String = "",
    val epgUrl: String = "",
    val localFilePath: String = "",
    val lastChannelCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val type: IptvSourceType get() = IptvSourceType.fromId(typeId)
}

// Single Live TV channel parsed from M3U/M3U8 or Xtream Codes API
data class LiveTvChannel(
    val id: String,
    val name: String,
    val streamUrl: String,
    val groupTitle: String = "General",
    val logoUrl: String = "",
    val tvgId: String = "",
    val headers: Map<String, String> = emptyMap(),
    val sourceId: String = "",
    val channelNumber: Int = 1
)

// Single XMLTV Electronic Program Guide (EPG) schedule slot
data class EpgProgram(
    val channelId: String,
    val title: String,
    val description: String = "",
    val startMs: Long,
    val endMs: Long
) {
    // Compute normalized playback progress (0f..1f) for a currently airing program
    fun progressFraction(nowMs: Long = System.currentTimeMillis()): Float {
        val total = (endMs - startMs).coerceAtLeast(1L)
        return ((nowMs - startMs).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }
}

// Live TV zapping latency & stream stability buffer profiles
enum class LiveTvBufferProfile(
    val id: String,
    val label: String,
    val subtitle: String,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val startBufferMs: Int,
    val rebufferMs: Int
) {
    ULTRA_FAST("ultra_fast", "Ultra-Fast Zap", "Instant channel zapping (6s buffer)", 6_000, 20_000, 600, 1_200),
    BALANCED("balanced", "Balanced Live", "Smooth stream & quick zap (12s buffer)", 12_000, 35_000, 1_000, 2_000),
    ANTI_FREEZE("anti_freeze", "Anti-Freeze", "Extra cushion for weak Wi-Fi (25s buffer)", 25_000, 65_000, 2_000, 3_500);

    companion object {
        fun fromId(id: String?): LiveTvBufferProfile = entries.find { it.id == id } ?: BALANCED
    }
}

// Default video aspect ratio preset for Live TV playback
enum class LiveTvAspectPreset(val id: String, val label: String) {
    FIT("fit", "Fit"),
    FILL("fill", "Fill"),
    ZOOM("zoom", "Zoom");

    companion object {
        fun fromId(id: String?): LiveTvAspectPreset = entries.find { it.id == id } ?: FIT
    }
}

// Custom HTTP User-Agent header presets for IPTV server compatibility
enum class LiveTvUserAgentPreset(val id: String, val label: String, val userAgentValue: String) {
    CHROME_DESKTOP(
        id = "chrome",
        label = "Desktop Web",
        userAgentValue = NexusUserAgents.DESKTOP_CHROME
    ),
    MEDIA_COMPAT(
        id = "media_compat",
        label = "Media Compat",
        userAgentValue = "Lavf/60.16.100"
    ),
    NEXUS_TV(
        id = "nexus_tv",
        label = "ShreeNexus TV",
        userAgentValue = "ShreeNexusTV/1.0 (AndroidTV)"
    );

    companion object {
        fun fromId(id: String?): LiveTvUserAgentPreset = entries.find { it.id == id } ?: CHROME_DESKTOP
    }
}

// Controls whether Live TV waits for user selection or restores the last watched channel on launch
enum class LiveTvStartupMode(val id: String, val label: String, val subtitle: String) {
    MANUAL(
        id = "manual",
        label = "Manual Pick",
        subtitle = "Never auto-play on open; browse freely until you pick a channel"
    ),
    RESUME_PREVIEW(
        id = "resume_preview",
        label = "Resume Preview",
        subtitle = "Restore exact last active channel in the mini-preview pane"
    ),
    INSTANT_FULLSCREEN(
        id = "instant_fullscreen",
        label = "Instant Fullscreen",
        subtitle = "Jump straight into your last watched channel in fullscreen"
    );

    companion object {
        fun fromId(id: String?): LiveTvStartupMode = entries.find { it.id == id } ?: MANUAL
    }
}

// ShreeSurf built-in lightweight in-app proxy tunnel & VPN routing modes (Browser + In-App Streams)
enum class BrowserVpnMode(val id: String, val label: String, val subtitle: String) {
    AUTO_COUNTRY(
        id = "auto_country",
        label = "Auto / Country Relay",
        subtitle = "Lightweight in-app proxy tunnel (ShreeSurf + Live TV/Streams) + WebRTC guard"
    ),
    CUSTOM_PROXY(
        id = "custom_proxy",
        label = "Custom Proxy / Orbot",
        subtitle = "Route ShreeSurf & in-app streams via Orbot (Tor) or custom HTTP/HTTPS/SOCKS5 relay"
    ),
    SYSTEM_VPN(
        id = "system_vpn",
        label = "Device System VPN",
        subtitle = "Verify & launch Android system-wide WireGuard / WARP / OpenVPN tunnel"
    );

    companion object {
        fun fromId(id: String?): BrowserVpnMode = when (id) {
            "smart_doh" -> AUTO_COUNTRY
            else -> entries.find { it.id == id } ?: AUTO_COUNTRY
        }
    }
}

// Browser TV remote surfing mode: Auto engages virtual pointer only on active webpages; D-Pad stays pure spatial nav
enum class BrowserNavMode(val id: String, val label: String, val subtitle: String) {
    AUTO_CURSOR(
        id = "auto_cursor",
        label = "Auto (Cursor / D-Pad)",
        subtitle = "Toolbar & Start Page stay on D-Pad; entering a webpage auto-switches to smooth Virtual Cursor"
    ),
    DPAD_ONLY(
        id = "dpad_only",
        label = "D-Pad Only",
        subtitle = "Complete webpage browsing, link focus & scrolling via TV D-Pad arrows without virtual pointer"
    );

    companion object {
        // Resolve persisted browser control mode ID cleanly with Auto Cursor as default
        fun fromId(id: String?): BrowserNavMode = entries.firstOrNull { it.id == id } ?: AUTO_CURSOR
    }
}

// Global UI Display Scaling range & quantization constants (0.70x..1.30x in 0.05x steps)
const val MIN_DISPLAY_SCALE = 0.70f
const val MAX_DISPLAY_SCALE = 1.30f
const val DISPLAY_SCALE_STEP = 0.05f

/**
 * Snap any raw display scale factor to the nearest 0.05x step within [MIN_DISPLAY_SCALE]..[MAX_DISPLAY_SCALE].
 */
fun quantizeDisplayScale(rawScale: Float): Float {
    val clamped = rawScale.coerceIn(MIN_DISPLAY_SCALE, MAX_DISPLAY_SCALE)
    val stepIndex = kotlin.math.round((clamped - MIN_DISPLAY_SCALE) / DISPLAY_SCALE_STEP).toInt()
    return (MIN_DISPLAY_SCALE + stepIndex * DISPLAY_SCALE_STEP).coerceIn(MIN_DISPLAY_SCALE, MAX_DISPLAY_SCALE)
}

// Global UI Display Scaling preset (0.8x Compact, 1x Normal, 1.2x Large, Custom 0.70x..1.30x)
enum class DisplayScalePreset(
    val id: String,
    val label: String,
    val factor: Float
) {
    SMALL("small", "0.8x", 0.80f),
    NORMAL("normal", "1x", 1.00f),
    LARGE("large", "1.2x", 1.20f),
    CUSTOM("custom", "Custom", 1.00f);

    companion object {
        fun fromId(id: String?): DisplayScalePreset = entries.firstOrNull { it.id == id } ?: NORMAL

        /**
         * Resolve the matching named preset for a quantized scale factor, or [CUSTOM] if between presets.
         */
        fun matchingPresetFor(scale: Float): DisplayScalePreset {
            val snapped = quantizeDisplayScale(scale)
            return when {
                kotlin.math.abs(snapped - SMALL.factor) < 0.01f -> SMALL
                kotlin.math.abs(snapped - NORMAL.factor) < 0.01f -> NORMAL
                kotlin.math.abs(snapped - LARGE.factor) < 0.01f -> LARGE
                else -> CUSTOM
            }
        }
    }
}

// Live in-app proxy relay node with verified HTTPS reachability & latency (ms)
data class VpnServerNode(
    val id: String,
    val countryCode: String,
    val countryName: String,
    val flag: String,
    val host: String,
    val port: Int,
    val protocol: String = "HTTP",
    val pingMs: Int = -1,
    val reachable: Boolean = false
) {
    val proxyRule: String
        get() = when (protocol.uppercase()) {
            "SOCKS5" -> "socks5://$host:$port"
            "HTTPS" -> "https://$host:$port"
            else -> "http://$host:$port"
        }
}

// Verified public exit IP & geolocation returned by real probe through the active tunnel
data class VpnExitInfo(
    val ip: String,
    val countryCode: String,
    val locationLabel: String = "",
    val latencyMs: Int = -1,
    val viaTunnel: Boolean = false
)

// Corner anchor options for the optional floating in-app Mini Pop-Up Player
enum class PipCorner(val id: String, val label: String) {
    TOP_START("top_start", "Top Left"),
    TOP_END("top_end", "Top Right"),
    BOTTOM_START("bottom_start", "Bottom Left"),
    BOTTOM_END("bottom_end", "Bottom Right");

    companion object {
        fun fromId(id: String?): PipCorner = entries.firstOrNull { it.id == id } ?: BOTTOM_END
    }
}

// Relay sorting options inside ShreeVPN (auto ping-based by default)
enum class VpnSortOption(val id: String, val label: String, val subtitle: String) {
    PING_ASC("ping_asc", "Ping (Lowest First)", "Sort live verified nodes by fastest round-trip latency"),
    ONLINE_FIRST("online_first", "Online Relays First", "Keep active relays on top sorted by ping, then offline"),
    COUNTRY_ASC("country_asc", "Country (A → Z)", "Alphabetical by country name"),
    COUNTRY_DESC("country_desc", "Country (Z → A)", "Reverse alphabetical by country name");

    companion object {
        fun fromId(id: String?): VpnSortOption = entries.firstOrNull { it.id == id } ?: PING_ASC
    }
}

// Customizable D-Pad & hardware media remote actions during Live TV Fullscreen playback
enum class LiveTvRemoteAction(val id: String, val label: String, val subtitle: String) {
    CHANNEL_UP("channel_up", "Next Channel", "Zap forward to the next channel"),
    CHANNEL_DOWN("channel_down", "Previous Channel", "Zap back to the previous channel"),
    PLAY_PAUSE("play_pause", "Play / Pause", "Toggle Live stream pause/resume"),
    TIMESHIFT_BACK("timeshift_back", "Rewind Timeshift", "Jump back inside the live DVR buffer"),
    TIMESHIFT_FORWARD("timeshift_forward", "Forward Timeshift", "Catch up toward the live broadcast edge"),
    OPEN_GUIDE("open_guide", "Channel List / Guide", "Open the fullscreen quick channel switcher"),
    OPEN_EPG("open_epg", "TV Guide (EPG)", "Open the electronic program guide drawer"),
    SHOW_OSD("show_osd", "Show Controls (OSD)", "Reveal channel banner & quick actions"),
    TOGGLE_FAVORITE("toggle_favorite", "Toggle Favorite", "Add or remove current channel from favorites"),
    RELOAD_STREAM("reload_stream", "Reload Channel", "Reconnect & clear temporary buffer stalls"),
    SYSTEM_PIP("system_pip", "System PiP Mode", "Shrink Live TV into Android Picture-in-Picture"),
    NONE("none", "Disabled", "Do nothing when this button is pressed");

    companion object {
        fun fromId(id: String?, fallback: LiveTvRemoteAction): LiveTvRemoteAction =
            entries.firstOrNull { it.id == id } ?: fallback
    }
}

// Customizable D-Pad & hardware media remote actions during Media3 Video Player Fullscreen playback
enum class PlayerRemoteAction(val id: String, val label: String, val subtitle: String) {
    PLAY_PAUSE("play_pause", "Play / Pause", "Pause or resume current video playback"),
    SEEK_BACK("seek_back", "Seek Backward", "Rewind by your configured seek step"),
    SEEK_FORWARD("seek_forward", "Seek Forward", "Fast-forward by your configured seek step"),
    SHOW_CONTROLS("show_controls", "Show Controls", "Reveal the cinema playback bar & timeline"),
    PLAYBACK_TOOLS("playback_tools", "Playback Tools", "Open speed, aspect, zoom, and tools drawer"),
    AUDIO_TRACKS("audio_tracks", "Audio Tracks", "Switch spoken audio languages"),
    SUBTITLES("subtitles", "Subtitles", "Pick or adjust subtitle tracks"),
    BRIGHTNESS_CONTROL("brightness_control", "Brightness Panel", "Adjust fullscreen screen brightness"),
    AI_ENHANCE_TOGGLE("ai_enhance_toggle", "Cycle AI Enhance", "Toggle AI Video Enhancement on or off"),
    SYSTEM_PIP("system_pip", "System PiP Mode", "Enter Android OS Picture-in-Picture window"),
    MINI_POPUP("mini_popup", "Mini Pop-Up Player", "Dock video into an in-app corner mini player"),
    NONE("none", "Disabled", "Do nothing when this button is pressed");

    companion object {
        fun fromId(id: String?, fallback: PlayerRemoteAction): PlayerRemoteAction =
            entries.firstOrNull { it.id == id } ?: fallback
    }
}

// Persisted user configuration across layout, theme, surface style, shield, cursor, AI+ enhance, VPN, Experiments, and ExoPlayer tuning
data class NexusSettingsState(
    val sidebarRatio: Float = CompiledSettingDefaults.sidebarRatio,
    val autoHideSidebarInFullscreen: Boolean = CompiledSettingDefaults.autoHideSidebarInFullscreen,
    val themePresetId: String = CompiledSettingDefaults.themePresetId,
    val themeSurfaceStyleId: String = CompiledSettingDefaults.themeSurfaceStyleId,
    val themeVibranceModeId: String = ThemeVibranceMode.BALANCED.id,
    val crystalQualityModeId: String = CrystalQualityMode.AUTO.id,
    val appUiStyleModeId: String = AppUiStyleMode.TOP_DOCK.id,
    val showLivePlayerStats: Boolean = false,
    val oledBlackMode: Boolean = false,
    val dynamicAmbientTint: Boolean = true,
    val searchEngineId: String = CompiledSettingDefaults.searchEngineId,
    val shieldEnabled: Boolean = CompiledSettingDefaults.shieldEnabled,
    val aggressiveAdBlock: Boolean = false,
    val popupBlockEnabled: Boolean = CompiledSettingDefaults.popupBlockEnabled,
    val elementBlockMode: Boolean = false,
    val virtualCursorEnabled: Boolean = CompiledSettingDefaults.virtualCursorEnabled,
    val browserNavModeId: String = CompiledSettingDefaults.browserNavModeId,
    val cursorSpeed: Float = CompiledSettingDefaults.cursorSpeed,
    val aiEnhanceEnabled: Boolean = CompiledSettingDefaults.aiEnhanceEnabled,
    val aiEnhanceModeId: String = CompiledSettingDefaults.aiEnhanceModeId,
    val aiEnhanceStrength: Float = 1.0f,
    val dialogueBoostEnabled: Boolean = CompiledSettingDefaults.dialogueBoostEnabled,
    val audioEnhanceModeId: String = CompiledSettingDefaults.audioEnhanceModeId,
    val audioBoostDb: Int = 0,
    val streamQualityCapId: String = CompiledSettingDefaults.streamQualityCapId,
    val desktopUserAgent: Boolean = CompiledSettingDefaults.desktopUserAgent,
    // In-player ExoPlayer buffer, decoder, seek, subtitle & fullscreen brightness preferences
    val minBufferSec: Int = 5,
    val maxBufferSec: Int = 60,
    val startBufferMs: Int = 1200,
    val rebufferMs: Int = 2200,
    val bufferSizeMb: Int = 0,
    val seekStepSec: Int = 10,
    val decoderPriorityId: String = DecoderPriority.AUTO.id,
    val subtitleScale: Float = 1.05f,
    val autoResumeEnabled: Boolean = true,
    val fullscreenBrightness: Float = -1f,
    // Live TV custom module settings (startup mode, timeshift buffer, decoder, aspect, reconnect, mini-preview, OSD & UA)
    val liveTvBufferProfileId: String = LiveTvBufferProfile.BALANCED.id,
    val liveTvAspectPresetId: String = LiveTvAspectPreset.FIT.id,
    val liveTvDecoderPriorityId: String = DecoderPriority.AUTO.id,
    val liveTvUserAgentId: String = LiveTvUserAgentPreset.CHROME_DESKTOP.id,
    val liveTvStartupModeId: String = LiveTvStartupMode.MANUAL.id,
    val liveTvTimeshiftMinutes: Int = 10,
    val liveTvDirectFullscreenOnSelect: Boolean = false,
    val liveTvAutoReconnect: Boolean = true,
    val liveTvAutoSkipDead: Boolean = true,
    val audioLoudnessNormEnabled: Boolean = false,
    val liveTvLoadTimeoutSec: Int = CompiledSettingDefaults.liveTvLoadTimeoutSec,
    val liveTvMaxAutoRetries: Int = CompiledSettingDefaults.liveTvMaxAutoRetries,
    val liveTvAutoRetryDelaySec: Int = CompiledSettingDefaults.liveTvAutoRetryDelaySec,
    val liveTvAutoPlayLast: Boolean = false,
    val liveTvMiniPreviewEnabled: Boolean = true,
    val liveTvOsdTimeoutSec: Int = 5,
    val liveTvShowChannelNumbers: Boolean = true,
    val liveTvLastSourceId: String = "",
    val liveTvLastChannelUrl: String = "",
    val liveTvLastChannelName: String = "",
    val liveTvLastCategory: String = "All",
    // Experiments (OFF by default — zero impact on standard playback unless explicitly enabled)
    val transcoderEnabled: Boolean = CompiledSettingDefaults.transcoderEnabled,
    val transcoderServerUrl: String = "",
    val transcoderAccessToken: String = "",
    // ShreeSurf Browser VPN & Per-Bookmark Privacy Tunnel configuration
    val browserVpnEnabled: Boolean = false,
    val browserVpnModeId: String = BrowserVpnMode.AUTO_COUNTRY.id,
    val browserVpnCountryCode: String = "AUTO",
    val browserVpnProxyHost: String = "127.0.0.1",
    val browserVpnProxyPort: Int = 8118,
    val browserVpnAutoBookmarks: Boolean = false,
    val browserVpnBlockWebRtc: Boolean = true,
    val browserBlockThirdPartyRedirects: Boolean = true,
    // Android TV Leanback UI & D-Pad Navigation preferences
    val tvUiModeId: String = CompiledSettingDefaults.tvUiModeId,
    val leanbackAutoCollapseRail: Boolean = CompiledSettingDefaults.leanbackAutoCollapseRail,
    val leanbackOverscanSafeArea: Boolean = CompiledSettingDefaults.leanbackOverscanSafeArea,
    val leanbackShowRemoteHints: Boolean = CompiledSettingDefaults.leanbackShowRemoteHints,
    // Global UI Display Scaling preset & custom factor (0.8x, 1x, 1.2x, or Custom 0.70x..1.30x in 0.05 steps)
    val displayScalePresetId: String = CompiledSettingDefaults.displayScalePresetId,
    val customDisplayScale: Float = CompiledSettingDefaults.customDisplayScale,
    // Global UI Icon Rendering Style (Colourful Gradients, Smart Focus Glow, or Normal single-color tint)
    val uiIconStyleId: String = CompiledSettingDefaults.uiIconStyleId,
    // Live TV Hub Layout Mode (Cinema Stage, Ambient Curtain, Zen 2-Pane, Classic 3-Column)
    val liveTvUiModeId: String = CompiledSettingDefaults.liveTvUiModeId,
    // Browser RAM & Long-Term Storage Hygiene controls (strictly capped tabs + safe cache cleanup keeping logins)
    val browserMaxTabs: Int = CompiledSettingDefaults.browserMaxTabs,
    val browserAutoCleanCache: Boolean = CompiledSettingDefaults.browserAutoCleanCache,
    val browserPauseInactiveTabs: Boolean = CompiledSettingDefaults.browserPauseInactiveTabs,
    val sidebarAnimateLogo: Boolean = CompiledSettingDefaults.sidebarAnimateLogo,
    // In-app GitHub Releases APK updater & background AdBlock/IPTV auto-sync preferences
    val githubReleaseRepo: String = tv.shree.nexus.BuildConfig.DEFAULT_GITHUB_REPO,
    val joinBetaUpdates: Boolean = CompiledSettingDefaults.joinBetaUpdates,
    val autoCheckAppUpdates: Boolean = CompiledSettingDefaults.autoCheckAppUpdates,
    val skippedUpdateTag: String = "",
    val autoSyncContentLists: Boolean = CompiledSettingDefaults.autoSyncContentLists,
    val contentSyncIntervalHours: Int = CompiledSettingDefaults.contentSyncIntervalHours,
    val contentSyncWifiOnly: Boolean = CompiledSettingDefaults.contentSyncWifiOnly,
    // YourTube Workspace Mode + decoupled companion extension repos (Option B: kept strictly separate from main releases)
    val youtubeModeId: String = CompiledSettingDefaults.youtubeModeId,
    val smartTubeChannelId: String = CompiledSettingDefaults.smartTubeChannelId,
    val mediaPluginRepo: String = CompiledSettingDefaults.mediaPluginRepo,
    val savedPluginRepos: List<String> = listOf(CompiledSettingDefaults.mediaPluginRepo),
    // Android OS Picture-in-Picture & Optional In-App Mini Pop-Up Player preferences
    val pipAutoEnterOnHome: Boolean = CompiledSettingDefaults.pipAutoEnterOnHome,
    val videoMiniPopupEnabled: Boolean = CompiledSettingDefaults.videoMiniPopupEnabled,
    val pipCornerId: String = CompiledSettingDefaults.pipCornerId,
    val liveTvPipOnHome: Boolean = CompiledSettingDefaults.liveTvPipOnHome,
    // ShreeVPN ping sorting & auto-ping preferences
    val browserVpnSortId: String = VpnSortOption.PING_ASC.id,
    val browserVpnAutoPingOnOpen: Boolean = true,
    // Customizable Live TV Fullscreen remote key bindings
    val liveKeyUpId: String = CompiledSettingDefaults.liveKeyUpId,
    val liveKeyDownId: String = CompiledSettingDefaults.liveKeyDownId,
    val liveKeyLeftId: String = CompiledSettingDefaults.liveKeyLeftId,
    val liveKeyRightId: String = CompiledSettingDefaults.liveKeyRightId,
    val liveKeyOkId: String = CompiledSettingDefaults.liveKeyOkId,
    val liveKeyMenuId: String = CompiledSettingDefaults.liveKeyMenuId,
    val liveKeyChannelUpId: String = CompiledSettingDefaults.liveKeyChannelUpId,
    val liveKeyChannelDownId: String = CompiledSettingDefaults.liveKeyChannelDownId,
    val liveKeyPlayPauseId: String = CompiledSettingDefaults.liveKeyPlayPauseId,
    val liveKeyRewindId: String = CompiledSettingDefaults.liveKeyRewindId,
    val liveKeyFastForwardId: String = CompiledSettingDefaults.liveKeyFastForwardId,
    // Customizable Media3 Video Player Fullscreen remote key bindings
    val playerKeyLeftId: String = CompiledSettingDefaults.playerKeyLeftId,
    val playerKeyRightId: String = CompiledSettingDefaults.playerKeyRightId,
    val playerKeyUpId: String = CompiledSettingDefaults.playerKeyUpId,
    val playerKeyDownId: String = CompiledSettingDefaults.playerKeyDownId,
    val playerKeyOkId: String = CompiledSettingDefaults.playerKeyOkId,
    val playerKeyMenuId: String = CompiledSettingDefaults.playerKeyMenuId,
    val playerKeyPlayPauseId: String = CompiledSettingDefaults.playerKeyPlayPauseId,
    val playerKeyRewindId: String = CompiledSettingDefaults.playerKeyRewindId,
    val playerKeyFastForwardId: String = CompiledSettingDefaults.playerKeyFastForwardId
) {
    companion object {
        /**
         * Build a fresh settings state hydrated strictly from compile-time DEFAULT_SETTINGS.txt,
         * optionally preserving the user's last tuned Live TV channel/category metadata.
         */
        fun fromCompiledDefaults(preservingHistoryFrom: NexusSettingsState? = null): NexusSettingsState =
            NexusSettingsState(
                liveTvLastSourceId = preservingHistoryFrom?.liveTvLastSourceId.orEmpty(),
                liveTvLastChannelUrl = preservingHistoryFrom?.liveTvLastChannelUrl.orEmpty(),
                liveTvLastChannelName = preservingHistoryFrom?.liveTvLastChannelName.orEmpty(),
                liveTvLastCategory = preservingHistoryFrom?.liveTvLastCategory ?: "All"
            )
    }

    val theme: NexusThemePreset get() = NexusThemePreset.fromId(themePresetId)
    val surfaceStyle: ThemeSurfaceStyle get() = ThemeSurfaceStyle.fromId(themeSurfaceStyleId)
    val vibranceMode: ThemeVibranceMode get() = ThemeVibranceMode.fromId(themeVibranceModeId)
    val crystalQualityMode: CrystalQualityMode get() = CrystalQualityMode.fromId(crystalQualityModeId)
    val appUiStyleMode: AppUiStyleMode get() = AppUiStyleMode.fromId(appUiStyleModeId)
    val searchEngine: SearchEnginePreset get() = SearchEnginePreset.fromId(searchEngineId)
    val browserNavMode: BrowserNavMode get() = BrowserNavMode.fromId(browserNavModeId)
    val decoderPriority: DecoderPriority get() = DecoderPriority.fromId(decoderPriorityId)
    val effectiveAiEnhanceMode: AiEnhanceMode
        get() = if (!aiEnhanceEnabled) AiEnhanceMode.OFF else AiEnhanceMode.fromId(aiEnhanceModeId)
    val audioEnhanceMode: AudioEnhanceMode
        get() = AudioEnhanceMode.fromId(audioEnhanceModeId)
    val streamQualityCap: StreamQualityCap get() = StreamQualityCap.fromId(streamQualityCapId)
    val liveTvBufferProfile: LiveTvBufferProfile get() = LiveTvBufferProfile.fromId(liveTvBufferProfileId)
    val liveTvAspectPreset: LiveTvAspectPreset get() = LiveTvAspectPreset.fromId(liveTvAspectPresetId)
    val liveTvDecoderPriority: DecoderPriority get() = DecoderPriority.fromId(liveTvDecoderPriorityId)
    val liveTvUserAgent: LiveTvUserAgentPreset get() = LiveTvUserAgentPreset.fromId(liveTvUserAgentId)
    val liveTvStartupMode: LiveTvStartupMode get() = LiveTvStartupMode.fromId(liveTvStartupModeId)
    val browserVpnMode: BrowserVpnMode get() = BrowserVpnMode.fromId(browserVpnModeId)
    val tvUiMode: TvUiMode get() = TvUiMode.fromId(tvUiModeId)
    val displayScalePreset: DisplayScalePreset get() = DisplayScalePreset.fromId(displayScalePresetId)
    val effectiveDisplayScale: Float
        get() = when (displayScalePreset) {
            DisplayScalePreset.SMALL -> DisplayScalePreset.SMALL.factor
            DisplayScalePreset.NORMAL -> DisplayScalePreset.NORMAL.factor
            DisplayScalePreset.LARGE -> DisplayScalePreset.LARGE.factor
            DisplayScalePreset.CUSTOM -> quantizeDisplayScale(customDisplayScale)
        }
    val uiIconStyle: UiIconStyle get() = UiIconStyle.fromId(uiIconStyleId)
    val liveTvUiMode: LiveTvUiMode get() = LiveTvUiMode.fromId(liveTvUiModeId)
    val yourTubeMode: YourTubeMode get() = YourTubeMode.fromId(youtubeModeId)
    val youtubeMode: YourTubeMode get() = yourTubeMode
    val smartTubeChannel: SmartTubeChannel get() = SmartTubeChannel.fromId(smartTubeChannelId)
    val pipCorner: PipCorner get() = PipCorner.fromId(pipCornerId)
    val browserVpnSort: VpnSortOption get() = VpnSortOption.fromId(browserVpnSortId)

    val liveKeyUp: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyUpId, LiveTvRemoteAction.CHANNEL_UP)
    val liveKeyDown: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyDownId, LiveTvRemoteAction.CHANNEL_DOWN)
    val liveKeyLeft: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyLeftId, LiveTvRemoteAction.OPEN_GUIDE)
    val liveKeyRight: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyRightId, LiveTvRemoteAction.SHOW_OSD)
    val liveKeyOk: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyOkId, LiveTvRemoteAction.SHOW_OSD)
    val liveKeyMenu: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyMenuId, LiveTvRemoteAction.OPEN_EPG)
    val liveKeyChannelUp: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyChannelUpId, LiveTvRemoteAction.CHANNEL_UP)
    val liveKeyChannelDown: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyChannelDownId, LiveTvRemoteAction.CHANNEL_DOWN)
    val liveKeyPlayPause: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyPlayPauseId, LiveTvRemoteAction.PLAY_PAUSE)
    val liveKeyRewind: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyRewindId, LiveTvRemoteAction.TIMESHIFT_BACK)
    val liveKeyFastForward: LiveTvRemoteAction get() = LiveTvRemoteAction.fromId(liveKeyFastForwardId, LiveTvRemoteAction.TIMESHIFT_FORWARD)

    val playerKeyLeft: PlayerRemoteAction get() = PlayerRemoteAction.fromId(playerKeyLeftId, PlayerRemoteAction.SEEK_BACK)
    val playerKeyRight: PlayerRemoteAction get() = PlayerRemoteAction.fromId(playerKeyRightId, PlayerRemoteAction.SEEK_FORWARD)
    val playerKeyUp: PlayerRemoteAction get() = PlayerRemoteAction.fromId(playerKeyUpId, PlayerRemoteAction.SHOW_CONTROLS)
    val playerKeyDown: PlayerRemoteAction get() = PlayerRemoteAction.fromId(playerKeyDownId, PlayerRemoteAction.SHOW_CONTROLS)
    val playerKeyOk: PlayerRemoteAction get() = PlayerRemoteAction.fromId(playerKeyOkId, PlayerRemoteAction.PLAY_PAUSE)
    val playerKeyMenu: PlayerRemoteAction get() = PlayerRemoteAction.fromId(playerKeyMenuId, PlayerRemoteAction.PLAYBACK_TOOLS)
    val playerKeyPlayPause: PlayerRemoteAction get() = PlayerRemoteAction.fromId(playerKeyPlayPauseId, PlayerRemoteAction.PLAY_PAUSE)
    val playerKeyRewind: PlayerRemoteAction get() = PlayerRemoteAction.fromId(playerKeyRewindId, PlayerRemoteAction.SEEK_BACK)
    val playerKeyFastForward: PlayerRemoteAction get() = PlayerRemoteAction.fromId(playerKeyFastForwardId, PlayerRemoteAction.SEEK_FORWARD)

    fun withResetLiveTvKeys(): NexusSettingsState = copy(
        liveKeyUpId = CompiledSettingDefaults.liveKeyUpId,
        liveKeyDownId = CompiledSettingDefaults.liveKeyDownId,
        liveKeyLeftId = CompiledSettingDefaults.liveKeyLeftId,
        liveKeyRightId = CompiledSettingDefaults.liveKeyRightId,
        liveKeyOkId = CompiledSettingDefaults.liveKeyOkId,
        liveKeyMenuId = CompiledSettingDefaults.liveKeyMenuId,
        liveKeyChannelUpId = CompiledSettingDefaults.liveKeyChannelUpId,
        liveKeyChannelDownId = CompiledSettingDefaults.liveKeyChannelDownId,
        liveKeyPlayPauseId = CompiledSettingDefaults.liveKeyPlayPauseId,
        liveKeyRewindId = CompiledSettingDefaults.liveKeyRewindId,
        liveKeyFastForwardId = CompiledSettingDefaults.liveKeyFastForwardId
    )

    fun withResetPlayerKeys(): NexusSettingsState = copy(
        playerKeyLeftId = CompiledSettingDefaults.playerKeyLeftId,
        playerKeyRightId = CompiledSettingDefaults.playerKeyRightId,
        playerKeyUpId = CompiledSettingDefaults.playerKeyUpId,
        playerKeyDownId = CompiledSettingDefaults.playerKeyDownId,
        playerKeyOkId = CompiledSettingDefaults.playerKeyOkId,
        playerKeyMenuId = CompiledSettingDefaults.playerKeyMenuId,
        playerKeyPlayPauseId = CompiledSettingDefaults.playerKeyPlayPauseId,
        playerKeyRewindId = CompiledSettingDefaults.playerKeyRewindId,
        playerKeyFastForwardId = CompiledSettingDefaults.playerKeyFastForwardId
    )

    /**
     * One-tap safe playback reset: turns off video/audio processing filters and restores
     * hardware-auto balanced decoder and buffer settings without touching theme, IPTV, or browser logins.
     */
    fun withSafeVideoAudioReset(): NexusSettingsState = copy(
        aiEnhanceEnabled = false,
        aiEnhanceModeId = AiEnhanceMode.OFF.id,
        aiEnhanceStrength = 1.0f,
        audioEnhanceModeId = AudioEnhanceMode.OFF.id,
        dialogueBoostEnabled = false,
        audioBoostDb = 0,
        audioLoudnessNormEnabled = false,
        decoderPriorityId = DecoderPriority.AUTO.id,
        liveTvDecoderPriorityId = DecoderPriority.AUTO.id,
        liveTvBufferProfileId = LiveTvBufferProfile.BALANCED.id,
        minBufferSec = 5,
        maxBufferSec = 60,
        startBufferMs = 1200,
        rebufferMs = 2200,
        bufferSizeMb = 0
    )
}

// YourTube Hub execution architecture selectable live in Settings -> YourTube Mode
enum class YourTubeMode(
    val id: String,
    val label: String,
    val subtitle: String
) {
    SMARTTUBE_HYBRID(
        id = "smarttube_hybrid",
        label = "SmartTube Hub (0 MB RAM)",
        subtitle = "Zero extra RAM — browse channels & search here, launch 4K ad-free SmartTube + auto-updates"
    ),
    IN_APP_DEX(
        id = "in_app_dex",
        label = "In-App Engine (~15 MB RAM)",
        subtitle = "Auto-synced NewPipeExtractor .dex plugin — plays inside ShreeNexus Cinema Player + AI Enhance"
    );

    companion object {
        fun fromId(id: String?): YourTubeMode = entries.firstOrNull { it.id == id } ?: SMARTTUBE_HYBRID
    }
}
typealias YouTubeMode = YourTubeMode

// Official SmartTube GitHub Release channel for companion install/auto-update checks
enum class SmartTubeChannel(
    val id: String,
    val label: String,
    val primaryPackageName: String
) {
    STABLE("stable", "Stable", "org.smarttube.stable"),
    BETA("beta", "Beta", "com.liskovsoft.smarttubetv.beta");

    companion object {
        fun fromId(id: String?): SmartTubeChannel = entries.firstOrNull { it.id == id } ?: STABLE
    }
}

// User-pinned YourTube channel stored cleanly for zero-RAM official RSS feeds
data class YourTubeChannelPin(
    val channelId: String,
    val title: String,
    val handle: String = "",
    val addedAtMs: Long = System.currentTimeMillis()
)
typealias YouTubeChannelPin = YourTubeChannelPin

// Lightweight YourTube video card item returned by RSS feeds, public search, or dynamic .dex extractor
data class YourTubeVideoItem(
    val videoId: String,
    val title: String,
    val channelName: String,
    val channelId: String = "",
    val publishedLabel: String = "",
    val durationLabel: String = "",
    val thumbnailUrl: String = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
    val lastPositionMs: Long = 0L,
    val durationMs: Long = 0L
) {
    val watchUrl: String get() = "https://www.youtube.com/watch?v=$videoId"
}
typealias YouTubeVideoItem = YourTubeVideoItem

// Creative Live TV Workspace UI Layouts selectable live in Main Settings & Live TV Settings
enum class LiveTvUiMode(
    val id: String,
    val label: String,
    val subtitle: String
) {
    CINEMA_STAGE("cinema_stage", "Cinema Stage", "Top frameless live stage + floating horizontal channel ribbon"),
    GLASS_CURTAIN("glass_curtain", "Ambient Curtain", "Full-bleed live TV with auto-fading frosted glass channel curtain"),
    ZEN_TWO_PANE("zen_two_pane", "Zen 2-Pane", "Top category bar, clean channel stack & ambient theater preview"),
    CLASSIC_SPLIT("classic_split", "Classic 3-Col", "Traditional 3-column Categories, Channels & Mini-Preview");

    companion object {
        fun fromId(id: String?): LiveTvUiMode = entries.firstOrNull { it.id == id } ?: CINEMA_STAGE
    }
}

// Global UI Icon Style selectable live in Main Settings
enum class UiIconStyle(
    val id: String,
    val label: String,
    val subtitle: String
) {
    COLORFUL_GRADIENTS("colorful", "Colourful Gradients", "Multi-color gradient icons across all menus"),
    SMART_FOCUS("smart_focus", "Smart Focus Glow", "Colourful sidebar; action icons glow on focus"),
    NORMAL("normal", "Normal", "Clean single-color icons matching active theme");

    companion object {
        fun fromId(id: String?): UiIconStyle = entries.firstOrNull { it.id == id } ?: COLORFUL_GRADIENTS
    }
}

// Android TV Leanback UI mode: Auto-detect TV devices, force Leanback 10-foot UI, or keep Classic Split UI
enum class TvUiMode(
    val id: String,
    val label: String,
    val subtitle: String
) {
    AUTO("auto", "Auto (TV Detect)", "Leanback on Android TV, Classic on touch devices"),
    LEANBACK("leanback", "Leanback TV", "Collapsible icon rail, cinema swimlanes & D-Pad focus"),
    STANDARD("standard", "Classic Split", "Fixed split sidebar & touch-friendly folder grid");

    companion object {
        fun fromId(id: String?): TvUiMode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

// User-saved Speed Dial bookmark item for the ShreeSurf start dashboard (supports per-bookmark VPN routing)
data class BrowserBookmark(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val useVpn: Boolean = false
)

// Browsing history record with title, URL, and timestamp
data class BrowserHistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val timestamp: Long = System.currentTimeMillis()
)

// Represents a single browser tab state inside ShreeSurf
data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "ShreeSurf Start",
    val url: String = START_PAGE_URL
) {
    companion object {
        const val START_PAGE_URL = "shreesurf://start"
    }
}

// Valid playable stream captured in real time by StreamRadar
data class DetectedMedia(
    val url: String,
    val title: String,
    val format: String,
    val headers: Map<String, String> = emptyMap(),
    val host: String = "",
    val sizeLabel: String = "",
    val detectedAt: Long = System.currentTimeMillis(),
    val originPageUrl: String = "",
    val telegramSourceUrl: String = ""
)

// Stream bookmarked from ShreeSurf into the Video Player's Saved Streams queue with optional thumbnail preview
data class SavedStream(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val format: String = "STREAM",
    val headers: Map<String, String> = emptyMap(),
    val savedAt: Long = System.currentTimeMillis(),
    val originPageUrl: String = "",
    val telegramSourceUrl: String = "",
    val thumbnailPath: String = ""
)

// Offline downloaded stream file tracked with smart watch-count or time-based retention
data class DownloadedStreamRecord(
    val id: String = UUID.randomUUID().toString(),
    val sourceUrl: String,
    val localFilePath: String,
    val title: String,
    val format: String = "MP4",
    val validityId: String = DownloadValidity.ONE_WEEK.id,
    val downloadedAt: Long = System.currentTimeMillis(),
    val expiresAt: Long? = null,
    val maxWatches: Int? = null,
    val completedWatches: Int = 0,
    val fileSizeBytes: Long = 0L
) {
    val validity: DownloadValidity get() = DownloadValidity.fromId(validityId)

    // Check whether this offline copy has passed its time limit or watch quota
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (expiresAt != null && nowMs >= expiresAt) return true
        if (maxWatches != null && completedWatches >= maxWatches) return true
        return false
    }

    // Format concise human-readable remaining validity tag (e.g. "Permanent", "1 watch left", "6d left")
    fun remainingLabel(nowMs: Long = System.currentTimeMillis()): String {
        if (maxWatches != null) {
            val left = (maxWatches - completedWatches).coerceAtLeast(0)
            return if (left == 1) "1 watch left" else "$left watches left"
        }
        if (expiresAt != null) {
            val remMs = (expiresAt - nowMs).coerceAtLeast(0L)
            val hrs = remMs / 3_600_000L
            return when {
                hrs >= 48L -> "${hrs / 24L}d left"
                hrs >= 1L -> "${hrs}h left"
                else -> "${(remMs / 60_000L).coerceAtLeast(1L)}m left"
            }
        }
        return "Permanent"
    }
}

// Playback resume record saved for Continue Watching
data class WatchHistoryItem(
    val uri: String,
    val title: String,
    val format: String = "VIDEO",
    val headers: Map<String, String> = emptyMap(),
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val originPageUrl: String = "",
    val telegramSourceUrl: String = ""
)

// Selectable resolution variant (e.g. YouTube 2160p/1440p/1080p/720p/480p/360p/240p/144p)
data class VideoQualityVariant(
    val height: Int,
    val label: String,
    val videoUrl: String,
    val audioUrl: String = "",
    val bitrateBps: Int = 0,
    val format: String = ""
)

// Central video player UI and behavior flavor
enum class CentralPlayerFlavor(val id: String, val label: String) {
    STANDARD_VOD("vod", "Cinema VOD"),
    YOURTUBE("yourtube", "YourTube"),
    LIVE_TV("live_tv", "Live TV")
}

// Active playback session handed to the unified ExoPlayer (local file, saved stream, or live URL)
data class ActiveMediaSession(
    val uri: String,
    val title: String,
    val format: String = "VIDEO",
    val headers: Map<String, String> = emptyMap(),
    val resumePositionMs: Long = 0L,
    val sourceStreamUrl: String? = null,
    val originPageUrl: String = "",
    val telegramSourceUrl: String = "",
    val audioUri: String = "",
    val qualityVariants: List<VideoQualityVariant> = emptyList(),
    val playerFlavor: CentralPlayerFlavor = CentralPlayerFlavor.STANDARD_VOD
) {
    val isYourTube: Boolean
        get() = playerFlavor == CentralPlayerFlavor.YOURTUBE ||
            format.equals("YOURTUBE", ignoreCase = true) ||
            format.equals("YOUTUBE", ignoreCase = true) ||
            originPageUrl.contains("youtube.com", ignoreCase = true) ||
            originPageUrl.contains("youtu.be", ignoreCase = true) ||
            uri.contains("googlevideo.com", ignoreCase = true)

    val isLiveTv: Boolean
        get() = playerFlavor == CentralPlayerFlavor.LIVE_TV ||
            format.equals("LIVE", ignoreCase = true) ||
            format.equals("IPTV", ignoreCase = true)
}

// 1DM-style stream refresh / auto re-capture request passed from Video Player -> ShreeSurf Browser
data class PendingRecaptureRequest(
    val requestId: Long = System.currentTimeMillis(),
    val oldUri: String,
    val title: String,
    val format: String = "STREAM",
    val originPageUrl: String,
    val telegramSourceUrl: String = "",
    val resumePositionMs: Long = 0L
)
