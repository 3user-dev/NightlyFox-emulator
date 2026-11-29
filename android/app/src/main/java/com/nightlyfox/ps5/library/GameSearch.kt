package com.nightlyfox.ps5.library

import com.nightlyfox.ps5.GameEntry

/** Filter chips of the Search tab. */
enum class GameFilter(val label: String) {
    ALL("All"),
    RECENTLY_PLAYED("Recently Played"),
    RECENTLY_ADDED("Recently Added"),
}

/** Pure search/filter logic of the Search tab (no Android types, unit-tested on the JVM). */
object GameSearch {

    /**
     * Games whose title or title id contains [query] (case-insensitive; blank matches all), then shaped by [filter]:
     * [GameFilter.RECENTLY_PLAYED] keeps only games with a recorded launch, newest first;
     * [GameFilter.RECENTLY_ADDED] orders by [added] (newest first); [GameFilter.ALL] keeps the input order.
     */
    fun filter(
        games: List<GameEntry>,
        query: String,
        filter: GameFilter,
        lastPlayed: (GameEntry) -> Long,
        added: (GameEntry) -> Long,
    ): List<GameEntry> {
        val needle = query.trim().lowercase()
        val matched = if (needle.isEmpty()) games else games.filter { matches(it, needle) }
        return when (filter) {
            GameFilter.ALL -> matched
            GameFilter.RECENTLY_PLAYED -> matched.filter { lastPlayed(it) > 0L }.sortedByDescending { lastPlayed(it) }
            GameFilter.RECENTLY_ADDED -> matched.sortedByDescending { added(it) }
        }
    }

    private fun matches(game: GameEntry, needle: String): Boolean =
        game.title.lowercase().contains(needle) || game.titleId?.lowercase()?.contains(needle) == true
}
