package tv.shree.nexus.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.json.JSONArray
import org.json.JSONObject
import tv.shree.nexus.model.NexusSettingsState
import tv.shree.nexus.model.SavedStream
import tv.shree.nexus.model.WatchHistoryItem

/**
 * Lightweight zero-dependency persistence layer using SharedPreferences + org.json.
 * Keeps APK size tiny and startup instant on low-RAM Android TV devices.
 */
class NexusStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("shree_nexus_prefs", Context.MODE_PRIVATE)

    fun loadSettings(): NexusSettingsState {
        return NexusSettingsState(
            sidebarRatio = prefs.getFloat("sidebar_ratio", 0.22f).coerceIn(0.18f, 0.32f),
            autoHideSidebarInFullscreen = prefs.getBoolean("auto_hide_sidebar", true),
            accentColor = Color(prefs.getInt("accent_color", 0xFFFF5A1F.toInt())),
            adBlockEnabled = prefs.getBoolean("ad_block", true),
            popupBlockEnabled = prefs.getBoolean("popup_block", true),
            elementBlockMode = prefs.getBoolean("element_block", false),
            virtualCursorEnabled = prefs.getBoolean("virtual_cursor", true),
            cursorSpeed = prefs.getFloat("cursor_speed", 18f).coerceIn(8f, 36f)
        )
    }

    fun saveSettings(state: NexusSettingsState) {
        prefs.edit()
            .putFloat("sidebar_ratio", state.sidebarRatio)
            .putBoolean("auto_hide_sidebar", state.autoHideSidebarInFullscreen)
            .putInt("accent_color", state.accentColor.toArgb())
            .putBoolean("ad_block", state.adBlockEnabled)
            .putBoolean("popup_block", state.popupBlockEnabled)
            .putBoolean("element_block", state.elementBlockMode)
            .putBoolean("virtual_cursor", state.virtualCursorEnabled)
            .putFloat("cursor_speed", state.cursorSpeed)
            .apply()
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
