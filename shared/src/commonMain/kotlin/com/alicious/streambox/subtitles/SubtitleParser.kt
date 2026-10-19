package com.alicious.streambox.subtitles

data class SubtitleCue(val startMillis: Long, val endMillis: Long, val text: String)

class SubtitleCues(cues: List<SubtitleCue>) {
    private val sorted: List<SubtitleCue> = cues.sortedBy { it.startMillis }
    private val maxEndUpTo: LongArray = LongArray(sorted.size).also { arr ->
        var max = Long.MIN_VALUE
        for (i in sorted.indices) {
            max = maxOf(max, sorted[i].endMillis)
            arr[i] = max
        }
    }

    val size: Int get() = sorted.size

    /** Active cues at [positionMillis] (start inclusive, end exclusive), joined by newline in start order. */
    fun textAt(positionMillis: Long): String? {
        var lo = 0
        var hi = sorted.size - 1
        var last = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid].startMillis <= positionMillis) {
                last = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (last < 0) return null
        val active = ArrayList<SubtitleCue>(2)
        var i = last
        while (i >= 0 && maxEndUpTo[i] > positionMillis) {
            val cue = sorted[i]
            if (cue.endMillis > positionMillis) active.add(cue)
            i--
        }
        if (active.isEmpty()) return null
        active.reverse()
        return active.joinToString("\n") { it.text }
    }
}

private val TIME = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")
private const val MAX_LINE_CHARS = 1_000
private val SKIPPED_HEADERS = listOf("WEBVTT", "NOTE", "STYLE", "REGION")

fun parseSubtitles(text: String): SubtitleCues {
    val normalised = text.replace("\r\n", "\n").replace('\r', '\n').removePrefix("\uFEFF")
    val cues = ArrayList<SubtitleCue>()
    for (block in normalised.split(Regex("\n[ \t]*\n+"))) {
        val lines = block.split('\n')
        val first = lines.firstOrNull { it.isNotBlank() }?.trim() ?: continue
        if (SKIPPED_HEADERS.any { it != "WEBVTT" && (first == it || first.startsWith("$it ") || first.startsWith("$it\t")) }) continue
        val timeIndex = lines.indexOfFirst { it.contains("-->") }
        if (timeIndex < 0) continue
        val parts = lines[timeIndex].split("-->")
        if (parts.size != 2) continue
        val start = parseTime(parts[0].trim()) ?: continue
        val end = parseTime(parts[1].trim().substringBefore(' ').substringBefore('\t')) ?: continue
        if (end < start) continue
        val body = lines.drop(timeIndex + 1).map { cleanLine(it) }.filter { it.isNotEmpty() }
        if (body.isEmpty()) continue
        cues.add(SubtitleCue(start, end, body.joinToString("\n")))
    }
    cues.sortBy { it.startMillis }
    return SubtitleCues(if (cues.size > MAX_SUBTITLE_CUES) cues.subList(0, MAX_SUBTITLE_CUES).toList() else cues)
}

private fun parseTime(s: String): Long? {
    val m = TIME.matchEntire(s) ?: return null
    val h = m.groupValues[1].ifEmpty { "0" }.toLongOrNull() ?: return null
    val min = m.groupValues[2].toLong()
    val sec = m.groupValues[3].toLong()
    if (h > 99 || min >= 60 || sec >= 60) return null
    val ms = m.groupValues[4].padEnd(3, '0').toLong()
    return ((h * 60 + min) * 60 + sec) * 1000 + ms
}

private fun cleanLine(raw: String): String {
    val line = if (raw.length > MAX_LINE_CHARS) raw.substring(0, MAX_LINE_CHARS) else raw
    val sb = StringBuilder(line.length)
    var noTagClose = false
    var noAssClose = false
    var i = 0
    while (i < line.length) {
        val c = line[i]
        if (c == '<' && !noTagClose) {
            val j = line.indexOf('>', i + 1)
            if (j >= 0) {
                i = j + 1
                continue
            }
            noTagClose = true
        } else if (c == '{' && !noAssClose && i + 1 < line.length && line[i + 1] == '\\') {
            val j = line.indexOf('}', i + 2)
            if (j >= 0) {
                i = j + 1
                continue
            }
            noAssClose = true
        }
        sb.append(c)
        i++
    }
    return sb.toString()
        .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        .trim()
}
