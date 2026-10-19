package com.alicious.streambox.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExoSubtitleTracksTest {
    @Test fun mapsSupportedTextTracksWithGroupAndTrackIds() {
        val list = exoSubtitleTracks(
            listOf(
                ExoTextTrackInfo(groupIndex = 1, trackIndex = 0, label = null, language = "en", supported = true, selected = false),
                ExoTextTrackInfo(groupIndex = 2, trackIndex = 0, label = null, language = "tur", supported = true, selected = true),
            ),
        )
        assertEquals(
            listOf(SubtitleTrack("exo:1:0", "English", "en"), SubtitleTrack("exo:2:0", "Turkish", "tr")),
            list.tracks,
        )
        assertEquals("exo:2:0", list.selectedId)
    }

    @Test fun dropsUnsupportedTracksAndNumbersFallbackLabelsAmongTheRest() {
        val list = exoSubtitleTracks(
            listOf(
                ExoTextTrackInfo(0, 0, null, null, supported = false, selected = false),
                ExoTextTrackInfo(0, 1, null, null, supported = true, selected = false),
                ExoTextTrackInfo(3, 0, "  ", "und", supported = true, selected = false),
            ),
        )
        assertEquals(listOf("exo:0:1", "exo:3:0"), list.tracks.map { it.id })
        assertEquals(listOf("Track 1", "Track 2"), list.tracks.map { it.label })
        assertNull(list.selectedId)
    }

    @Test fun keepsTheContainerLabelAndDeduplicates() {
        val list = exoSubtitleTracks(
            listOf(
                ExoTextTrackInfo(0, 0, "English", "en", supported = true, selected = true),
                ExoTextTrackInfo(1, 0, "English", "en", supported = true, selected = true),
            ),
        )
        assertEquals(listOf("English", "English (2)"), list.tracks.map { it.label })
        assertEquals("exo:0:0", list.selectedId) // first selected wins
    }

    @Test fun selectedUnsupportedTrackIsNotPublished() {
        val list = exoSubtitleTracks(listOf(ExoTextTrackInfo(0, 0, null, "en", supported = false, selected = true)))
        assertEquals(emptyList(), list.tracks)
        assertNull(list.selectedId)
    }

    @Test fun parsesOnlyWellFormedExoIds() {
        assertEquals(2 to 3, parseExoSubtitleId("exo:2:3"))
        assertNull(parseExoSubtitleId("av:2"))
        assertNull(parseExoSubtitleId("exo:2"))
        assertNull(parseExoSubtitleId("exo:-1:0"))
        assertNull(parseExoSubtitleId("exo:a:0"))
        assertNull(parseExoSubtitleId("exo:1:2:3"))
        assertNull(parseExoSubtitleId(EXTERNAL_SUBTITLE_ID))
    }
}
