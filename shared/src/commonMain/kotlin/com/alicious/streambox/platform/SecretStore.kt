package com.alicious.streambox.platform

/** Small key/value store for secrets (access tokens). Backed by Keychain on iOS and Keystore on Android. */
interface SecretStore {
    fun get(key: String): String?
    fun set(key: String, value: String)
    fun remove(key: String)
}

class InMemorySecretStore : SecretStore {
    private val values = mutableMapOf<String, String>()
    override fun get(key: String): String? = values[key]
    override fun set(key: String, value: String) { values[key] = value }
    override fun remove(key: String) { values.remove(key) }
}

fun mediaServerTokenKey(playlistId: String): String = "media_server_token:$playlistId"
