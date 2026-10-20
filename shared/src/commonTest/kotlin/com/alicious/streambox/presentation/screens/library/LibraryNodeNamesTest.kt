package com.alicious.streambox.presentation.screens.library

import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaNodeKind
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.library_movies
import com.alicious.streambox.resources.library_season_n
import com.alicious.streambox.resources.library_series
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LibraryNodeNamesTest {
    private fun node(id: String, kind: MediaNodeKind, name: String = id, season: Int? = null) = MediaNode(
        id = id, name = name, kind = kind, playable = false, positionMillis = 0, durationMillis = 0,
        seasonNumber = season, episodeNumber = null, seriesName = null,
    )

    @Test fun xtreamLibrariesAndSeasonsUseStrings() {
        assertEquals(NodeName(Res.string.library_movies), nodeName(node("vod", MediaNodeKind.LIBRARY, "Movies")))
        assertEquals(NodeName(Res.string.library_series), nodeName(node("series", MediaNodeKind.LIBRARY, "Series")))
        assertEquals(
            NodeName(Res.string.library_season_n, 3),
            nodeName(node("season:42:3", MediaNodeKind.SEASON, "Season 3", season = 3)),
        )
    }

    @Test fun serverNamesStayAsTheyAre() {
        // A Jellyfin season keeps its own name ("Specials"), and other ids are never renamed.
        assertNull(nodeName(node("abc123", MediaNodeKind.SEASON, "Specials", season = 0)))
        assertNull(nodeName(node("vod", MediaNodeKind.FOLDER, "vod")))
        assertNull(nodeName(node("vodcat:1", MediaNodeKind.FOLDER, "Action")))
        assertNull(nodeName(node("season:42:x", MediaNodeKind.SEASON, "Season ?", season = null)))
    }
}
