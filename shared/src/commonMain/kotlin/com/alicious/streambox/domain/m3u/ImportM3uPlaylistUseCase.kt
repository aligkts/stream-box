package com.alicious.streambox.domain.m3u

import com.alicious.streambox.config.UserAgentDefaults
import com.alicious.streambox.data.m3u.M3uParser
import kotlinx.coroutines.CancellationException
import com.alicious.streambox.domain.model.Category
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.util.nowEpochMs
import com.alicious.streambox.util.randomId
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess

class ImportM3uPlaylistUseCase(
    private val httpClient: HttpClient,
    private val repository: PlaylistRepository,
    private val settingsRepository: SettingsRepository,
    private val parser: M3uParser = M3uParser(),
) {
    suspend operator fun invoke(
        url: String,
        name: String? = null,
        userAgent: String? = null,
        playlistId: String = randomId(),
        refreshExisting: Boolean = false,
    ): M3uImportResult {
        val trimmedUrl = sanitizeUrl(url)
        if (!isValidHttpUrl(trimmedUrl)) {
            return M3uImportResult.Failure(M3uImportError.InvalidUrl)
        }

        val resolvedUa = resolveUserAgent(userAgent)

        val body = try {
            val response = httpClient.get(trimmedUrl) {
                header(HttpHeaders.UserAgent, resolvedUa)
                header(HttpHeaders.Accept, "*/*")
            }
            if (!response.status.isSuccess()) {
                return M3uImportResult.Failure(M3uImportError.HttpStatus(response.status.value))
            }
            if (response.status == HttpStatusCode.NoContent) {
                return M3uImportResult.Failure(M3uImportError.EmptyPlaylist)
            }
            response.bodyAsText()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return M3uImportResult.Failure(
                M3uImportError.Network(t.message ?: t::class.simpleName),
            )
        }

        val parsed = try {
            parser.parse(body, baseUrl = trimmedUrl)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return M3uImportResult.Failure(M3uImportError.Unexpected(t.message))
        }

        if (parsed.channels.isEmpty()) {
            return M3uImportResult.Failure(M3uImportError.EmptyPlaylist)
        }

        val now = nowEpochMs()
        val existing = repository.getPlaylist(playlistId)
        val playlistName = name?.trim()?.takeIf { it.isNotEmpty() }
            ?: existing?.name
            ?: defaultNameFromUrl(trimmedUrl)

        val playlist = Playlist(
            id = playlistId,
            name = playlistName,
            sourceType = SourceType.M3U,
            m3uUrl = trimmedUrl,
            userAgent = userAgent?.trim()?.takeIf { it.isNotEmpty() }
                ?: existing?.userAgent,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            channelCount = parsed.channels.size.toLong(),
        )

        val groupNames = parsed.channels
            .mapNotNull { it.groupTitle?.trim()?.takeIf { g -> g.isNotEmpty() } }
            .distinct()

        val categories = groupNames.mapIndexed { index, group ->
            Category(
                id = categoryId(playlistId, group),
                playlistId = playlistId,
                name = group,
                sortOrder = index.toLong(),
            )
        }
        val categoryIds = categories.associate { it.name to it.id }

        val channels = parsed.channels.mapIndexed { index, item ->
            Channel(
                id = channelId(playlistId, item.url, item.name),
                playlistId = playlistId,
                categoryId = item.groupTitle?.let { categoryIds[it] },
                name = item.name,
                streamUrl = item.url,
                logoUrl = item.logoUrl,
                isFavorite = false,
                sortOrder = index.toLong(),
            )
        }

        return try {
            if (refreshExisting) {
                if (!repository.replaceExistingPlaylistContent(playlist, categories, channels)) {
                    return M3uImportResult.Failure(M3uImportError.Unexpected(null))
                }
            } else {
                repository.upsertPlaylist(playlist)
                repository.replacePlaylistContent(
                    playlistId = playlistId,
                    categories = categories,
                    channels = channels,
                    preserveFavorites = true,
                )
            }
            M3uImportResult.Success(
                playlistId = playlistId,
                channelCount = channels.size,
                categoryCount = categories.size,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            M3uImportResult.Failure(M3uImportError.Unexpected(t.message))
        }
    }

    private suspend fun resolveUserAgent(explicit: String?): String {
        explicit?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        settingsRepository.getDefaultUserAgent().trim().takeIf { it.isNotEmpty() }?.let { return it }
        return UserAgentDefaults.FALLBACK
    }

    private fun isValidHttpUrl(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true)

    private fun sanitizeUrl(raw: String): String =
        raw.trim()
            .replace("\u200B", "")
            .replace("\uFEFF", "")
            .replace("\\s+".toRegex(), "")

    private fun defaultNameFromUrl(url: String): String {
        val path = url.substringAfterLast('/').substringBefore('?')
        return path.ifBlank { "M3U Playlist" }
            .removeSuffix(".m3u8")
            .removeSuffix(".m3u")
            .ifBlank { "M3U Playlist" }
    }

    private fun categoryId(playlistId: String, group: String): String =
        "cat_${stableHash("$playlistId|$group")}"

    private fun channelId(playlistId: String, streamUrl: String, name: String): String =
        "ch_${stableHash("$playlistId|$streamUrl|$name")}"

    private fun stableHash(input: String): String {
        var hash = 0xcbf29ce484222325UL
        for (char in input) {
            hash = hash xor char.code.toULong()
            hash *= 0x100000001b3UL
        }
        return hash.toString(16)
    }
}
