package com.alicious.streambox.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/** Keychain-backed [SecretStore]. Never logs keys' values. */
@OptIn(ExperimentalForeignApi::class)
class KeychainSecretStore(
    private val service: String = "com.alicious.streambox.secrets",
) : SecretStore {

    override fun get(key: String): String? = withQuery(key) { query ->
        CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
        CFDictionaryAddValue(query, kSecMatchLimit, kSecMatchLimitOne)
        memScoped {
            val result = alloc<CFTypeRefVar>()
            if (SecItemCopyMatching(query, result.ptr) != errSecSuccess) return@memScoped null
            val data = CFBridgingRelease(result.value) as? NSData ?: return@memScoped null
            NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
        }
    }

    override fun set(key: String, value: String) {
        val status = addItem(key, value)
        if (status != errSecSuccess) throw SecretStoreWriteException("Keychain write failed (OSStatus $status)")
    }

    /** Update in place, else add; the old value survives a failed write. Returns the OSStatus (never the value). */
    internal fun addItem(key: String, value: String): Int {
        val data = (value as NSString).dataUsingEncoding(NSUTF8StringEncoding) ?: return -1
        val dataRef = CFBridgingRetain(data)
        try {
            val updated = withQuery(key) { query ->
                val changes = newDictionary()
                try {
                    CFDictionaryAddValue(changes, kSecValueData, dataRef)
                    SecItemUpdate(query, changes)
                } finally {
                    CFRelease(changes)
                }
            }
            if (updated != errSecItemNotFound) return updated
            return withQuery(key) { query ->
                CFDictionaryAddValue(query, kSecValueData, dataRef)
                CFDictionaryAddValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                SecItemAdd(query, null)
            }
        } finally {
            CFRelease(dataRef)
        }
    }

    override fun remove(key: String) {
        withQuery(key) { SecItemDelete(it) }
    }

    private fun newDictionary() =
        CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)

    /** Builds the base query, runs [block], and releases every +1 CF object created for it. */
    private fun <T> withQuery(key: String, block: (CFDictionaryRef?) -> T): T {
        val dict = newDictionary()
        val serviceRef = CFBridgingRetain(service)
        val accountRef = CFBridgingRetain(key)
        try {
            CFDictionaryAddValue(dict, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(dict, kSecAttrService, serviceRef)
            CFDictionaryAddValue(dict, kSecAttrAccount, accountRef)
            return block(dict)
        } finally {
            CFRelease(dict)
            CFRelease(serviceRef)
            CFRelease(accountRef)
        }
    }
}
