package com.alicious.streambox.player

import com.alicious.streambox.domain.model.Channel

internal const val AUTO_BACKUP_LIMIT = 3

private val QUALITY_TOKENS = setOf("hd", "fhd", "uhd", "4k", "sd")

/** What a trailing (..) or [..] group may say to be folded away; any other group (a region, a language) is kept. */
private val BRACKET_TOKENS = QUALITY_TOKENS + setOf("hevc", "h265", "backup", "yedek", "alt")
private val RESOLUTION = Regex("[0-9]{3,4}p")

private fun isQualityGroup(content: String): Boolean {
    val compact = content.replace(" ", "")
    return compact in BRACKET_TOKENS || RESOLUTION.matches(compact)
}

private val DIACRITIC_FOLDS: Map<Char, String> = buildMap {
    fun fold(chars: String, to: String) = chars.forEach { put(it, to) }
    // Turkish (explicit, both cases, so lowercase() never sees dotted/dotless forms)
    fold("ıİ", "i"); fold("şŞ", "s"); fold("ğĞ", "g"); fold("çÇ", "c"); fold("öÖ", "o"); fold("üÜ", "u")
    // Latin-1 / Latin Extended-A
    fold("àáâãäåăą", "a"); fold("èéêëěę", "e"); fold("ìíîï", "i")
    fold("òóôõöøő", "o"); fold("ùúûüűů", "u"); fold("ñńň", "n"); fold("ýÿ", "y")
    fold("čć", "c"); fold("šśș", "s"); fold("žźż", "z"); fold("ř", "r"); fold("ł", "l"); fold("đ", "d"); fold("țţ", "t")
    put('ß', "ss"); put('æ', "ae"); put('œ', "oe")
    // Uppercase counterparts of the lowercase groups above
    for ((k, v) in toMap()) {
        val up = k.uppercaseChar()
        if (up != k && up !in this) put(up, v)
    }
}

private fun isSeparator(c: Char) = c.isWhitespace() || c == '-' || c == '_' || c == '|' || c == '.' || c == ':'

internal fun normalizedChannelName(name: String): String {
    val folded = buildString {
        for (c in name) append(DIACRITIC_FOLDS[c] ?: c.toString())
    }.lowercase()
    val sb = StringBuilder()
    var pendingSpace = false
    for (c in folded) {
        if (isSeparator(c)) pendingSpace = true
        else {
            if (pendingSpace && sb.isNotEmpty()) sb.append(' ')
            pendingSpace = false
            sb.append(c)
        }
    }
    // A leading separator run still counts as nothing; trailing ones are trimmed here.
    var s = sb.toString().trim()
    while (true) {
        val next = stripTrailing(s)
        if (next == s) return s
        s = next
    }
}

private fun stripTrailing(s: String): String {
    for ((open, close) in listOf('(' to ')', '[' to ']')) {
        if (!s.endsWith(close)) continue
        val at = s.lastIndexOf(open)
        if (at >= 0 && isQualityGroup(s.substring(at + 1, s.length - 1).trim())) return s.substring(0, at).trim()
    }
    val lastSpace = s.lastIndexOf(' ')
    val token = s.substring(lastSpace + 1)
    if (token in QUALITY_TOKENS) return if (lastSpace < 0) "" else s.substring(0, lastSpace).trim()
    return s
}

/** Stream URLs of same-playlist, same-normalized-name channels, in playlist order. */
internal fun autoBackupCandidates(
    channel: Channel,
    playlistChannels: List<Channel>,
    unavailableIds: Set<String>,
    excludeUrls: Set<String>,
    limit: Int = AUTO_BACKUP_LIMIT,
): List<String> {
    val target = normalizedChannelName(channel.name)
    if (target.isEmpty()) return emptyList()
    val seen = HashSet<String>()
    val result = ArrayList<String>()
    for (c in playlistChannels) {
        if (result.size >= limit) break
        if (c.playlistId != channel.playlistId || c.id == channel.id || c.id in unavailableIds) continue
        if (c.streamUrl in excludeUrls || normalizedChannelName(c.name) != target) continue
        if (seen.add(c.streamUrl)) result.add(c.streamUrl)
    }
    return result
}
