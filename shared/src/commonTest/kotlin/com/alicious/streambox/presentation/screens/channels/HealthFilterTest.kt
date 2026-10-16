package com.alicious.streambox.presentation.screens.channels

import com.alicious.streambox.domain.model.Channel
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
