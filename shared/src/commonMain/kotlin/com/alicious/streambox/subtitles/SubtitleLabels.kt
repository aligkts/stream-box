package com.alicious.streambox.subtitles

/** Language entries: ISO 639-1, then 639-2 codes, then the English name. */
private class Lang(val two: String, val name: String, vararg val three: String)

private val LANGS = listOf(
    Lang("en", "English", "eng"),
    Lang("tr", "Turkish", "tur"),
    Lang("de", "German", "deu", "ger"),
    Lang("fr", "French", "fra", "fre"),
    Lang("es", "Spanish", "spa"),
    Lang("it", "Italian", "ita"),
    Lang("pt", "Portuguese", "por"),
    Lang("nl", "Dutch", "nld", "dut"),
    Lang("ru", "Russian", "rus"),
    Lang("ar", "Arabic", "ara"),
    Lang("fa", "Persian", "fas", "per"),
    Lang("ku", "Kurdish", "kur"),
    Lang("az", "Azerbaijani", "aze"),
    Lang("el", "Greek", "ell", "gre"),
    Lang("bg", "Bulgarian", "bul"),
    Lang("ro", "Romanian", "ron", "rum"),
    Lang("pl", "Polish", "pol"),
    Lang("uk", "Ukrainian", "ukr"),
    Lang("sv", "Swedish", "swe"),
    Lang("no", "Norwegian", "nor", "nob", "nno"),
    Lang("da", "Danish", "dan"),
    Lang("fi", "Finnish", "fin"),
    Lang("ja", "Japanese", "jpn"),
    Lang("ko", "Korean", "kor"),
    Lang("zh", "Chinese", "zho", "chi"),
    Lang("hi", "Hindi", "hin"),
)

private val UNDETERMINED = setOf("und", "mul", "zxx")
private val BRACKET = Regex("""\[([^\]]+)]""")
private val VLC_TRACK = Regex("""^Track\s+\d+\s*-\s*\[([^\]]+)]\s*$""", RegexOption.IGNORE_CASE)

private fun lookup(token: String): String? {
    val t = token.trim().lowercase()
    if (t.isEmpty()) return null
    if (t in UNDETERMINED) return null
    for (l in LANGS) {
        if (t == l.two || t in l.three || t == l.name.lowercase()) return l.two
    }
    return null
}

fun subtitleLanguageCode(raw: String?): String? {
    val s = raw?.trim().orEmpty()
    if (s.isEmpty()) return null
    if (s.lowercase() in UNDETERMINED) return null
    lookup(s)?.let { return it }
    BRACKET.find(s)?.let { m -> return subtitleLanguageCode(m.groupValues[1]) }
    // "en-US" / "en_US" style region suffix
    val head = s.split('-', '_').first()
    if (head != s) lookup(head)?.let { return it }
    if (head.length == 2 && head.all { it.isLetter() }) return head.lowercase()
    return null
}

private fun languageName(code: String?): String? = LANGS.firstOrNull { it.two == code }?.name

private fun cleanName(name: String?): String? {
    val s = name?.trim().orEmpty()
    if (s.isEmpty()) return null
    VLC_TRACK.find(s)?.let { return it.groupValues[1].trim().ifEmpty { null } }
    return s
}

fun subtitleLabel(name: String?, language: String?, ordinal: Int): String =
    cleanName(name)
        ?: languageName(subtitleLanguageCode(language))
        ?: "Track $ordinal"

fun uniqueLabels(labels: List<String>): List<String> {
    val seen = HashMap<String, Int>()
    return labels.map { label ->
        val n = (seen[label] ?: 0) + 1
        seen[label] = n
        if (n == 1) label else "$label ($n)"
    }
}
