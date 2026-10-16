package com.alicious.streambox.presentation.screens.videos

import com.alicious.streambox.domain.model.LocalVideo
import kotlin.test.Test
import kotlin.test.assertEquals

class VideoFormatTest {
    @Test
    fun formatsDurations() {
        assertEquals("0:05", formatDuration(5_000))
        assertEquals("12:03", formatDuration(723_000))
        assertEquals("1:02:03", formatDuration(3_723_000))
    }

    @Test
    fun watchedFractionIsClamped() {
        val video = LocalVideo("v", "t", "f", durationMillis = 100_000, positionMillis = 25_000, sizeBytes = 0, addedAt = 0)
        assertEquals(0.25f, watchedFraction(video))
        assertEquals(0f, watchedFraction(video.copy(durationMillis = 0)))
    }
}
