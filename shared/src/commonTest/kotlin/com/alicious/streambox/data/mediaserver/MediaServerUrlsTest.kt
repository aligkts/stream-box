package com.alicious.streambox.data.mediaserver

import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.domain.model.MediaServerKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaServerUrlsTest {
    private fun conn(kind: MediaServerKind) = MediaServerConnection(
        kind = kind,
        baseUrl = "http://host:8096",
        userId = "u1",
        token = "tok",
        deviceId = "dev1",
    )

    @Test fun normalizesBaseUrl() {
        assertEquals("http://192.168.1.5:8096", MediaServerUrls.normalizeBaseUrl(" 192.168.1.5:8096/ "))
        assertEquals("http://host:8096", MediaServerUrls.normalizeBaseUrl("http://host:8096/web/index.html"))
        assertEquals("https://host/jellyfin", MediaServerUrls.normalizeBaseUrl("https://host/jellyfin/"))
        assertEquals("https://host/jellyfin", MediaServerUrls.normalizeBaseUrl("https://host/jellyfin/web/#/home.html"))
        assertEquals("http://host:8096", MediaServerUrls.normalizeBaseUrl("HTTP://host:8096"))
        assertNull(MediaServerUrls.normalizeBaseUrl(""))
        assertNull(MediaServerUrls.normalizeBaseUrl("   "))
        assertNull(MediaServerUrls.normalizeBaseUrl("ftp://x"))
        assertNull(MediaServerUrls.normalizeBaseUrl("http://"))
        assertNull(MediaServerUrls.normalizeBaseUrl("http://bad host"))
    }

    @Test fun directUsesKindKeyName() {
        val jf = MediaServerUrls.direct(conn(MediaServerKind.JELLYFIN), "abc")
        assertEquals("http://host:8096/Videos/abc/stream?static=true&ApiKey=tok", jf)
        val emby = MediaServerUrls.direct(conn(MediaServerKind.EMBY), "abc")
        assertEquals("http://host:8096/Videos/abc/stream?static=true&api_key=tok", emby)
        assertTrue(emby.contains("static=true"))
        assertFalse(emby.contains("ApiKey"))
    }

    @Test fun transcodeIsHls() {
        val url = MediaServerUrls.transcode(conn(MediaServerKind.JELLYFIN), "abc", "ps1")
        val (path, query) = url.split("?", limit = 2)
        assertEquals("http://host:8096/Videos/abc/master.m3u8", path)
        val params = query.split("&")
        assertTrue("MediaSourceId=abc" in params)
        assertTrue("PlaySessionId=ps1" in params)
        assertTrue("DeviceId=dev1" in params)
        assertTrue("VideoCodec=h264" in params)
        assertTrue("AudioCodec=aac" in params)
        assertTrue("TranscodingMaxAudioChannels=2" in params)
        assertTrue("SegmentContainer=ts" in params)
        assertEquals("ApiKey=tok", params.last())
        assertTrue(MediaServerUrls.transcode(conn(MediaServerKind.EMBY), "abc", "ps1").endsWith("&api_key=tok"))
    }
}
