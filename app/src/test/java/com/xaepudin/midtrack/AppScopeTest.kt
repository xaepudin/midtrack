package com.xaepudin.midtrack

import com.xaepudin.midtrack.domain.AppScope
import com.xaepudin.midtrack.domain.ScopeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for All, Only these (allowlist), and Except (blocklist) scopes. */
class AppScopeTest {

    private val youtubeMusic = "com.google.android.apps.youtube.music"
    private val youTube = "com.google.android.youtube"
    private val spotify = "com.spotify.music"

    @Test
    fun `all mode allows any player`() {
        assertTrue(AppScope.allows(ScopeMode.ALL, emptySet(), emptySet(), youtubeMusic))
        assertTrue(AppScope.allows(ScopeMode.ALL, emptySet(), setOf(youTube), youTube))
    }

    @Test
    fun `selected mode allows only the whitelisted packages`() {
        val selected = setOf(youtubeMusic)
        assertTrue(AppScope.allows(ScopeMode.SELECTED, selected, emptySet(), youtubeMusic))
        assertFalse(AppScope.allows(ScopeMode.SELECTED, selected, emptySet(), youTube))
    }

    @Test
    fun `selected mode with nothing picked allows nothing`() {
        assertFalse(AppScope.allows(ScopeMode.SELECTED, emptySet(), emptySet(), youtubeMusic))
    }

    @Test
    fun `excluded mode blocks only the excluded packages`() {
        val excluded = setOf(youTube)
        assertFalse(AppScope.allows(ScopeMode.EXCLUDED, emptySet(), excluded, youTube))
        assertTrue(AppScope.allows(ScopeMode.EXCLUDED, emptySet(), excluded, youtubeMusic))
        assertTrue(AppScope.allows(ScopeMode.EXCLUDED, emptySet(), excluded, spotify))
    }

    @Test
    fun `excluded mode with nothing excluded allows every player`() {
        assertTrue(AppScope.allows(ScopeMode.EXCLUDED, emptySet(), emptySet(), youTube))
        assertTrue(AppScope.allows(ScopeMode.EXCLUDED, emptySet(), emptySet(), spotify))
    }

    @Test
    fun `a missing package is never seeked`() {
        assertFalse(AppScope.allows(ScopeMode.ALL, emptySet(), emptySet(), null))
        assertFalse(AppScope.allows(ScopeMode.SELECTED, setOf(youtubeMusic), emptySet(), null))
        assertFalse(AppScope.allows(ScopeMode.EXCLUDED, emptySet(), emptySet(), ""))
    }

    @Test
    fun `unknown stored scope keys fall back to ALL`() {
        assertEquals(ScopeMode.ALL, ScopeMode.fromKey(""))
        assertEquals(ScopeMode.ALL, ScopeMode.fromKey("something-else"))
        assertEquals(ScopeMode.SELECTED, ScopeMode.fromKey("selected"))
        assertEquals(ScopeMode.EXCLUDED, ScopeMode.fromKey("excluded"))
    }
}
