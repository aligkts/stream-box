package com.alicious.streambox.domain.mediaserver

import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.mediaserver.MediaServerUrls
import com.alicious.streambox.data.mediaserver.mediaServerErrorText
import com.alicious.streambox.domain.model.MediaServerKind
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.platform.SecretStore
import com.alicious.streambox.platform.mediaServerTokenKey
import com.alicious.streambox.util.nowEpochMs
import com.alicious.streambox.util.randomId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface AddResult {
    data class Added(val playlistId: String) : AddResult
    data class Failed(val error: MediaServerError) : AddResult
}

/**
 * Jellyfin/Emby sign-in, sign-in again and removal. The password is only passed through to the
 * server: it is never stored, logged or put in an error. Only the access token is kept, under
 * [mediaServerTokenKey]. Nothing here logs.
 */
class MediaServerAccounts(
    private val api: MediaServerApi,
    private val repository: PlaylistRepository,
    private val secrets: SecretStore,
    private val settings: SettingsRepository,
    private val clock: () -> Long = ::nowEpochMs,
    private val newId: () -> String = ::randomId,
    private val logoutTimeoutMillis: Long = LOGOUT_TIMEOUT_MILLIS,
) {
    private val deviceIdLock = Mutex()

    suspend fun add(url: String, username: String, password: String): AddResult {
        val baseUrl = MediaServerUrls.normalizeBaseUrl(url) ?: return AddResult.Failed(MediaServerError.UNREACHABLE)
        return try {
            val info = api.publicInfo(baseUrl)
            val auth = api.authenticate(baseUrl, info.kind, deviceId(), username.trim(), password)
            val id = newId()
            val now = clock()
            secrets.set(mediaServerTokenKey(id), auth.token)
            try {
                repository.upsertPlaylist(
                    Playlist(
                        id = id,
                        name = info.serverName.ifBlank { info.kind.displayName },
                        sourceType = SourceType.MEDIA_SERVER,
                        mediaServerKind = info.kind,
                        mediaServerUrl = baseUrl,
                        mediaServerUserId = auth.userId,
                        mediaServerUserName = auth.userName,
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            } catch (e: Throwable) {
                secrets.remove(mediaServerTokenKey(id))
                throw e
            }
            AddResult.Added(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AddResult.Failed(mediaServerErrorText(e, duringSignIn = true))
        }
    }

    /** The signed-in session for [playlistId]; null when the playlist or its token is missing. */
    suspend fun connection(playlistId: String): MediaServerConnection? {
        val playlist = mediaServerPlaylist(playlistId) ?: return null
        val token = secrets.get(mediaServerTokenKey(playlistId))?.takeIf { it.isNotBlank() } ?: return null
        return MediaServerConnection(
            kind = playlist.mediaServerKind ?: return null,
            baseUrl = playlist.mediaServerUrl ?: return null,
            userId = playlist.mediaServerUserId ?: return null,
            token = token,
            deviceId = deviceId(),
        )
    }

    /** Signs in again as the stored user and replaces the token. Null on success. */
    suspend fun signInAgain(playlistId: String, password: String): MediaServerError? {
        val playlist = mediaServerPlaylist(playlistId) ?: return MediaServerError.FAILED
        val kind = playlist.mediaServerKind ?: return MediaServerError.FAILED
        val baseUrl = playlist.mediaServerUrl ?: return MediaServerError.FAILED
        val username = playlist.mediaServerUserName ?: return MediaServerError.FAILED
        return try {
            val auth = api.authenticate(baseUrl, kind, deviceId(), username, password)
            secrets.set(mediaServerTokenKey(playlistId), auth.token)
            if (auth.userId != playlist.mediaServerUserId) {
                repository.upsertPlaylist(playlist.copy(mediaServerUserId = auth.userId, updatedAt = clock()))
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mediaServerErrorText(e, duringSignIn = true)
        }
    }

    /**
     * Logs out on the server (best effort, [logoutTimeoutMillis]), then deletes the token and the
     * playlist, in that order, so the token is never left behind.
     */
    suspend fun remove(playlistId: String) {
        val connection = try {
            connection(playlistId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (connection != null) {
            try {
                withTimeoutOrNull(logoutTimeoutMillis) { api.logout(connection) }
            } catch (_: CancellationException) {
                // A timeout inside the call surfaces as cancellation; only rethrow if we were cancelled.
                currentCoroutineContext().ensureActive()
            } catch (_: Exception) {
                // Best effort: the source is removed either way, and nothing is logged.
            }
        }
        // Once logged out, both deletes finish even if the caller is cancelled: no token or row is left behind.
        withContext(NonCancellable) {
            secrets.remove(mediaServerTokenKey(playlistId))
            repository.deletePlaylist(playlistId)
        }
    }

    /** A random id created once and kept in settings; servers use it to tell this install's sessions apart. */
    suspend fun deviceId(): String = deviceIdLock.withLock {
        settings.getValue(DEVICE_ID_KEY)?.takeIf { it.isNotBlank() }
            ?: randomId().also { settings.setValue(DEVICE_ID_KEY, it) }
    }

    private suspend fun mediaServerPlaylist(playlistId: String): Playlist? =
        repository.getPlaylist(playlistId)?.takeIf { it.sourceType == SourceType.MEDIA_SERVER }

    private val MediaServerKind.displayName: String
        get() = when (this) {
            MediaServerKind.JELLYFIN -> "Jellyfin"
            MediaServerKind.EMBY -> "Emby"
        }

    companion object {
        const val DEVICE_ID_KEY = "media_server_device_id"
        const val LOGOUT_TIMEOUT_MILLIS = 5_000L
    }
}
