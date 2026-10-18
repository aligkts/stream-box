package com.alicious.streambox.domain.playlist

import com.alicious.streambox.data.network.ProbeOutcome
import com.alicious.streambox.data.network.StreamProbe
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.domain.repository.ChannelHealthRepository
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.util.nowEpochMs
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Checks channels in the background so dead ones can be hidden.
 *
 * M3U playlists are always checked, [concurrency] at a time. Xtream playlists are only checked
 * when [optIn] is on for that playlist, because each probe uses one of the account's connections:
 * one channel at a time, only while [playbackIdle], cancelled as soon as playback starts (the
 * probe in flight is discarded), and the whole Xtream pass stops at the first connection-limit
 * answer without marking that channel.
 *
 * Results are only stored once some channel in the run has answered, so a phone that is offline
 * does not mark every channel dead; a later batch where nothing answers is only stored if a
 * channel that answered earlier still does. URLs are never logged: Xtream ones carry the password.
 */
class ChannelHealthChecker(
    private val playlists: PlaylistRepository,
    private val health: ChannelHealthRepository,
    private val settings: SettingsRepository,
    private val probe: StreamProbe,
    private val optIn: XtreamHealthOptIn,
    private val playbackIdle: Flow<Boolean> = flowOf(true),
    private val now: () -> Long = ::nowEpochMs,
    private val maxAgeMillis: Long = 6 * 60 * 60 * 1000L,
    private val concurrency: Int = 4,
    private val batchSize: Int = 40,
    private val xtreamBatchSize: Int = 10,
) {
    private val running = Mutex()

    /** Returns at once when a check is already running or hiding is turned off. */
    suspend fun checkAll() {
        if (!running.tryLock()) return
        try {
            if (!settings.observeHideUnavailable().first()) return
            val all = playlists.observePlaylists().first()
            all.filter { it.sourceType == SourceType.M3U }.forEach { check(it) }
            val xtream = all.filter { it.sourceType == SourceType.XTREAM && optIn.isEnabled(it.id) }
            if (xtream.isNotEmpty()) checkXtreamWhileIdle(xtream)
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

    /** Runs the Xtream pass only while nothing plays; playback starting cancels it. */
    private suspend fun checkXtreamWhileIdle(xtream: List<Playlist>) {
        if (!playbackIdle.first()) return
        coroutineScope {
            val pass = launch(start = CoroutineStart.LAZY) {
                for (playlist in xtream) {
                    if (!checkXtream(playlist)) break
                }
            }
            val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
                playbackIdle.first { !it }
                pass.cancel()
            }
            pass.start()
            pass.join()
            watcher.cancel()
        }
    }

    /**
     * Probes one channel at a time. Returns false when the account hit its connection limit and
     * the rest of the Xtream pass must stop; the channel that got that answer is not recorded,
     * nor is the unrecorded part of its batch.
     */
    private suspend fun checkXtream(playlist: Playlist): Boolean {
        val fresh = health.checkedSince(playlist.id, now() - maxAgeMillis)
        val due = playlists.observeChannels(playlist.id).first().filter { it.id !in fresh }
        if (due.isEmpty()) return true
        val userAgent = playlist.userAgent?.trim()?.takeIf { it.isNotEmpty() }
            ?: settings.getDefaultUserAgent().trim().takeIf { it.isNotEmpty() }

        var lastGood: Channel? = null
        val pending = mutableMapOf<String, Boolean>()
        for (batch in due.chunked(xtreamBatchSize)) {
            var good: Channel? = null
            val results = mutableMapOf<String, Boolean>()
            for (channel in batch) {
                when (probe.probe(channel.streamUrl, userAgent)) {
                    ProbeOutcome.ConnectionLimit -> return false
                    ProbeOutcome.Available -> {
                        results[channel.id] = true
                        if (good == null) good = channel
                    }
                    ProbeOutcome.Unavailable -> results[channel.id] = false
                    ProbeOutcome.NotCheckable -> Unit
                }
            }
            if (good == null && lastGood != null) {
                when (probe.probe(lastGood.streamUrl, userAgent)) {
                    ProbeOutcome.Available -> Unit
                    ProbeOutcome.ConnectionLimit -> return false
                    else -> return true // the network went away mid-run; keep what was stored
                }
            }
            pending += results
            if (good != null) lastGood = good
            if (lastGood != null) {
                currentCoroutineContext().ensureActive() // playback started: drop this batch
                health.record(pending.toMap(), now())
                pending.clear()
            }
        }
        return true
    }
}
