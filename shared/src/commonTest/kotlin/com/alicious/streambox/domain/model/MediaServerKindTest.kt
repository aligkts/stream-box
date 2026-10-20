package com.alicious.streambox.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaServerKindTest {
    @Test fun knownValuesRoundTrip() {
        MediaServerKind.entries.forEach { assertEquals(it, MediaServerKind.fromStorage(it.name)) }
    }

    @Test fun unknownValueIsNullNotACrash() {
        assertNull(MediaServerKind.fromStorage("PLEX"))
        assertNull(MediaServerKind.fromStorage(""))
    }
}
