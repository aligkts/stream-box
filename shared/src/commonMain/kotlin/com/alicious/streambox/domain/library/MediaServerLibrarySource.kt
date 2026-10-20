package com.alicious.streambox.domain.library

import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.mediaserver.mediaServerErrorText
import com.alicious.streambox.domain.mediaserver.MediaNode
import com.alicious.streambox.domain.mediaserver.MediaPage
import com.alicious.streambox.domain.mediaserver.MediaServerAccounts
import com.alicious.streambox.domain.mediaserver.MediaServerConnection
import com.alicious.streambox.player.ServerEntry
import com.alicious.streambox.presentation.screens.library.serverQueue
import com.alicious.streambox.util.randomId
import kotlinx.coroutines.CancellationException

/**
 * A Jellyfin/Emby server as a [LibrarySource]. The connection is read fresh for every call, so a token replaced by
 * signing in again is used at once. Nothing here logs: the connection and the stream URLs carry the token.
 */
class MediaServerLibrarySource(
    private val playlistId: String,
    private val accounts: MediaServerAccounts,
    private val api: MediaServerApi,
    private val newPlaySessionId: () -> String = ::randomId,
) : LibrarySource {

    override val supportsSignInAgain: Boolean get() = true

    override suspend fun root(): LibraryRoot {
        val c = connection()
        val libraries = api.libraries(c)
        val resume = try {
            api.continueWatching(c)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Continue watching is extra: only an ended session stops the root from showing.
            if (mediaServerErrorText(e) == MediaServerError.SIGN_IN_AGAIN) throw e
            emptyList()
        }
        return LibraryRoot(continueWatching = resume, items = libraries)
    }

    override suspend fun children(parent: MediaNode, startIndex: Int): MediaPage =
        api.children(connection(), parent, startIndex)

    override suspend fun queue(nodes: List<MediaNode>, start: MediaNode): Pair<List<ServerEntry>, Int>? {
        val c = accounts.connection(playlistId) ?: return null
        return serverQueue(playlistId, c, nodes, start, newPlaySessionId)
    }

    override fun error(e: Throwable): MediaServerError =
        if (e is SignedOutException) MediaServerError.SIGN_IN_AGAIN else mediaServerErrorText(e)

    override suspend fun signInAgain(password: String): MediaServerError? = accounts.signInAgain(playlistId, password)

    private suspend fun connection(): MediaServerConnection = accounts.connection(playlistId) ?: throw SignedOutException()

    /** No stored session (missing playlist fields or token). A fixed message, never a URL or token. */
    private class SignedOutException : Exception("Media server session missing")
}
