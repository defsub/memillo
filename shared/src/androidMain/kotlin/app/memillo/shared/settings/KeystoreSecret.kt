// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The token, encrypted with a key that never leaves the phone's keystore. If it can't be read back, there's
 * none: the user signs in again, and keeps the notes.
 */
internal class KeystoreSecret(context: Context) : SecretStore {
    private val preferences = context.getSharedPreferences("token", Context.MODE_PRIVATE)

    override fun get(): String? {
        val saved = preferences.getString(VALUE, null) ?: return null
        return runCatching {
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV))
            cipher.doFinal(bytes, IV, bytes.size - IV).decodeToString()
        }.getOrNull()
    }

    override fun set(value: String?) {
        if (value == null) return preferences.edit(commit = true) { remove(VALUE) }
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(value.encodeToByteArray())
        preferences.edit(commit = true) { putString(VALUE, Base64.encodeToString(bytes, Base64.NO_WRAP)) }
    }

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "memillo_token"
        const val CIPHER = "AES/GCM/NoPadding"
        const val VALUE = "value"

        /** The length of the random bytes Android puts before each value. */
        const val IV = 12
    }
}
