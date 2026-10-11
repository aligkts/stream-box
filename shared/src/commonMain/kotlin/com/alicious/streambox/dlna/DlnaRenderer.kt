package com.alicious.streambox.dlna

import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface DlnaStatus {
    data object Waiting : DlnaStatus
    data class Receiving(val title: String?) : DlnaStatus
    data object QuotaExceeded : DlnaStatus
}

/**
 * The UPnP MediaRenderer behaviour: turns control actions from a sender app into
 * [PlaybackSession] calls. Received URLs and titles are never logged or sent to analytics.
 */
class DlnaRenderer(
    private val session: PlaybackSession,
    private val quota: CastQuota,
    private val analytics: Analytics,
    private val scope: CoroutineScope,
) {
    private val _status = MutableStateFlow<DlnaStatus>(DlnaStatus.Waiting)
    val status: StateFlow<DlnaStatus> = _status.asStateFlow()

    private var uri: String? = null
    private var title: String? = null
    private var started = false
    private var loadId = 0

    suspend fun handle(request: SoapRequest): SoapResult = when (request.service) {
        "avtransport" -> avTransport(request)
        "rendering" -> renderingControl(request)
        "connection" -> connectionManager(request)
        else -> invalidAction()
    }

    /** Forgets the loaded media. Playback that is already running is left alone. */
    fun reset() {
        uri = null
        title = null
        started = false
        loadId++
        _status.value = DlnaStatus.Waiting
    }

    private suspend fun avTransport(request: SoapRequest): SoapResult {
        fun ok(values: Map<String, String> = emptyMap()) = Soap.response("avtransport", request.action, values)
        return when (request.action) {
            "SetAVTransportURI" -> setUri(request)
            "Play" -> play()
            "Pause" -> {
                if (playingThisCast()) session.pause()
                ok()
            }
            "Stop" -> {
                if (playingThisCast()) session.stop()
                started = false
                if (uri != null) _status.value = DlnaStatus.Waiting
                ok()
            }
            "Seek" -> Soap.fault(710, "Seek mode not supported")
            "GetTransportInfo" -> ok(
                mapOf(
                    "CurrentTransportState" to transportState(),
                    "CurrentTransportStatus" to "OK",
                    "CurrentSpeed" to "1",
                ),
            )
            "GetPositionInfo" -> ok(
                mapOf(
                    "Track" to if (uri == null) "0" else "1",
                    "TrackDuration" to NOT_IMPLEMENTED,
                    "TrackMetaData" to "",
                    "TrackURI" to uri.orEmpty(),
                    "RelTime" to NOT_IMPLEMENTED,
                    "AbsTime" to NOT_IMPLEMENTED,
                    "RelCount" to "2147483647",
                    "AbsCount" to "2147483647",
                ),
            )
            "GetMediaInfo" -> ok(
                mapOf(
                    "NrTracks" to if (uri == null) "0" else "1",
                    "MediaDuration" to NOT_IMPLEMENTED,
                    "CurrentURI" to uri.orEmpty(),
                    "CurrentURIMetaData" to "",
                    "NextURI" to "",
                    "NextURIMetaData" to "",
                    "PlayMedium" to "NETWORK",
                    "RecordMedium" to NOT_IMPLEMENTED,
                    "WriteStatus" to NOT_IMPLEMENTED,
                ),
            )
            "GetDeviceCapabilities" -> ok(
                mapOf("PlayMedia" to "NETWORK", "RecMedia" to NOT_IMPLEMENTED, "RecQualityModes" to NOT_IMPLEMENTED),
            )
            "GetTransportSettings" -> ok(mapOf("PlayMode" to "NORMAL", "RecQualityMode" to NOT_IMPLEMENTED))
            "GetCurrentTransportActions" -> ok(mapOf("Actions" to "Play,Pause,Stop"))
            else -> invalidAction()
        }
    }

    private suspend fun setUri(request: SoapRequest): SoapResult {
        val candidate = request.args["CurrentURI"].orEmpty().trim()
        val scheme = candidate.substringBefore("://", missingDelimiterValue = "").lowercase()
        if (scheme != "http" && scheme != "https") {
            return Soap.fault(714, "Illegal MIME-type")
        }
        analytics.track(AnalyticsEvents.CAST_RECEIVED)
        if (!quota.canStartCast()) {
            analytics.track(AnalyticsEvents.CAST_BLOCKED_QUOTA)
            _status.value = DlnaStatus.QuotaExceeded
            return Soap.fault(801, "Access denied")
        }
        uri = candidate
        title = titleFrom(request.args["CurrentURIMetaData"].orEmpty())
        started = false
        loadId++
        return Soap.response("avtransport", "SetAVTransportURI")
    }

    private fun play(): SoapResult {
        val media = uri ?: return Soap.fault(701, "Transition not available")
        when {
            playingThisCast() && session.state.value is PlaybackState.Paused -> session.resume()
            playingThisCast() && session.state.value !is PlaybackState.Error -> Unit
            else -> {
                started = true
                val load = loadId
                session.playExternal(title, media) {
                    if (load == loadId) scope.launch { quota.recordSuccess() }
                }
            }
        }
        _status.value = DlnaStatus.Receiving(title)
        return Soap.response("avtransport", "Play")
    }

    private fun renderingControl(request: SoapRequest): SoapResult {
        fun ok(values: Map<String, String> = emptyMap()) = Soap.response("rendering", request.action, values)
        return when (request.action) {
            "GetVolume" -> ok(mapOf("CurrentVolume" to "100"))
            // Volume belongs to the car; accept the call so senders do not report an error.
            "SetVolume" -> ok()
            "GetMute" -> ok(mapOf("CurrentMute" to if (session.player.isMuted()) "1" else "0"))
            "SetMute" -> {
                val desired = request.args["DesiredMute"].orEmpty().lowercase()
                session.player.setMuted(desired == "1" || desired == "true" || desired == "yes")
                ok()
            }
            else -> invalidAction()
        }
    }

    private fun connectionManager(request: SoapRequest): SoapResult {
        fun ok(values: Map<String, String>) = Soap.response("connection", request.action, values)
        return when (request.action) {
            "GetProtocolInfo" -> ok(mapOf("Source" to "", "Sink" to SINK_PROTOCOLS))
            "GetCurrentConnectionIDs" -> ok(mapOf("ConnectionIDs" to "0"))
            "GetCurrentConnectionInfo" -> ok(
                mapOf(
                    "RcsID" to "0",
                    "AVTransportID" to "0",
                    "ProtocolInfo" to "",
                    "PeerConnectionManager" to "",
                    "PeerConnectionID" to "-1",
                    "Direction" to "Input",
                    "Status" to "OK",
                ),
            )
            else -> invalidAction()
        }
    }

    private fun playingThisCast(): Boolean = started && session.external.value != null

    private fun transportState(): String = when {
        uri == null -> "NO_MEDIA_PRESENT"
        !playingThisCast() -> "STOPPED"
        else -> when (session.state.value) {
            is PlaybackState.Buffering, PlaybackState.Idle -> "TRANSITIONING"
            is PlaybackState.Playing, PlaybackState.Ready -> "PLAYING"
            is PlaybackState.Paused -> "PAUSED_PLAYBACK"
            is PlaybackState.Error, PlaybackState.Ended -> "STOPPED"
        }
    }

    /** The metadata argument is a DIDL-Lite document; its text content is escaped once more. */
    private fun titleFrom(metadata: String): String? =
        Regex("""<dc:title[^>]*>(.*?)</dc:title>""", RegexOption.DOT_MATCHES_ALL)
            .find(metadata)?.groupValues?.get(1)
            ?.let(Soap::unescape)?.trim()?.takeIf { it.isNotEmpty() }

    private fun invalidAction() = Soap.fault(401, "Invalid Action")

    private companion object {
        const val NOT_IMPLEMENTED = "NOT_IMPLEMENTED"
        val SINK_PROTOCOLS = listOf(
            "application/vnd.apple.mpegurl",
            "application/x-mpegURL",
            "video/mp4",
            "video/mp2t",
            "video/quicktime",
            "audio/mpeg",
            "audio/mp4",
        ).joinToString(",") { "http-get:*:$it:*" }
    }
}
