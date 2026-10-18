package com.alicious.streambox.presentation.screens.channels

import com.alicious.streambox.domain.model.Channel
import kotlin.test.Test
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HealthFilterTest {
    private val channels = listOf("a", "b", "c").map { Channel(id = it, playlistId = "p", name = it, streamUrl = "u") }

    @Test
    fun hidesUnavailableWhenOn() {
        val filter = HealthFilter(unavailable = setOf("b"), hide = true)
        assertEquals(listOf("a", "c"), filter.visible(channels).map { it.id })
        assertEquals(1, filter.hiddenIn(channels))
    }

    @Test
    fun showsEverythingWhenOff() {
        assertEquals(3, HealthFilter(unavailable = setOf("b"), hide = false).visible(channels).size)
    }

    private fun playlist(type: SourceType) = Playlist(id = "p", name = "P", sourceType = type, createdAt = 0, updatedAt = 0)

    @Test
    fun xtreamToggleOnlyForXtreamWithHidingOn() {
        assertEquals(XtreamHealthToggle(false), xtreamHealthToggle(playlist(SourceType.XTREAM), hideUnavailable = true, enabled = false))
        assertNull(xtreamHealthToggle(playlist(SourceType.XTREAM), hideUnavailable = false, enabled = true))
        assertNull(xtreamHealthToggle(playlist(SourceType.M3U), hideUnavailable = true, enabled = true))
        assertNull(xtreamHealthToggle(null, hideUnavailable = true, enabled = true))
    }
}
