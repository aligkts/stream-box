package com.alicious.streambox.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InMemorySecretStoreTest {
    @Test fun setGetRemove() {
        val store = InMemorySecretStore()
        store.set("k", "v")
        assertEquals("v", store.get("k"))
        store.remove("k")
        assertNull(store.get("k"))
    }

    @Test fun tokenKeyIsPerPlaylist() {
        assertEquals("media_server_token:p1", mediaServerTokenKey("p1"))
    }
}
