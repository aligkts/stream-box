package com.alicious.streambox.domain.playlist

import com.alicious.streambox.data.network.StreamProbe
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.ChannelHealthRepository
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.util.nowEpochMs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Checks M3U channels in the background so dead ones can be hidden.
 *
 * Xtream playlists are never checked: each probe would count against the account's connection
 * limit. Results are only stored once some channel in the run has answered, so a phone that is
 * offline does not mark every channel dead; a later batch where nothing answers is only stored if
 * a channel that answered earlier still does.
 */
class ChannelHealthChecker(
    private val playlists: PlaylistRepository,
    private val health: ChannelHealthRepository,
    private val settings: SettingsRepository,
    private val probe: StreamProbe,
    private val now: () -> Long = ::nowEpochMs,
    private val maxAgeMillis: Long = 6 * 60 * 60 * 1000L,
    private val concurrency: Int = 4,
    private val batchSize: Int = 40,
) {
    private val running = Mutex()

    /** Returns at once when a check is already running or hiding is turned off. */
    suspend fun checkAll() {
        if (!running.tryLock()) return
        try {
            if (!settings.observeHideUnavailable().first()) return
            playlists.observePlaylists().first()
                .filter { it.sourceType == SourceType.M3U }
                .forEach { check(it) }
        } finally {
            running.unlock()
        }
    }

    /** A channel that just played is evidently available. */
    suspend fun markAvailable(channelId: String) {
        health.record(mapOf(channelId to true), now())
    }

    private suspend fun check(playlist: Playlist) {
        val fresh = health.checkedSince(playlist.id, now() - maxAgeMillis)
        val due = playlists.observeChannels(playlist.id).first().filter { it.id !in fresh }
        if (due.isEmpty()) return
        val userAgent = playlist.userAgent?.trim()?.takeIf { it.isNotEmpty() }
            ?: settings.getDefaultUserAgent().trim().takeIf { it.isNotEmpty() }

        var lastGood: Channel? = null
        val pending = mutableMapOf<String, Boolean>()
        for (batch in due.chunked(batchSize)) {
            val results = probeAll(batch, userAgent)
            val good = batch.firstOrNull { results[it.id] == true }
            if (good == null && lastGood != null && probe.check(lastGood.streamUrl, userAgent) != true) {
                return // the network went away mid-run; keep what was stored
            }
            pending += results
            if (good != null) lastGood = good
            if (lastGood != null) {
                health.record(pending.toMap(), now())
                pending.clear()
            }
        }
    }

    private suspend fun probeAll(channels: List<Channel>, userAgent: String?): Map<String, Boolean> {
        val gate = Semaphore(concurrency)
        return coroutineScope {
            channels.map { channel ->
                async { gate.withPermit { channel.id to probe.check(channel.streamUrl, userAgent) } }
            }.awaitAll()
        }.mapNotNull { (id, result) -> result?.let { id to it } }.toMap()
    }
}
