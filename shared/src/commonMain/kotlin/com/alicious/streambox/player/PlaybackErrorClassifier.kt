package com.alicious.streambox.player

/** Why native playback failed. Only [engineSwitchable] kinds justify trying the compatibility engine. */
enum class PlaybackErrorKind(val engineSwitchable: Boolean) {
    Codec(true),
    Container(true),
    Transport(true),
    Protected(false),
    Auth(false),
    Network(false),
    Missing(false),
    Unknown(false),
}

data class ErrorCode(val domain: String, val code: Long)

/** Primary error first, then the NSUnderlyingErrorKey chain. Never holds a URL. */
data class NativeErrorFacts(val codes: List<ErrorCode>, val httpStatus: Int? = null)

private const val AV = "AVFoundationErrorDomain"
private const val URL_DOMAIN = "NSURLErrorDomain"
private const val CORE_MEDIA = "CoreMediaErrorDomain"

private val codeTable: Map<String, Map<Long, PlaybackErrorKind>> = mapOf(
    URL_DOMAIN to mapOf(
        -1012L to PlaybackErrorKind.Auth,
        -1013L to PlaybackErrorKind.Auth,
        -1102L to PlaybackErrorKind.Auth, // NoPermissionsToReadFile: primary error of an HLS playlist 403
        -1000L to PlaybackErrorKind.Missing,
        -1100L to PlaybackErrorKind.Missing,
        -1001L to PlaybackErrorKind.Network,
        -1003L to PlaybackErrorKind.Network,
        -1004L to PlaybackErrorKind.Network,
        -1005L to PlaybackErrorKind.Network,
        -1009L to PlaybackErrorKind.Network,
        -1018L to PlaybackErrorKind.Network,
        -1020L to PlaybackErrorKind.Network,
        -1002L to PlaybackErrorKind.Transport,
    ),
    CORE_MEDIA to mapOf(
        -12660L to PlaybackErrorKind.Auth,
        -12938L to PlaybackErrorKind.Missing,
    ),
    AV to mapOf(
        -11831L to PlaybackErrorKind.Protected,
        -11835L to PlaybackErrorKind.Protected,
        -11836L to PlaybackErrorKind.Protected,
        -11821L to PlaybackErrorKind.Codec,
        -11833L to PlaybackErrorKind.Codec,
        -11839L to PlaybackErrorKind.Codec,
        -11855L to PlaybackErrorKind.Codec,
        -11822L to PlaybackErrorKind.Container,
        -11828L to PlaybackErrorKind.Container,
        -11829L to PlaybackErrorKind.Container,
        -11853L to PlaybackErrorKind.Container,
        -11864L to PlaybackErrorKind.Container,
        -11850L to PlaybackErrorKind.Transport,
    ),
)

private val blockingOrder = listOf(
    PlaybackErrorKind.Auth,
    PlaybackErrorKind.Missing,
    PlaybackErrorKind.Network,
    PlaybackErrorKind.Protected,
)

private fun httpKind(status: Int?): PlaybackErrorKind? = when (status) {
    401, 403 -> PlaybackErrorKind.Auth
    404, 410 -> PlaybackErrorKind.Missing
    else -> null
}

fun classifyNativeError(facts: NativeErrorFacts): PlaybackErrorKind {
    val kinds = facts.codes.mapNotNull { codeTable[it.domain]?.get(it.code) } +
        listOfNotNull(httpKind(facts.httpStatus))
    blockingOrder.firstOrNull { it in kinds }?.let { return it }
    return kinds.firstOrNull { it.engineSwitchable } ?: PlaybackErrorKind.Unknown
}

private val nativeSchemes = setOf("http", "https", "file")

/** Cheap check before any native attempt; null means "let the native engine try". */
fun preflightErrorKind(url: String): PlaybackErrorKind? {
    val trimmed = url.trim()
    if (trimmed.isEmpty() || !trimmed.contains("://")) return PlaybackErrorKind.Missing
    val scheme = trimmed.substringBefore("://").lowercase()
    if (scheme.isEmpty()) return PlaybackErrorKind.Missing
    return if (scheme in nativeSchemes) null else PlaybackErrorKind.Transport
}

private val remoteSchemes = setOf("http", "https")

/**
 * Preflight for engines that can also open local content (Android's DefaultDataSource reads file://,
 * content:// and asset://). Channels and casts get http(s) only, so a playlist entry can never open a
 * local or app-private file; file:// is allowed only for one of the user's own videos.
 */
fun streamSchemeErrorKind(url: String, isLocalVideo: Boolean): PlaybackErrorKind? {
    preflightErrorKind(url)?.let { return it }
    val scheme = url.trim().substringBefore("://").lowercase()
    return when {
        scheme in remoteSchemes -> null
        isLocalVideo && scheme == "file" -> null
        else -> PlaybackErrorKind.Transport
    }
}

/** Which Android data source a stream gets: http(s) only, or one that can also read the user's own video files. */
enum class StreamDataSourceKind { HttpOnly, LocalFile }

fun streamDataSourceKind(isLocalVideo: Boolean): StreamDataSourceKind =
    if (isLocalVideo) StreamDataSourceKind.LocalFile else StreamDataSourceKind.HttpOnly
