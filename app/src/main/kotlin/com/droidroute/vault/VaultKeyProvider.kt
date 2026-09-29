package com.droidroute.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Supplies the key-encryption key for [KeyVault].
 *
 * Production ([AndroidKeystoreKeyProvider]) wraps the vault key in Android Keystore
 * with `setUserAuthenticationRequired(false)` so long-running agents survive screen
 * locks (docs/05-security.md). Unit tests supply a software key instead, because
 * AndroidKeyStore is unavailable on the JVM.
 */
fun interface VaultKeyProvider {
    fun key(): SecretKey
}

class AndroidKeystoreKeyProvider(
    private val alias: String = DEFAULT_ALIAS,
) : VaultKeyProvider {

    override fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_ALIAS = "droidroute-vault"
        const val KEY_SIZE_BITS = 256
    }
}
