package com.alicious.streambox.data.xtream

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class XtreamVodDtosTest {
    private fun parse(s: String) = XtreamVodParser.seriesInfo(Json.parseToJsonElement(s))

    @Test fun lenientShapes() {
        val vods = XtreamVodParser.vodStreams(
            Json.parseToJsonElement(
                """[{"stream_id":11,"name":"A","container_extension":"mkv"},{"stream_id":"12","name":"B"},{"name":"no id"}]""",
            ),
        )
        assertEquals(listOf(XtreamVod("11", "A", "mkv"), XtreamVod("12", "B", null)), vods)

        val info = parse(
            """{"episodes":{"1":[{"id":"100","title":"One","episode_num":"3","container_extension":"mp4","info":{"duration_secs":"2700"}},
                {"id":101,"title":"Two","episode_num":2},{"title":"no id","episode_num":1}],
                "2":[{"id":200,"title":"S2","episode_num":1,"info":{"duration_secs":60}}]}}""",
        )
        assertEquals(listOf(1, 2), info.seasons)
        assertEquals(3, info.episodes.size)
        val first = info.episodes.first { it.id == "100" }
        assertEquals(XtreamEpisode("100", "One", 1, 3, "mp4", 2700L), first)
        assertNull(info.episodes.first { it.id == "101" }.containerExtension)
        assertEquals(2, info.episodes.first { it.id == "200" }.season)
        assertEquals(60L, info.episodes.first { it.id == "200" }.durationSecs)
    }

    @Test fun emptyEpisodesAsArray() {
        val info = parse("""{"seasons":[],"episodes":[]}""")
        assertEquals(emptyList(), info.seasons)
        assertEquals(emptyList(), info.episodes)
    }
}
