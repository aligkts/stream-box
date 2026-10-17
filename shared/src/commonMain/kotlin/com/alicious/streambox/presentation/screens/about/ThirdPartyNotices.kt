package com.alicious.streambox.presentation.screens.about

import com.alicious.streambox.config.AppConfig
import io.ktor.http.encodeURLParameter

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

/** Distinct label per source link: an archive download or a code repository, with its host. */
fun sourceLinkLabel(url: String): String {
    val host = url.substringAfter("://").substringBefore('/').substringBefore('?')
    val path = url.substringBefore('?').lowercase()
    val archive = ARCHIVE_SUFFIXES.any(path::endsWith)
    return "${if (archive) "Source archive" else "Source code"} ($host)"
}

private val ARCHIVE_SUFFIXES = listOf(".tar.xz", ".tar.gz", ".tgz", ".tar.bz2", ".zip")

/** mailto: link for the written source offer, naming the component as the notice title does. */
fun sourceRequestUri(notice: ThirdPartyNotice): String {
    // "MobileVLCKit 3.7.3 (VideoLAN)" names the component "MobileVLCKit 3.7.3".
    val component = notice.title.substringBefore(" (").trim()
    return "mailto:${AppConfig.SUPPORT_EMAIL}?subject=${"$component source request".encodeURLParameter()}"
}

expect fun bundledThirdPartyNotices(): List<ThirdPartyNotice>
