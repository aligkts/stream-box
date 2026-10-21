package com.alicious.streambox.domain.xtream

import com.alicious.streambox.data.xtream.XtreamApi
import com.alicious.streambox.data.xtream.XtreamHttpException
import com.alicious.streambox.data.xtream.XtreamUrlBuilder
import com.alicious.streambox.data.xtream.asLooseString
import kotlinx.coroutines.CancellationException
import com.alicious.streambox.domain.model.Category
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.util.nowEpochMs
import com.alicious.streambox.util.randomId

class ImportXtreamPlaylistUseCase(
    private val api: XtreamApi,
    private val repository: PlaylistRepository,
) {
    suspend operator fun invoke(
        serverUrl: String,
        username: String,
        password: String,
        name: String? = null,
        playlistId: String = randomId(),
        refreshExisting: Boolean = false,
    ): XtreamImportResult {
        val base = XtreamUrlBuilder.normalizeBaseUrl(serverUrl)
        val user = username.trim()
        val pass = password.trim()
        if (base == null || user.isEmpty() || pass.isEmpty()) {
            return XtreamImportResult.Failure(XtreamImportError.InvalidInput)
        }

        val auth = try {
            api.authenticate(base, user, pass)
        } catch (e: XtreamHttpException) {
            return XtreamImportResult.Failure(XtreamImportError.HttpStatus(e.code))
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return XtreamImportResult.Failure(XtreamImportError.Network(t.message))
        }

        if (auth.userInfo?.isAuthorized() != true) {
            return XtreamImportResult.Failure(XtreamImportError.AuthFailed)
        }

        val categoriesDto = try {
            api.getLiveCategories(base, user, pass)
        } catch (e: XtreamHttpException) {
            return XtreamImportResult.Failure(XtreamImportError.HttpStatus(e.code))
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return XtreamImportResult.Failure(XtreamImportError.Network(t.message))
        }

        val streamsDto = try {
            api.getLiveStreams(base, user, pass)
        } catch (e: XtreamHttpException) {
            return XtreamImportResult.Failure(XtreamImportError.HttpStatus(e.code))
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            return XtreamImportResult.Failure(XtreamImportError.Network(t.message))
        }

        val liveStreams = streamsDto.filter { dto ->
            val type = dto.streamType?.trim().orEmpty()
            type.isEmpty() || type.equals("live", ignoreCase = true)
        }.mapNotNull { dto ->
            val streamId = dto.streamId.asLooseString() ?: return@mapNotNull null
            val channelName = dto.name?.trim()?.takeIf { it.isNotEmpty() } ?: "Channel $streamId"
            Triple(streamId, channelName, dto)
        }

        if (liveStreams.isEmpty()) {
            return XtreamImportResult.Failure(XtreamImportError.EmptyLiveList)
        }

        val now = nowEpochMs()
        val existing = repository.getPlaylist(playlistId)
        val playlistName = name?.trim()?.takeIf { it.isNotEmpty() }
            ?: existing?.name
            ?: auth.userInfo.username?.takeIf { it.isNotBlank() }
            ?: "XTREAM"

        val playlist = Playlist(
            id = playlistId,
            name = playlistName,
            sourceType = SourceType.XTREAM,
            xtreamServerUrl = base,
            xtreamUsername = user,
            xtreamPassword = pass,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            channelCount = liveStreams.size.toLong(),
        )

        val categories = categoriesDto.mapIndexedNotNull { index, dto ->
            val id = dto.categoryId.asLooseString() ?: return@mapIndexedNotNull null
            val catName = dto.categoryName?.trim()?.takeIf { it.isNotEmpty() } ?: "Category $id"
            Category(
                id = categoryId(playlistId, id),
                playlistId = playlistId,
                name = catName,
                sortOrder = index.toLong(),
            )
        }
        val categoryByRemoteId = categoriesDto.mapNotNull { dto ->
            val remoteId = dto.categoryId.asLooseString() ?: return@mapNotNull null
            remoteId to categoryId(playlistId, remoteId)
        }.toMap()

        val channels = liveStreams.mapIndexed { index, (streamId, channelName, dto) ->
            val remoteCategory = dto.categoryId.asLooseString()
            val streamUrl = XtreamUrlBuilder.liveStreamUrl(base, user, pass, streamId)
            Channel(
                id = channelId(playlistId, streamId),
                playlistId = playlistId,
                categoryId = remoteCategory?.let { categoryByRemoteId[it] },
                name = channelName,
                streamUrl = streamUrl,
                logoUrl = dto.streamIcon?.trim()?.takeIf { it.isNotEmpty() },
                isFavorite = false,
                sortOrder = index.toLong(),
            )
        }

        // Ensure categories exist for any stream category ids missing from category list
        val usedCategoryIds = channels.mapNotNull { it.categoryId }.toSet()
        val finalCategories = buildList {
            addAll(categories)
            var extraIndex = categories.size
            usedCategoryIds.forEach { catId ->
                if (none { it.id == catId }) {
                    add(
                        Category(
                            id = catId,
                            playlistId = playlistId,
                            name = "Category",
                            sortOrder = extraIndex.toLong(),
                        ),
                    )
                    extraIndex++
                }
            }
        }

        return try {
            if (refreshExisting) {
                if (!repository.replaceExistingPlaylistContent(playlist, categories, channels)) {
                    return XtreamImportResult.Failure(XtreamImportError.Unexpected(null))
                }
            } else {
                repository.upsertPlaylist(playlist)
                repository.replacePlaylistContent(
                    playlistId = playlistId,
                    categories = finalCategories,
                    channels = channels,
                    preserveFavorites = true,
                )
            }
            XtreamImportResult.Success(
                playlistId = playlistId,
                channelCount = channels.size,
                categoryCount = finalCategories.size,
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            XtreamImportResult.Failure(XtreamImportError.Unexpected(t.message))
        }
    }

    private fun categoryId(playlistId: String, remoteId: String): String =
        "xcat_${stableHash("$playlistId|$remoteId")}"

    private fun channelId(playlistId: String, streamId: String): String =
        "xch_${stableHash("$playlistId|$streamId")}"

    private fun stableHash(input: String): String {
        var hash = 0xcbf29ce484222325UL
        for (char in input) {
            hash = hash xor char.code.toULong()
            hash *= 0x100000001b3UL
        }
        return hash.toString(16)
    }
}
