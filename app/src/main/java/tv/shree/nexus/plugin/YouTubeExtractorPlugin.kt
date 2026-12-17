package tv.shree.nexus.plugin

/**
 * Minimal stable contract shared between the ShreeNexus host APK and the dynamically updated
 * NewPipeExtractor .dex plugin loaded at runtime via DexClassLoader.
 * Returning JSON strings guarantees zero cross-ClassLoader Parcelable/model mismatches across updates.
 *
 * NOTE: The interface name `YouTubeExtractorPlugin` is the binary JVM contract implemented by
 * external precompiled `.dex` plugins (`tv.shree.nexus.plugin.NewPipeBridgePlugin`), so it must
 * remain a real JVM interface rather than a Kotlin typealias.
 */
interface YouTubeExtractorPlugin {
    fun getPluginVersion(): String
    fun searchVideosJson(query: String): String
    fun extractStreamJson(videoUrl: String): String
    fun getChannelVideosJson(channelUrl: String): String
}

typealias YourTubeExtractorPlugin = YouTubeExtractorPlugin
