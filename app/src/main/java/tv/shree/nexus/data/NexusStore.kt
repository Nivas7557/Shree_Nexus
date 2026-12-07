package tv.shree.nexus.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import tv.shree.nexus.model.BrowserBookmark
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.NexusThemePreset
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.SearchEnginePreset
import tv.shree.nexus.model.WatchHistoryItem

/**
 * Lightweight zero-dependency persistence layer (SharedPreferences + org.json).
 * Everything user-facing is dynamic and persisted across sessions with zero APK bloat.
 */
class NexusStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("shree_nexus_prefs_v2", Context.MODE_PRIVATE)

    fun loadSettings(): NexusSettingsState {
        return NexusSettingsState(
            sidebarRatio = prefs.getFloat("sidebar_ratio", 0.21f).coerceIn(0.18f, 0.30f),
            autoHideSidebarInFullscreen = prefs.getBoolean("auto_hide_sidebar", true),
            themePresetId = prefs.getString("theme_preset", NexusThemePreset.EMERALD_GARDEN.id)
                ?: NexusThemePreset.EMERALD_GARDEN.id,
            searchEngineId = prefs.getString("search_engine", SearchEnginePreset.DUCKDUCKGO.id)
                ?: SearchEnginePreset.DUCKDUCKGO.id,
            shieldEnabled = prefs.getBoolean("shield_enabled", true),
            aggressiveAdBlock = prefs.getBoolean("aggressive_ad_block", false),
            popupBlockEnabled = prefs.getBoolean("popup_block", true),
            elementBlockMode = prefs.getBoolean("element_block", false),
            virtualCursorEnabled = prefs.getBoolean("virtual_cursor", true),
            cursorSpeed = prefs.getFloat("cursor_speed", 18f).coerceIn(10f, 32f),
            hardwareAccelerationPreferred = prefs.getBoolean("hw_accel_pref", true)
        )
    }

    fun saveSettings(state: NexusSettingsState) {
        prefs.edit()
            .putFloat("sidebar_ratio", state.sidebarRatio)
            .putBoolean("auto_hide_sidebar", state.autoHideSidebarInFullscreen)
            .putString("theme_preset", state.themePresetId)
            .putString("search_engine", state.searchEngineId)
            .putBoolean("shield_enabled", state.shieldEnabled)
            .putBoolean("aggressive_ad_block", state.aggressiveAdBlock)
            .putBoolean("popup_block", state.popupBlockEnabled)
            .putBoolean("element_block", state.elementBlockMode)
            .putBoolean("virtual_cursor", state.virtualCursorEnabled)
            .putFloat("cursor_speed", state.cursorSpeed)
            .putBoolean("hw_accel_pref", state.hardwareAccelerationPreferred)
            .apply()
    }

    fun loadBookmarks(): List<BrowserBookmark> {
        val raw = prefs.getString("browser_bookmarks_json", null) ?: return emptyList()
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
                                url = url
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveBookmarks(bookmarks: List<BrowserBookmark>) {
        val arr = JSONArray()
        bookmarks.take(40).forEach { b ->
            arr.put(
                JSONObject().apply {
                    put("id", b.id)
                    put("title", b.title)
                    put("url", b.url)
                }
            )
        }
        prefs.edit().putString("browser_bookmarks_json", arr.toString()).apply()
    }

    fun loadSavedStreams(): List<SavedStream> {
        val raw = prefs.getString("saved_streams_json", null) ?: return emptyList()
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
                            savedAt = obj.optLong("savedAt", System.currentTimeMillis())
                        )
                    )
                }
            }.filter { it.url.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun saveSavedStreams(streams: List<SavedStream>) {
        val arr = JSONArray()
        streams.take(100).forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("title", s.title)
                    put("url", s.url)
                    put("format", s.format)
                    put("headers", mapToJson(s.headers))
                    put("savedAt", s.savedAt)
                }
            )
        }
        prefs.edit().putString("saved_streams_json", arr.toString()).apply()
    }

    fun loadWatchHistory(): List<WatchHistoryItem> {
        val raw = prefs.getString("watch_history_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        WatchHistoryItem(
                            uri = obj.optString("uri"),
                            title = obj.optString("title", "Video"),
                            format = obj.optString("format", "VIDEO"),
                            headers = jsonToMap(obj.optJSONObject("headers")),
                            positionMs = obj.optLong("positionMs", 0L),
                            durationMs = obj.optLong("durationMs", 0L),
                            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                        )
                    )
                }
            }.filter { it.uri.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun saveWatchHistory(items: List<WatchHistoryItem>) {
        val arr = JSONArray()
        items.take(40).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("uri", item.uri)
                    put("title", item.title)
                    put("format", item.format)
                    put("headers", mapToJson(item.headers))
                    put("positionMs", item.positionMs)
                    put("durationMs", item.durationMs)
                    put("updatedAt", item.updatedAt)
                }
            )
        }
        prefs.edit().putString("watch_history_json", arr.toString()).apply()
    }

    fun getBlockedSelectors(host: String): Set<String> {
        if (host.isBlank()) return emptySet()
        return prefs.getStringSet("blocked_css_${host.lowercase()}", emptySet()) ?: emptySet()
    }

    fun addBlockedSelector(host: String, selector: String) {
        if (host.isBlank() || selector.isBlank()) return
        val key = "blocked_css_${host.lowercase()}"
        val current = prefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (current.size < 40) {
            current.add(selector)
            prefs.edit().putStringSet(key, current).apply()
        }
    }

    fun clearBlockedSelectors(host: String) {
        if (host.isBlank()) return
        prefs.edit().remove("blocked_css_${host.lowercase()}").apply()
    }

    private fun mapToJson(map: Map<String, String>): JSONObject {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj
    }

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
}
