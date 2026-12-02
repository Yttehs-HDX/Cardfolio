package com.shettydev.cardfolio.wealthfolio
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import com.shettydev.cardfolio.AppLocale
import com.shettydev.cardfolio.CardfolioResources
import com.shettydev.cardfolio.toByteArray

import platform.CoreFoundation.CFTypeRefVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Security.errSecDuplicateItem
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate

/** Device-only Keychain credentials; secrets never enter the portable backup. */
internal class KeychainCredentialStore : CredentialStore {
    private val service = "com.shettydev.cardfolio.wealthfolio"

    override fun save(id: String, secret: String) {
        val query = query(id)
        val data = secret.encodeToByteArray().usePinned { NSData.create(bytes = it.addressOf(0), length = secret.encodeToByteArray().size.toULong()) }
        val values = dictionary(2).also {
            add(it, kSecValueData, data)
            add(it, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
        }
        val attributes = dictionary(5).also {
            add(it, kSecClass, kSecClassGenericPassword)
            add(it, kSecAttrService, service)
            add(it, kSecAttrAccount, id)
            add(it, kSecValueData, data)
            add(it, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
        }
        try {
            val status = SecItemAdd(attributes, null)
            if (status == errSecDuplicateItem) {
                check(SecItemUpdate(query, values) == errSecSuccess) { AppLocale.text(CardfolioResources.string.error_credentials_save) }
            } else {
                check(status == errSecSuccess) { AppLocale.text(CardfolioResources.string.error_credentials_save) }
            }
        } finally {
            CFRelease(attributes)
            CFRelease(values)
            CFRelease(query)
        }
    }

    override fun load(id: String): String? {
        val query = query(id)
        add(query, kSecReturnData, kCFBooleanTrue)
        return try {
            memScoped {
                val result = alloc<CFTypeRefVar>()
                when (SecItemCopyMatching(query, result.ptr)) {
                    errSecItemNotFound -> null
                    errSecSuccess -> (CFBridgingRelease(result.value) as? NSData)
                        ?.toByteArray()?.decodeToString()
                        ?: error(AppLocale.text(CardfolioResources.string.error_credentials_corrupt))
                    else -> error(AppLocale.text(CardfolioResources.string.error_credentials_corrupt))
                }
            }
        } finally {
            CFRelease(query)
        }
    }

    override fun delete(id: String) {
        val query = query(id)
        try {
            val status = SecItemDelete(query)
            check(status == errSecSuccess || status == errSecItemNotFound) { AppLocale.text(CardfolioResources.string.error_credentials_delete) }
        } finally {
            CFRelease(query)
        }
    }

    private fun query(id: String) = dictionary(3).also {
        add(it, kSecClass, kSecClassGenericPassword)
        add(it, kSecAttrService, service)
        add(it, kSecAttrAccount, id)
    }

    private fun dictionary(capacity: Int) = CFDictionaryCreateMutable(
        kCFAllocatorDefault,
        capacity.toLong(),
        kCFTypeDictionaryKeyCallBacks.ptr,
        kCFTypeDictionaryValueCallBacks.ptr,
    )

    private fun add(dictionary: platform.CoreFoundation.CFMutableDictionaryRef?, key: Any?, value: Any?) {
        val retainedKey = CFBridgingRetain(key)
        val retainedValue = CFBridgingRetain(value)
        try {
            CFDictionaryAddValue(dictionary, retainedKey, retainedValue)
        } finally {
            CFRelease(retainedKey)
            CFRelease(retainedValue)
        }
    }
}
