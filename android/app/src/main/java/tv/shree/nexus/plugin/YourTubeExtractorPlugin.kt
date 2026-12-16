package tv.shree.nexus.plugin

/**
 * Minimal stable contract shared between the ShreeNexus host APK and the dynamically updated
 * NewPipeExtractor .dex plugin loaded at runtime via DexClassLoader.
 * Returning JSON strings guarantees zero cross-ClassLoader Parcelable/model mismatches across updates.
 */
interface YourTubeExtractorPlugin {
    fun getPluginVersion(): String
    fun searchVideosJson(query: String): String
    fun extractStreamJson(videoUrl: String): String
    fun getChannelVideosJson(channelUrl: String): String
}

typealias YouTubeExtractorPlugin = YourTubeExtractorPlugin
