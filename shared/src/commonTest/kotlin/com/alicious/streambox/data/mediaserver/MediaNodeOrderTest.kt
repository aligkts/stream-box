package com.alicious.streambox.data.mediaserver

import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.domain.mediaserver.orderForPlayback
import com.alicious.streambox.domain.mediaserver.subtitle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaNodeOrderTest {
    private fun ep(name: String, season: Int?, episode: Int?, kind: MediaNodeKind = MediaNodeKind.EPISODE) = MediaNode(
        id = name, name = name, kind = kind, playable = kind != MediaNodeKind.SEASON,
        positionMillis = 0, durationMillis = 0,
        seasonNumber = season, episodeNumber = episode, seriesName = "Show",
    )

    @Test fun ordersSeasonsEpisodesAndUnnumberedLast() {
        val input = listOf(
            ep("S2E1", 2, 1),
            ep("S1E2", 1, 2),
            ep("S0E1", 0, 1),
            ep("S1E1", 1, 1),
            ep("Bonus", null, null, MediaNodeKind.VIDEO),
            ep("Season 1", 1, null, MediaNodeKind.SEASON),
        )
        assertEquals(listOf("S0E1", "S1E1", "S1E2", "S2E1", "Bonus"), orderForPlayback(input).map { it.name })
    }

    @Test fun subtitleShowsSeasonAndEpisode() {
        assertEquals("S1 · E3", ep("x", 1, 3).subtitle)
        assertNull(ep("x", null, 3).subtitle)
        assertNull(ep("x", 1, 3, MediaNodeKind.MOVIE).subtitle)
    }
}
