package com.alicious.streambox.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class EngineRecoveryPolicyTest {
    private fun input(
        kind: PlaybackErrorKind = PlaybackErrorKind.Codec,
        onCompatibility: Boolean = false,
        compatibilityChosenAutomatically: Boolean = false,
        compatibilityAvailable: Boolean = true,
        media: RecoveryMedia = RecoveryMedia.Channel,
        candidateIndex: Int = 0,
        candidateCount: Int = 1,
        externalVideoRouteActive: Boolean = false,
    ) = RecoveryInput(
        kind, onCompatibility, compatibilityChosenAutomatically, compatibilityAvailable,
        media, candidateIndex, candidateCount, externalVideoRouteActive,
    )

    @Test fun switchableNativeErrorSwitchesToCompatibility() {
        listOf(PlaybackErrorKind.Codec, PlaybackErrorKind.Container, PlaybackErrorKind.Transport).forEach { kind ->
            assertEquals(RecoveryStep.SwitchToCompatibility, nextRecoveryStep(input(kind = kind, candidateCount = 2)))
        }
        assertEquals(RecoveryStep.SwitchToCompatibility, nextRecoveryStep(input(media = RecoveryMedia.LocalVideo)))
    }

    @Test fun manualCompatibilityFailureGivesUp() {
        assertEquals(
            RecoveryStep.GiveUp,
            nextRecoveryStep(input(onCompatibility = true, compatibilityChosenAutomatically = false, candidateCount = 3)),
        )
    }

    @Test fun nonSwitchableNativeErrorMovesToNextCandidate() {
        listOf(
            PlaybackErrorKind.Network, PlaybackErrorKind.Auth, PlaybackErrorKind.Missing,
            PlaybackErrorKind.Protected, PlaybackErrorKind.Unknown,
        ).forEach { kind ->
            assertEquals(RecoveryStep.NextCandidate, nextRecoveryStep(input(kind = kind, candidateCount = 2)))
        }
    }

    @Test fun nonChannelWithoutSwitchGivesUp() {
        assertEquals(RecoveryStep.GiveUp, nextRecoveryStep(input(kind = PlaybackErrorKind.Network, media = RecoveryMedia.LocalVideo, candidateCount = 2)))
        assertEquals(RecoveryStep.GiveUp, nextRecoveryStep(input(kind = PlaybackErrorKind.Network, candidateCount = 1)))
    }

    @Test fun castNeverSwitches() {
        PlaybackErrorKind.entries.forEach { kind ->
            assertEquals(RecoveryStep.GiveUp, nextRecoveryStep(input(kind = kind, media = RecoveryMedia.Cast)))
        }
    }

    @Test fun unavailableCompatibilityFallsToBackups() {
        assertEquals(
            RecoveryStep.NextCandidate,
            nextRecoveryStep(input(compatibilityAvailable = false, candidateIndex = 0, candidateCount = 2)),
        )
    }

    @Test fun externalVideoRouteSuppressesAutoSwitch() {
        assertEquals(RecoveryStep.NextCandidate, nextRecoveryStep(input(externalVideoRouteActive = true, candidateCount = 2)))
        assertEquals(RecoveryStep.GiveUp, nextRecoveryStep(input(externalVideoRouteActive = true, candidateCount = 1)))
        assertNotEquals<RecoveryStep>(
            RecoveryStep.SwitchToCompatibility,
            nextRecoveryStep(input(externalVideoRouteActive = true, media = RecoveryMedia.LocalVideo)),
        )
    }

    @Test fun autoCompatibilityFailureMovesToNextCandidate() {
        assertEquals(
            RecoveryStep.NextCandidate,
            nextRecoveryStep(input(onCompatibility = true, compatibilityChosenAutomatically = true, candidateIndex = 0, candidateCount = 2)),
        )
    }

    @Test fun lastCandidateGivesUp() {
        assertEquals(
            RecoveryStep.GiveUp,
            nextRecoveryStep(input(onCompatibility = true, compatibilityChosenAutomatically = true, candidateIndex = 1, candidateCount = 2)),
        )
        assertEquals(RecoveryStep.GiveUp, nextRecoveryStep(input(kind = PlaybackErrorKind.Auth, candidateIndex = 1, candidateCount = 2)))
    }
}
