package com.alicious.streambox.presentation.screens.cast

import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.mirror_no_picture_body
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScreenMirrorStateTest {
    @Test fun noCarIsUnavailableWhateverTheStatus() =
        assertEquals(ScreenMirrorPhase.UNAVAILABLE, screenMirrorPhase(false, "mirroring"))

    @Test fun unavailableStatusWithCarIsUnavailable() =
        assertEquals(ScreenMirrorPhase.UNAVAILABLE, screenMirrorPhase(true, "unavailable"))

    @Test fun mapsEveryRawStatus() {
        assertEquals(ScreenMirrorPhase.IDLE, screenMirrorPhase(true, "idle"))
        assertEquals(ScreenMirrorPhase.WAITING, screenMirrorPhase(true, "waiting"))
        assertEquals(ScreenMirrorPhase.NO_PICTURE, screenMirrorPhase(true, "noPicture"))
        assertEquals(ScreenMirrorPhase.MIRRORING, screenMirrorPhase(true, "mirroring"))
        assertEquals(ScreenMirrorPhase.BLOCKED, screenMirrorPhase(true, "blocked"))
        assertEquals(ScreenMirrorPhase.PAUSED, screenMirrorPhase(true, "paused"))
        assertEquals(ScreenMirrorPhase.FAILED, screenMirrorPhase(true, "failed"))
        assertEquals(ScreenMirrorPhase.IDLE, screenMirrorPhase(true, "somethingNew"))
    }

    @Test fun noPictureCarriesProtectedHint() =
        assertEquals(Res.string.mirror_no_picture_body, mirrorPhaseBody(ScreenMirrorPhase.NO_PICTURE))

    @Test fun guidesSendYouTubeToMirroringAndMarkProtectedApps() {
        assertEquals(GuideMethod.MIRROR, senderAppGuides.single { it.app == "YouTube" }.method)
        assertEquals(GuideMethod.PROTECTED, senderAppGuides.single { it.app == "Netflix" }.method)
        assertTrue(senderAppGuides.none { it.verifiedOnDevice })
    }
}
