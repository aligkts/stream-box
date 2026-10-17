package com.alicious.streambox.player

/** What is playing when an error arrives. Casts stay native-only. */
enum class RecoveryMedia { Channel, LocalVideo, Cast }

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
            media != RecoveryMedia.Cast && !externalVideoRouteActive -> RecoveryStep.SwitchToCompatibility
        onCompatibility && !compatibilityChosenAutomatically -> RecoveryStep.GiveUp
        media == RecoveryMedia.Channel && candidateIndex + 1 < candidateCount -> RecoveryStep.NextCandidate
        else -> RecoveryStep.GiveUp
    }
}
