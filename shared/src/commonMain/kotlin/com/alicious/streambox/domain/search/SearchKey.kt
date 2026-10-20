package com.alicious.streambox.domain.search

private val ACCENT_FOLDS: Map<Char, Char> = buildMap {
    "áàâäãå".forEach { put(it, 'a') }
    put('ç', 'c')
    "éèêë".forEach { put(it, 'e') }
    "íìîï".forEach { put(it, 'i') }
    put('ñ', 'n')
    "óòôõö".forEach { put(it, 'o') }
    "úùûü".forEach { put(it, 'u') }
    "ýÿ".forEach { put(it, 'y') }
}

/**
 * Normalized form of a channel name, video title or search query: lower-cased, common Latin accents folded, and every
 * run of characters that are not letters or digits collapsed to one space, then trimmed.
 * "SKY-Sports  HD" and "sky sports hd" give the same key; LIKE wildcards (`%`, `_`) never survive.
 */
fun searchKey(s: String): String {
    val out = StringBuilder(s.length)
    var pendingSpace = false
    for (raw in s.lowercase()) {
        val c = ACCENT_FOLDS[raw] ?: raw
        if (c.isLetterOrDigit()) {
            if (pendingSpace && out.isNotEmpty()) out.append(' ')
            pendingSpace = false
            out.append(c)
        } else {
            pendingSpace = true
        }
    }
    return out.toString()
}
