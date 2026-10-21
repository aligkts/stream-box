package com.alicious.streambox.fakes

import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.domain.model.Category
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.repository.ChannelHealthRepository
import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.domain.search.searchKey
import com.alicious.streambox.player.PlaybackErrorKind
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.StreamPlayer
import com.alicious.streambox.player.SubtitleTrack
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class FakeStreamPlayer : StreamPlayer {
    val mutableState = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    override val state: StateFlow<PlaybackState> = mutableState

    val mediaCalls = mutableListOf<Pair<String, String?>>()
    var released = false
    var retryCount = 0
    private var muted = false

    override fun setMedia(url: String, userAgent: String?) {
        mediaCalls += url to userAgent
        mutableState.value = PlaybackState.Buffering
    }

    override fun play() { mutableState.value = PlaybackState.Playing }
    override fun pause() { mutableState.value = PlaybackState.Paused }
    override fun togglePlayPause() {
        if (mutableState.value == PlaybackState.Playing) pause() else play()
    }
    override fun setMuted(muted: Boolean) { this.muted = muted }
    override fun isMuted(): Boolean = muted
    override fun retry() { retryCount++ }

    var position = 0L
    val seeks = mutableListOf<Long>()
    var duration: Long? = null
    override fun durationMillis(): Long? = duration
    var positionReads = 0
    override fun positionMillis(): Long { positionReads++; return position }
    override fun seekTo(millis: Long) { seeks += millis; position = millis }
    override fun release() {
        released = true
        mutableState.value = PlaybackState.Idle
    }

    val subtitleTracksFlow = MutableStateFlow<List<SubtitleTrack>>(emptyList())
    val selectedSubtitleFlow = MutableStateFlow<String?>(null)
    val subtitleSelections = mutableListOf<String?>()
    override val subtitleTracks: StateFlow<List<SubtitleTrack>> get() = subtitleTracksFlow
    override val selectedSubtitleId: StateFlow<String?> get() = selectedSubtitleFlow
    override fun selectSubtitle(id: String?) {
        subtitleSelections += id
        selectedSubtitleFlow.value = id
    }

    override var externalVideoRouteActive = false
    override var pictureInPictureActive = false

    /** Reports a classified playback failure, as a native or compatibility backend would. */
    fun end() { mutableState.value = PlaybackState.Ended }

    fun fail(kind: PlaybackErrorKind) { mutableState.value = PlaybackState.Error("x", kind) }
}

class FakePlaylistRepository(
    playlists: List<Playlist> = emptyList(),
    categories: List<Category> = emptyList(),
    channels: List<Channel> = emptyList(),
) : PlaylistRepository {
    val playlists = MutableStateFlow(playlists)
    val categories = MutableStateFlow(categories)
    val channels = MutableStateFlow(channels)
    val watched = mutableListOf<String>()

    override fun observePlaylists(): Flow<List<Playlist>> = playlists
    override fun observePlaylist(id: String): Flow<Playlist?> =
        playlists.map { list -> list.firstOrNull { it.id == id } }
    override fun observeCategories(playlistId: String): Flow<List<Category>> =
        categories.map { list -> list.filter { it.playlistId == playlistId } }
    override fun observeChannels(playlistId: String, categoryId: String?, query: String?): Flow<List<Channel>> =
        channels.map { list ->
            list.filter { it.playlistId == playlistId && (categoryId == null || it.categoryId == categoryId) }
        }
    override fun observeFavorites(): Flow<List<Channel>> = channels.map { list -> list.filter { it.isFavorite } }
    override fun observeChannel(id: String): Flow<Channel?> = channels.map { list -> list.firstOrNull { it.id == id } }
    override fun observeRecents(): Flow<List<Channel>> = flowOf(emptyList())
    override suspend fun getPlaylist(id: String): Playlist? = playlists.value.firstOrNull { it.id == id }
    override suspend fun getChannel(id: String): Channel? = channels.value.firstOrNull { it.id == id }
    override suspend fun upsertPlaylist(playlist: Playlist) {
        playlists.value = playlists.value.filterNot { it.id == playlist.id } + playlist
    }
    override suspend fun deletePlaylist(id: String) {
        playlists.value = playlists.value.filterNot { it.id == id }
        channels.value = channels.value.filterNot { it.playlistId == id }
    }
    override suspend fun replacePlaylistContent(
        playlistId: String,
        categories: List<Category>,
        channels: List<Channel>,
        preserveFavorites: Boolean,
    ) {
        this.categories.value = this.categories.value.filterNot { it.playlistId == playlistId } + categories
        this.channels.value = this.channels.value.filterNot { it.playlistId == playlistId } + channels
    }
    override suspend fun replaceExistingPlaylistContent(playlist: Playlist, categories: List<Category>, channels: List<Channel>): Boolean {
        if (getPlaylist(playlist.id) == null) return false
        val favorites = this.channels.value.filter { it.isFavorite }.map { it.id }.toSet()
        upsertPlaylist(playlist)
        replacePlaylistContent(playlist.id, categories, channels.map { it.copy(isFavorite = it.isFavorite || it.id in favorites) }, true)
        return true
    }
    override suspend fun setFavorite(channelId: String, isFavorite: Boolean) {
        channels.value = channels.value.map { if (it.id == channelId) it.copy(isFavorite = isFavorite) else it }
    }
    override suspend fun markWatched(channelId: String) { watched += channelId }
    override suspend fun searchChannels(tokens: List<String>, limit: Int, hideUnavailable: Boolean): List<Channel> =
        channels.value.filter { channel ->
            val key = searchKey(channel.name)
            tokens.isNotEmpty() && tokens.all { key.contains(it) }
        }.take(limit)
}

