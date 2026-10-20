package com.alicious.streambox.data.xtream

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class XtreamUrlBuilderTest {

    @Test
    fun normalizesHostWithoutScheme() {
        assertEquals(
            "http://panel.example:8080",
            XtreamUrlBuilder.normalizeBaseUrl("panel.example:8080"),
        )
    }

    @Test
    fun stripsPlayerApiPath() {
        assertEquals(
            "http://panel.example:8080",
            XtreamUrlBuilder.normalizeBaseUrl("http://panel.example:8080/player_api.php?username=a"),
        )
    }

    @Test
    fun buildsLiveStreamUrl() {
        val url = XtreamUrlBuilder.liveStreamUrl(
            baseUrl = "http://panel.example:8080/",
            username = "user",
            password = "pass",
            streamId = "42",
        )
        assertEquals("http://panel.example:8080/live/user/pass/42.m3u8", url)
    }

    @Test
    fun buildsPlayerApiWithAction() {
        val url = XtreamUrlBuilder.playerApiUrl(
            baseUrl = "https://x.example",
            username = "u",
            password = "p",
            action = "get_live_categories",
        )
        assertTrue(url.startsWith("https://x.example/player_api.php?"))
        assertTrue(url.contains("action=get_live_categories"))
    }

    @Test
    fun rejectsBlank() {
        assertNull(XtreamUrlBuilder.normalizeBaseUrl("   "))
    }

    @Test
    fun buildsMovieAndEpisodeUrls() {
        assertEquals(
            "http://panel.example:8080/movie/user/pass/5.mkv",
            XtreamUrlBuilder.movieUrl("http://panel.example:8080/", "user", "pass", "5", "mkv"),
        )
        assertEquals(
            "http://panel.example:8080/series/user/pass/9.mp4",
            XtreamUrlBuilder.episodeUrl("http://panel.example:8080", "user", "pass", "9", "mp4"),
        )
    }

    @Test
    fun vodUrlsEncodeCredentialsAndDefaultExtension() {
        assertEquals(
            "http://h/movie/a%20b/p%2Fq/5.mp4",
            XtreamUrlBuilder.movieUrl("http://h", "a b", "p/q", "5", "  "),
        )
        assertEquals(
            "http://h/series/a%20b/p%2Fq/9.mp4",
            XtreamUrlBuilder.episodeUrl("http://h", "a b", "p/q", "9", ""),
        )
    }
}
