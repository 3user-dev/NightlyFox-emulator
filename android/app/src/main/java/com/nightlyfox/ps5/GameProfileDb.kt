package com.nightlyfox.ps5

import android.content.Context
import org.json.JSONObject

/**
 * Community-tested recommendations shipped in assets/game_profiles.json: title ID -> performance mode and a note.
 * A game's own per-game setting always wins over this; this only replaces the global mode.
 */
class GameProfileDb(private val context: Context) {
    data class Entry(val titleId: String, val name: String, val profile: PerformanceProfile, val note: String)

    private val entries: Map<String, Entry> by lazy {
        try {
            parse(context.assets.open(ASSET).bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun find(titleId: String?): Entry? = titleId?.let { entries[it.uppercase()] }

    fun recommended(titleId: String?): PerformanceProfile? = find(titleId)?.profile

    companion object {
        const val ASSET = "game_profiles.json"

        fun parse(json: String): Map<String, Entry> {
            val games = JSONObject(json).optJSONObject("games") ?: return emptyMap()
            val result = linkedMapOf<String, Entry>()
            for (id in games.keys()) {
                val obj = games.optJSONObject(id) ?: continue
                val key = id.uppercase()
                result[key] = Entry(
                    titleId = key,
                    name = obj.optString("name", key),
                    profile = PerformanceProfile.fromStorage(obj.optString("profile", "")),
                    note = obj.optString("note", ""),
                )
            }
            return result
        }
    }
}
