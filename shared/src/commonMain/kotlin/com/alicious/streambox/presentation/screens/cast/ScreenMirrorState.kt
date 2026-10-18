package com.alicious.streambox.presentation.screens.cast

import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.mirror_active_body
import com.alicious.streambox.resources.mirror_blocked_body
import com.alicious.streambox.resources.mirror_failed_body
import com.alicious.streambox.resources.mirror_idle_body
import com.alicious.streambox.resources.mirror_no_picture_body
import com.alicious.streambox.resources.mirror_unavailable_body
import com.alicious.streambox.resources.mirror_waiting_body
import org.jetbrains.compose.resources.StringResource

enum class ScreenMirrorPhase { UNAVAILABLE, IDLE, WAITING, NO_PICTURE, MIRRORING, BLOCKED, PAUSED, FAILED }

/** Maps the mirroring session's raw status (see `ScreenMirrorControl.status`) to what the screen shows. */
internal fun screenMirrorPhase(carConnected: Boolean, raw: String): ScreenMirrorPhase = when {
    !carConnected -> ScreenMirrorPhase.UNAVAILABLE
    raw == "unavailable" -> ScreenMirrorPhase.UNAVAILABLE
    raw == "waiting" -> ScreenMirrorPhase.WAITING
    raw == "noPicture" -> ScreenMirrorPhase.NO_PICTURE
    raw == "mirroring" -> ScreenMirrorPhase.MIRRORING
    raw == "blocked" -> ScreenMirrorPhase.BLOCKED
    raw == "paused" -> ScreenMirrorPhase.PAUSED
    raw == "failed" -> ScreenMirrorPhase.FAILED
    else -> ScreenMirrorPhase.IDLE
}

/** The explanatory line under the phase title; null when the title says it all. */
internal fun mirrorPhaseBody(phase: ScreenMirrorPhase): StringResource? = when (phase) {
    ScreenMirrorPhase.UNAVAILABLE -> Res.string.mirror_unavailable_body
    ScreenMirrorPhase.IDLE -> Res.string.mirror_idle_body
    ScreenMirrorPhase.WAITING -> Res.string.mirror_waiting_body
    ScreenMirrorPhase.NO_PICTURE -> Res.string.mirror_no_picture_body
    ScreenMirrorPhase.MIRRORING -> Res.string.mirror_active_body
    ScreenMirrorPhase.BLOCKED -> Res.string.mirror_blocked_body
    ScreenMirrorPhase.PAUSED -> null
    ScreenMirrorPhase.FAILED -> Res.string.mirror_failed_body
}

enum class GuideMethod { MIRROR, DLNA_CAST, PROTECTED }

/** [verifiedOnDevice] flips to true only from P1.9 on-device evidence. */
data class SenderAppGuide(val app: String, val method: GuideMethod, val verifiedOnDevice: Boolean)

val senderAppGuides: List<SenderAppGuide> = listOf(
    SenderAppGuide("YouTube", GuideMethod.MIRROR, false),
    SenderAppGuide("Twitch", GuideMethod.MIRROR, false),
    SenderAppGuide("Instagram", GuideMethod.MIRROR, false),
    SenderAppGuide("Safari", GuideMethod.MIRROR, false),
    SenderAppGuide("Web Video Caster", GuideMethod.DLNA_CAST, false),
    SenderAppGuide("Netflix", GuideMethod.PROTECTED, false),
    SenderAppGuide("Disney+", GuideMethod.PROTECTED, false),
    SenderAppGuide("Apple TV", GuideMethod.PROTECTED, false),
)
