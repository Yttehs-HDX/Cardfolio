package com.shettydev.cardfolio.wealthfolio

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.shettydev.cardfolio.AppLocale
import com.shettydev.cardfolio.R
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface CredentialStore {
    fun save(id: String, secret: String)
    fun load(id: String): String?
    fun delete(id: String)
}

/** The preferences contain ciphertext only; the AES key is non-exportable in Android Keystore. */
class SecretStore(private val context: Context) : CredentialStore {
    companion object { private val keyLock = Any() }
    private val prefs = context.getSharedPreferences("wealthfolio_secrets", Context.MODE_PRIVATE)
    private fun key(): SecretKey = synchronized(keyLock) {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("cardfolio_wealthfolio_v1", null) as? SecretKey)?.let { return@synchronized it }
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("cardfolio_wealthfolio_v1", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    override fun save(id: String, secret: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()); updateAAD(id.toByteArray(Charsets.UTF_8)) }
        val payload = cipher.iv + cipher.doFinal(secret.toByteArray(Charsets.UTF_8))
        check(prefs.edit().putString(id, Base64.encodeToString(payload, Base64.NO_WRAP)).commit()) { AppLocale.text(context, R.string.error_credentials_save) }
    }
    override fun load(id: String): String? {
        val payload = prefs.getString(id, null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        require(payload.size > 28) { AppLocale.text(context, R.string.error_credentials_corrupt) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, payload.copyOfRange(0, 12))); updateAAD(id.toByteArray(Charsets.UTF_8)) }
        return cipher.doFinal(payload.copyOfRange(12, payload.size)).toString(Charsets.UTF_8)
    }
    override fun delete(id: String) { check(prefs.edit().remove(id).commit()) { AppLocale.text(context, R.string.error_credentials_delete) } }
}
