package com.alicious.streambox.presentation.screens.about

data class ThirdPartyNotice(
    val title: String,
    val summary: String,
    val sources: List<String>,
    val offer: String?,
    val licenseText: String,
    val componentsText: String?,
)

/**
 * Parses the bundled notice file: `Key: value` header lines (Title, Summary, Source repeated, Offer)
 * up to the first blank line. Returns null when Title or Summary is missing or the license text is blank.
 */
fun parseNotice(noticeText: String, licenseText: String, componentsText: String?): ThirdPartyNotice? {
    if (licenseText.isBlank()) return null
    var title: String? = null
    var summary: String? = null
    var offer: String? = null
    val sources = mutableListOf<String>()
    for (raw in noticeText.lines()) {
        val line = raw.trim()
        if (line.isEmpty()) {
            if (title != null || summary != null || sources.isNotEmpty() || offer != null) break
            continue
        }
        val idx = line.indexOf(':')
        if (idx <= 0) continue
        val value = line.substring(idx + 1).trim()
        if (value.isEmpty()) continue
        when (line.substring(0, idx).trim()) {
            "Title" -> title = value
            "Summary" -> summary = value
            "Source" -> sources += value
            "Offer" -> offer = value
        }
    }
    if (title == null || summary == null) return null
    return ThirdPartyNotice(title, summary, sources, offer, licenseText.trim(), componentsText?.trim()?.takeIf { it.isNotEmpty() })
}

expect fun bundledThirdPartyNotices(): List<ThirdPartyNotice>