class FakeSettingsRepository(var defaultUserAgent: String = "") : SettingsRepository {
    override fun observeOnboardingCompleted(): Flow<Boolean> = flowOf(true)
    override suspend fun setOnboardingCompleted(completed: Boolean) = Unit
    override fun observeDefaultUserAgent(): Flow<String> = flowOf(defaultUserAgent)
    override suspend fun getDefaultUserAgent(): String = defaultUserAgent
    override suspend fun setDefaultUserAgent(value: String) { defaultUserAgent = value }
    override fun observeAutoPip(): Flow<Boolean> = flowOf(true)
    override suspend fun getAutoPip(): Boolean = true
    override suspend fun setAutoPip(enabled: Boolean) = Unit
    val hideUnavailable = MutableStateFlow(true)
    override fun observeHideUnavailable(): Flow<Boolean> = hideUnavailable
    override suspend fun setHideUnavailable(enabled: Boolean) { hideUnavailable.value = enabled }

    private val refreshOnOpen = MutableStateFlow(false)
    override fun observeRefreshOnOpen(): Flow<Boolean> = refreshOnOpen
    override suspend fun getRefreshOnOpen(): Boolean = refreshOnOpen.value
    override suspend fun setRefreshOnOpen(enabled: Boolean) { refreshOnOpen.value = enabled }
    val values = mutableMapOf<String, String>()
    override suspend fun getValue(key: String): String? = values[key]
    override suspend fun setValue(key: String, value: String) { values[key] = value }
}

class RecordingAnalytics : Analytics {
    val events = mutableListOf<Pair<String, Map<String, String>>>()
    override fun track(event: String, params: Map<String, String>) { events += event to params }
}

class FakeChannelHealthRepository : ChannelHealthRepository {
    /** channel id to (available, checkedAt) */
    val rows = MutableStateFlow<Map<String, Pair<Boolean, Long>>>(emptyMap())
    var channelsOfPlaylist: (String) -> Set<String> = { rows.value.keys }

    override fun observeUnavailableIds(): Flow<Set<String>> =
        rows.map { all -> all.filterValues { !it.first }.keys }
    override suspend fun checkedSince(playlistId: String, sinceMillis: Long): Set<String> =
        rows.value.filter { (id, row) -> id in channelsOfPlaylist(playlistId) && row.second >= sinceMillis }.keys
    override suspend fun record(results: Map<String, Boolean>, atMillis: Long) {
        rows.value = rows.value + results.mapValues { it.value to atMillis }
    }
}

class FakeLocalVideoRepository(videos: List<LocalVideo> = emptyList()) : LocalVideoRepository {
    val videos = MutableStateFlow(videos)

    override fun observeAll(): Flow<List<LocalVideo>> = videos
    override suspend fun get(id: String): LocalVideo? = videos.value.firstOrNull { it.id == id }
    override suspend fun add(title: String, fileName: String, durationMillis: Long, sizeBytes: Long): LocalVideo =
        LocalVideo("v${videos.value.size}", title, fileName, durationMillis, 0, sizeBytes, 0).also { videos.value += it }
    override suspend fun savePosition(id: String, positionMillis: Long) {
        videos.value = videos.value.map { if (it.id == id) it.copy(positionMillis = positionMillis) else it }
    }
    override suspend fun setSubtitleFile(id: String, fileName: String?) {
        videos.value = videos.value.map { if (it.id == id) it.copy(subtitleFileName = fileName) else it }
    }
    override suspend fun delete(id: String) {
        videos.value = videos.value.filterNot { it.id == id }
    }
}
