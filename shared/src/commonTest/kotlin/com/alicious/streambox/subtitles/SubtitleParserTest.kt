package com.alicious.streambox.subtitles

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubtitleParserTest {
    @Test
    fun parsesSrtWithCrlfAndBom() {
        val cues = parseSubtitles("\uFEFF1\r\n00:00:01,000 --> 00:00:02,500\r\nHello\r\nWorld\r\n\r\n2\r\n00:00:03,000 --> 00:00:04,000\r\nBye\r\n")
        assertEquals(2, cues.size)
        assertEquals("Hello\nWorld", cues.textAt(1_000))
        assertNull(cues.textAt(2_500))
    }

    @Test
    fun parsesVttWithHeaderSettingsNoteAndShortTimestamps() {
        val cues = parseSubtitles("WEBVTT\n\nNOTE x\n\nSTYLE\n::cue{}\n\n00:01.000 --> 00:02.000 align:start\n<i>Hi</i>\n")
        assertEquals(1, cues.size)
        assertEquals("Hi", cues.textAt(1_500))
    }

    @Test
    fun parsesSrtWithDotMillisAndMissingIndex() {
        val cues = parseSubtitles("00:00:01.000 --> 00:00:02.000\nA")
        assertEquals("A", cues.textAt(1_000))
    }

    @Test
    fun skipsMalformedBlocksKeepsGoodOnes() {
        val cues = parseSubtitles(
            "1\n00:00:01,000 --> 00:00:02,000\nGood1\n\n" +
                "2\nnot a time --> nope\nBad\n\n" +
                "3\n00:00:05,000 --> 00:00:04,000\nBackwards\n\n" +
                "4\n00:00:06,000 --> 00:00:07,000\n\n\n" +
                "5\n00:00:08,000 --> 00:00:09,000\nGood2\n",
        )
        assertEquals(2, cues.size)
        assertEquals("Good1", cues.textAt(1_500))
        assertEquals("Good2", cues.textAt(8_500))
    }

    @Test
    fun stripsTagsAndAssOverrides() {
        val cues = parseSubtitles("1\n00:00:01,000 --> 00:00:02,000\n{\\an8}<b>Top</b> &amp; <font color=\"red\">x</font>\n")
        assertEquals("Top & x", cues.textAt(1_500))
    }

    @Test
    fun decodesEntities() {
        val cues = parseSubtitles("1\n00:00:01,000 --> 00:00:02,000\na&nbsp;b &lt;c&gt;\n")
        assertEquals("a b <c>", cues.textAt(1_500))
    }

    @Test
    fun emptyOrGarbageGivesNoCues() {
        assertEquals(0, parseSubtitles("").size)
        assertEquals(0, parseSubtitles("%PDF-1.4 \n1 0 obj\n<< /Type /Catalog >>\nendobj").size)
        assertEquals(0, parseSubtitles("\u0000\u0001").size)
    }

    @Test
    fun textAtIsStartInclusiveEndExclusiveAndJoinsOverlaps() {
        val cues = parseSubtitles("1\n00:00:01,000 --> 00:00:03,000\nA\n\n2\n00:00:02,000 --> 00:00:04,000\nB\n")
        assertNull(cues.textAt(999))
        assertEquals("A", cues.textAt(1_000))
        assertEquals("A\nB", cues.textAt(2_500))
        assertEquals("B", cues.textAt(3_000))
        assertNull(cues.textAt(4_000))
    }

    @Test
    fun cuesAreSortedByStart() {
        val cues = parseSubtitles("1\n00:00:05,000 --> 00:00:06,000\nLate\n\n2\n00:00:01,000 --> 00:00:02,000\nEarly\n")
        assertEquals("Early", cues.textAt(1_500))
        assertEquals("Late", cues.textAt(5_500))
    }

    @Test
    fun longEarlyCueStillFoundAfterManyShortOnes() {
        val sb = StringBuilder("1\n00:00:00,000 --> 00:10:00,000\nLong\n\n")
        for (i in 0 until 50) {
            val s = 10 + i * 2
            sb.append("${i + 2}\n00:00:${s.toString().padStart(2, '0').take(2)},000 --> 00:00:${s.toString().padStart(2, '0').take(2)},500\nx\n\n")
        }
        val cues = parseSubtitles(sb.toString())
        assertEquals("Long", cues.textAt(500_000))
    }

    @Test
    fun stopsAtCueLimit() {
        val sb = StringBuilder()
        for (i in 0..MAX_SUBTITLE_CUES) {
            val ms = i * 10L
            sb.append("${i + 1}\n${ts(ms)} --> ${ts(ms + 5)}\nx\n\n")
        }
        assertEquals(MAX_SUBTITLE_CUES, parseSubtitles(sb.toString()).size)
    }

    @Test
    fun manyUnterminatedAnglesAreLinearAndKeptAsText() {
        val cues = parseSubtitles("1\n00:00:01,000 --> 00:00:02,000\n" + "<".repeat(1_000_000) + "\n")
        assertEquals(1, cues.size)
        assertEquals(1_000, cues.textAt(1_500)!!.length)
    }

    @Test
    fun manyUnterminatedAssOverridesAreLinear() {
        val cues = parseSubtitles("1\n00:00:01,000 --> 00:00:02,000\n" + "{\\".repeat(500_000) + "\n")
        assertEquals(1, cues.size)
        assertEquals(1_000, cues.textAt(1_500)!!.length)
    }

    @Test
    fun unterminatedTagIsLiteralText() {
        val cues = parseSubtitles("1\n00:00:01,000 --> 00:00:02,000\na < b\n")
        assertEquals("a < b", cues.textAt(1_500))
    }

    @Test
    fun outOfRangeTimestampsSkipCue() {
        val cues = parseSubtitles(
            "1\n100:00:00,000 --> 100:00:01,000\nA\n\n" +
                "2\n00:60:00,000 --> 00:61:00,000\nB\n\n" +
                "3\n00:00:60,000 --> 00:01:00,000\nC\n\n" +
                "4\n99999999999999999999:00:00,000 --> 99999999999999999999:00:01,000\nD\n\n" +
                "5\n99:59:59,999 --> 99:59:59,999\nE\n",
        )
        assertEquals(1, cues.size)
    }

    @Test
    fun webvttHeaderDirectlyFollowedByCueKeepsCue() {
        val cues = parseSubtitles("WEBVTT\n00:01.000 --> 00:02.000\nHi\n")
        assertEquals("Hi", cues.textAt(1_500))
    }

    private fun ts(ms: Long): String {
        val h = ms / 3_600_000
        val m = ms / 60_000 % 60
        val s = ms / 1000 % 60
        val r = ms % 1000
        return "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')},${r.toString().padStart(3, '0')}"
    }
}
