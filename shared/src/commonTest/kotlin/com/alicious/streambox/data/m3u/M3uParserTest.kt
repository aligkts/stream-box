package com.alicious.streambox.data.m3u

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class M3uParserTest {

    private val parser = M3uParser()

    @Test
    fun parsesExtInfWithAttributes() {
        val content = """
            #EXTM3U
            #EXTINF:-1 tvg-id="cnn" tvg-logo="https://cdn.example/logo.png" group-title="News",CNN HD
            https://stream.example/cnn.ts
            #EXTINF:-1 group-title="Sports",ESPN
            https://stream.example/espn.m3u8
        """.trimIndent()

        val result = parser.parse(content)

        assertEquals(2, result.channels.size)
        assertEquals("CNN HD", result.channels[0].name)
        assertEquals("https://stream.example/cnn.ts", result.channels[0].url)
        assertEquals("https://cdn.example/logo.png", result.channels[0].logoUrl)
        assertEquals("News", result.channels[0].groupTitle)
        assertEquals("ESPN", result.channels[1].name)
        assertEquals("Sports", result.channels[1].groupTitle)
        assertNull(result.channels[1].logoUrl)
    }

    @Test
    fun parsesSimpleExtInfWithoutAttributes() {
        val content = """
            #EXTM3U
            #EXTINF:-1,Simple Channel
            http://example.com/live
        """.trimIndent()

        val result = parser.parse(content)
        assertEquals(1, result.channels.size)
        assertEquals("Simple Channel", result.channels[0].name)
        assertEquals("http://example.com/live", result.channels[0].url)
    }

    @Test
    fun resolvesRelativeUrlsAgainstBase() {
        val content = """
            #EXTM3U
            #EXTINF:-1,Rel
            live/stream.ts
        """.trimIndent()

        val result = parser.parse(content, baseUrl = "https://cdn.example/lists/main.m3u")
        assertEquals("https://cdn.example/lists/live/stream.ts", result.channels.single().url)
    }

    @Test
    fun ignoresBomAndUnknownDirectives() {
        val content = "\uFEFF#EXTM3U\n#EXTVLCOPT:http-user-agent=x\n#EXTINF:-1,A\nhttps://a.example/1\n"
        val result = parser.parse(content)
        assertEquals(1, result.channels.size)
        assertEquals("A", result.channels[0].name)
    }

    @Test
    fun emptyPlaylistReturnsNoChannels() {
        val result = parser.parse("#EXTM3U\n")
        assertTrue(result.channels.isEmpty())
    }

    @Test
    fun supportsSingleQuotedAttributes() {
        val content = """
            #EXTM3U
            #EXTINF:-1 tvg-logo='https://l.example/a.png' group-title='Kids',Cartoon
            https://stream.example/kids
        """.trimIndent()

        val channel = parser.parse(content).channels.single()
        assertEquals("https://l.example/a.png", channel.logoUrl)
        assertEquals("Kids", channel.groupTitle)
    }
}
