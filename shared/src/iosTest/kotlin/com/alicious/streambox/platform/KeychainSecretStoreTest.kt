package com.alicious.streambox.platform

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull
import kotlin.test.fail

class KeychainSecretStoreTest {
    private val store = KeychainSecretStore(service = "com.alicious.streambox.secrets.test")
    private val keyA = "test:a"
    private val keyB = "test:b"

    /**
     * The simulator test binary has no usable keychain on some hosts: errSecMissingEntitlement (-34018) or
     * errSecNotAvailable (-25291). In that case the test is skipped (printed) and the store is verified in-app (Task 8).
     */
    private fun keychainUsable(): Boolean {
        val status = store.addItem(keyA, "probe")
        store.remove(keyA)
        if (status == 0) return true
        if (status == -34018 || status == -25291) {
            println("SKIPPED KeychainSecretStoreTest: keychain unavailable in test process (OSStatus $status)")
            return false
        }
        fail("Unexpected keychain add status $status")
    }

    @AfterTest fun cleanUp() {
        store.remove(keyA)
        store.remove(keyB)
    }

    @Test fun roundTrip() {
        if (!keychainUsable()) return
        store.set(keyA, "a")
        assertEquals("a", store.get(keyA))
        store.set(keyA, "b")
        assertEquals("b", store.get(keyA))
        store.remove(keyA)
        assertNull(store.get(keyA))
    }

    @Test fun keysAreIndependent() {
        if (!keychainUsable()) return
        store.set(keyA, "1")
        store.set(keyB, "2")
        assertEquals("1", store.get(keyA))
        assertEquals("2", store.get(keyB))
        store.remove(keyA)
        assertNull(store.get(keyA))
        assertEquals("2", store.get(keyB))
    }

    @Test fun failedWriteThrowsFixedMessage() {
        if (keychainUsable()) {
            // A usable keychain cannot be made to fail here; the failure path is covered when it is unavailable.
            store.set(keyA, "secret-value")
            assertEquals("secret-value", store.get(keyA))
            return
        }
        val error = assertFailsWith<SecretStoreWriteException> { store.set(keyA, "secret-value") }
        val message = error.message.orEmpty()
        assertTrue(message.startsWith("Keychain write failed (OSStatus "), message)
        assertFalse(message.contains("secret-value"))
        assertFalse(message.contains(keyA))
    }
}
