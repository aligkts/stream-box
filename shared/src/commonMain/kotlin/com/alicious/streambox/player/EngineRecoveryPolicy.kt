package com.alicious.streambox.player

/**
 * What is playing when an error arrives. Casts stay native-only. A media-server item has the candidates
 * `[direct, transcode]`: compatibility is tried on direct only, then transcode (the server already converts it).
 */
enum class RecoveryMedia { Channel, LocalVideo, Cast, ServerItem }

data class RecoveryInput(
    val kind: PlaybackErrorKind,
    val onCompatibility: Boolean,
    val compatibilityChosenAutomatically: Boolean,
    /** False when no compatibility engine exists, or it was already tried automatically on this candidate. */
    val compatibilityAvailable: Boolean,
    val media: RecoveryMedia,
    val candidateIndex: Int,
    val candidateCount: Int,
    val externalVideoRouteActive: Boolean,
)

sealed interface RecoveryStep {
    data object SwitchToCompatibility : RecoveryStep
    data object NextCandidate : RecoveryStep
    data object GiveUp : RecoveryStep
}

/** Engine first, then backups: at most two engine attempts per candidate. */
fun nextRecoveryStep(input: RecoveryInput): RecoveryStep = with(input) {
    when {
        !onCompatibility && kind.engineSwitchable && compatibilityAvailable &&
            media != RecoveryMedia.Cast && !(media == RecoveryMedia.ServerItem && candidateIndex > 0) &&
            !externalVideoRouteActive -> RecoveryStep.SwitchToCompatibility
        onCompatibility && !compatibilityChosenAutomatically -> RecoveryStep.GiveUp
        (media == RecoveryMedia.Channel || media == RecoveryMedia.ServerItem) &&
            candidateIndex + 1 < candidateCount -> RecoveryStep.NextCandidate
        else -> RecoveryStep.GiveUp
    }
}
