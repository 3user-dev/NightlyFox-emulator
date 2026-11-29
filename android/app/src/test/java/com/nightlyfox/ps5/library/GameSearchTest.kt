package com.nightlyfox.ps5.library

import com.nightlyfox.ps5.GameEntry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class GameSearchTest {

    private fun game(name: String, id: String? = null) = GameEntry(File("/games/$name"), name, id)

    private val astro = game("Astro Bot", "PPSA01234")
    private val dead = game("Dead Cells", "PPSA05678")
    private val games = listOf(astro, dead)
    private val never: (GameEntry) -> Long = { 0L }

    @Test
    fun blankQueryWithAllKeepsEverythingInOrder() {
        assertEquals(games, GameSearch.filter(games, "   ", GameFilter.ALL, never, never))
    }

    @Test
    fun titleMatchIgnoresCaseAndSurroundingSpaces() {
        assertEquals(listOf(dead), GameSearch.filter(games, "  dEAD ", GameFilter.ALL, never, never))
    }

    @Test
    fun titleIdMatches() {
        assertEquals(listOf(astro), GameSearch.filter(games, "ppsa0123", GameFilter.ALL, never, never))
    }

    @Test
    fun noMatchGivesEmptyList() {
        assertEquals(emptyList<GameEntry>(), GameSearch.filter(games, "zelda", GameFilter.ALL, never, never))
    }

    @Test
    fun recentlyPlayedHidesNeverPlayedAndSortsNewestFirst() {
        val played = mapOf(astro.path to 100L, dead.path to 200L)
        val result = GameSearch.filter(games, "", GameFilter.RECENTLY_PLAYED, { played[it.path] ?: 0L }, never)
        assertEquals(listOf(dead, astro), result)

        val onlyAstro = GameSearch.filter(games, "", GameFilter.RECENTLY_PLAYED, { if (it == astro) 5L else 0L }, never)
        assertEquals(listOf(astro), onlyAstro)
    }

    @Test
    fun recentlyAddedSortsNewestFirst() {
        val added = mapOf(astro.path to 10L, dead.path to 20L)
        val result = GameSearch.filter(games, "", GameFilter.RECENTLY_ADDED, never, { added[it.path] ?: 0L })
        assertEquals(listOf(dead, astro), result)
    }
}
