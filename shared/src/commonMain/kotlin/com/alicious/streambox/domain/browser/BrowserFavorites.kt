package com.alicious.streambox.domain.browser

import com.alicious.streambox.domain.repository.SettingsRepository
import io.ktor.http.Url
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

const val MAX_BROWSER_URL = 4096
const val MAX_BROWSER_TITLE = 120
const val MAX_BROWSER_FAVORITES = 50
private const val MAX_STORAGE_BYTES = 262144

/** Retains path/query/fragment; rejects ambiguous authority, credentials and executable/local schemes. */
fun normalizeBrowserUrl(input: String): String? {
    if (input.length > MAX_BROWSER_URL || input.any { it.code < 32 || it.code == 127 || it == '\\' }) return null
    val value = input.trim()
    if (value.isEmpty() || value.startsWith("//") || value.any { it.isWhitespace() }) return null
    val explicit = value.contains("://")
    if (!explicit && Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(value) &&
        !Regex("^[^/:?#]+:[0-9]+(?:[/?#].*)?$").matches(value)) return null
    val candidate = if (explicit) value else "https://$value"
    if (candidate.length > MAX_BROWSER_URL) return null
    val authority = Regex("^https?://([^/?#]+)", RegexOption.IGNORE_CASE).find(candidate)?.groupValues?.get(1) ?: return null
    if ('@' in authority) return null
    return try {
        val url = Url(candidate)
        candidate.takeIf {
            url.protocol.name.lowercase() in setOf("http", "https") && url.host.isNotBlank() &&
                url.user.isNullOrEmpty() && url.password.isNullOrEmpty()
        }
    } catch (_: Exception) { null }
}

@Serializable
data class BrowserFavorite(val url: String, val title: String) {
    override fun toString() = "BrowserFavorite(<redacted>)"
}

@Serializable
private data class FavoriteStorage(val version: Int = 1, val items: List<BrowserFavorite>)

/** Only explicit favorites are persisted. One singleton owns read/modify/write serialization. */
class BrowserFavorites(private val settings: SettingsRepository) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun all(): List<BrowserFavorite> = mutex.withLock { read() }

    suspend fun save(url: String, title: String): Boolean = mutex.withLock {
        val normalized = normalizeBrowserUrl(url) ?: return@withLock false
        val items = read().toMutableList()
        val index = items.indexOfFirst { it.url == normalized }
        if (index < 0 && items.size >= MAX_BROWSER_FAVORITES) return@withLock false
        val favorite = BrowserFavorite(normalized, title.filter { it.code >= 32 && it.code != 127 }.trim().take(MAX_BROWSER_TITLE).ifEmpty { "Favorite" })
        if (index >= 0) items[index] = favorite else items.add(favorite)
        val encoded = json.encodeToString(FavoriteStorage(items = items))
        if (encoded.encodeToByteArray().size > MAX_STORAGE_BYTES) return@withLock false
        settings.setValue(KEY, encoded)
        true
    }

    suspend fun remove(url: String) = mutex.withLock {
        settings.setValue(KEY, json.encodeToString(FavoriteStorage(items = read().filterNot { it.url == url })))
    }

    private suspend fun read(): List<BrowserFavorite> {
        val raw = settings.getValue(KEY) ?: return emptyList()
        if (raw.length > MAX_STORAGE_BYTES || raw.encodeToByteArray().size > MAX_STORAGE_BYTES) return emptyList()
        return try {
            val stored = json.decodeFromString<FavoriteStorage>(raw)
            if (stored.version != 1) return emptyList()
            stored.items.take(MAX_BROWSER_FAVORITES).filter { normalizeBrowserUrl(it.url) == it.url && it.title.length <= MAX_BROWSER_TITLE }.distinctBy { it.url }
        } catch (_: Exception) { emptyList() }
    }

    companion object { const val KEY = "browser_favorites_v1" }
}
