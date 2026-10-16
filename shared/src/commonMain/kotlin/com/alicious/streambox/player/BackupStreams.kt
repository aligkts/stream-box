package com.alicious.streambox.player

import com.alicious.streambox.domain.repository.SettingsRepository
import io.ktor.http.Url

/** Private on-device values; URLs must never be sent to analytics or logs. */
class BackupStreams(private val settings: SettingsRepository) {
    suspend fun get(channelId: String): List<String> =
        settings.getValue("channel_backup_urls:$channelId").orEmpty().lineSequence()
            .map(String::trim).filter { it.isNotEmpty() && validUrl(it) }.distinct().take(5).toList()

    /** False means validation failed: keep the previous saved values. Empty text clears backups. */
    suspend fun save(channelId: String, text: String): Boolean {
        val urls = text.lineSequence().map(String::trim).filter { it.isNotEmpty() }.distinct().toList()
        if (urls.size > 5 || urls.any { !validUrl(it) }) return false
        settings.setValue("channel_backup_urls:$channelId", urls.joinToString("\n"))
        return true
    }

    private fun validUrl(value: String): Boolean = runCatching {
        val url = Url(value)
        val authority = value.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
        (value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)) &&
            authority.substringAfterLast('@').isNotBlank() && value.none(Char::isWhitespace) &&
            (url.protocol.name == "http" || url.protocol.name == "https") && url.host.isNotBlank()
    }.getOrDefault(false)
}
