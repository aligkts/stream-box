package com.alicious.streambox.player

import com.alicious.streambox.domain.model.Channel
import kotlin.test.Test
import kotlin.test.assertEquals

class AutoBackupCandidatesTest {
    private fun url(id: String) = "https://example.test/$id.m3u8"
    private fun ch(id: String, name: String, playlistId: String = "p1") =
        Channel(id = id, playlistId = playlistId, name = name, streamUrl = url(id))

    @Test fun foldsCaseDiacriticsAndQualitySuffixes() {
        assertEquals("trt 1", normalizedChannelName("TRT 1 HD"))
        assertEquals("trt 1", normalizedChannelName("trt-1 (Backup) [FHD]"))
        assertEquals("show tv", normalizedChannelName("Show TV 4K"))
        assertEquals("cnn turk", normalizedChannelName("CNN Türk UHD"))
        assertEquals("kanal d+", normalizedChannelName("Kanal D+ SD"))
        assertEquals("hdtv", normalizedChannelName("HDTV")) // token, not substring
    }

    @Test fun foldsOnlyQualityOrBackupBracketGroups() {
        assertEquals("trt 1", normalizedChannelName("TRT 1 (HD)"))
        assertEquals("trt 1", normalizedChannelName("TRT 1 [1080p]"))
        assertEquals("trt 1", normalizedChannelName("TRT 1 (720P) [Yedek]"))
        assertEquals("trt 1", normalizedChannelName("TRT 1 [h265] (alt)"))
        assertEquals("bein sports 1 (fr)", normalizedChannelName("beIN Sports 1 (FR) HD"))
        assertEquals("fox (2)", normalizedChannelName("Fox (2)"))
    }

    @Test fun regionalVariants_doNotBackEachOtherUp() {
        val c = ch("a", "beIN Sports 1 (FR)")
        val list = listOf(c, ch("b", "beIN Sports 1 (TR)"), ch("d", "beIN Sports 1 (FR) [FHD]"))
        assertEquals(listOf(url("d")), autoBackupCandidates(c, list, emptySet(), setOf(c.streamUrl)))
    }

    @Test fun emptyNormalizedName_hasNoCandidates() {
        val c = ch("a", "HD"); val other = ch("b", "[4K]")
        assertEquals(emptyList(), autoBackupCandidates(c, listOf(c, other), emptySet(), setOf(c.streamUrl)))
    }

    @Test fun picksSamePlaylistSameNameAtMostThreeInOrder() {
        val c = ch("a", "Fox HD")
        val list = listOf(c, ch("b", "FOX"), ch("x", "Fox", playlistId = "p2"), ch("d", "Fox SD"), ch("e", "fox (2)"), ch("f", "Fox FHD"), ch("g", "Fox News"), ch("h", "Fox (HD)"))
        assertEquals(listOf(url("b"), url("d"), url("f")), autoBackupCandidates(c, list, emptySet(), setOf(c.streamUrl)))
    }

    @Test fun skipsHiddenChannels() {
        val c = ch("a", "Fox")
        assertEquals(listOf(url("d")), autoBackupCandidates(c, listOf(c, ch("b", "Fox"), ch("d", "Fox")), setOf("b"), setOf(c.streamUrl)))
    }

    @Test fun duplicateUrls_areNotRetried() {
        val c = ch("a", "Fox")
        val sameAsPrimary = ch("b", "Fox").copy(streamUrl = c.streamUrl)
        val sameAsManual = ch("d", "Fox").copy(streamUrl = "https://backup.test/one.m3u8")
        assertEquals(emptyList(), autoBackupCandidates(c, listOf(c, sameAsPrimary, sameAsManual), emptySet(), setOf(c.streamUrl, "https://backup.test/one.m3u8")))
    }
}
