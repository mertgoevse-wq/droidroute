package com.droidroute.vault

import kotlinx.serialization.Serializable

@Serializable
data class VaultEntry(
    val id: String,
    val encryptedData: String, // Base64 encoded ciphertext
    val nonce: String, // Base64 encoded nonce
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Serializable
data class VaultMetadata(
    val keyId: String,
    val keyHash: String, // first5••••last5 for display
    val providerId: String,
    val createdAtMs: Long,
    val revealedOnce: Boolean = false,
    val revealedAtMs: Long? = null
)

interface KeyVault {
    suspend fun store(keyId: String, plaintext: String): VaultEntry
    suspend fun retrieve(keyId: String): String // Returns plaintext
    suspend fun exists(keyId: String): Boolean
    suspend fun delete(keyId: String): Boolean
    suspend fun listKeys(): List<VaultMetadata>
    suspend fun rotateKey(keyId: String, newPlaintext: String): VaultEntry
}

/**
 * Masking utility for secrets.
 */
object SecretMask {
    fun mask(plaintext: String): String {
        if (plaintext.length <= 10) return "••••••••••"
        return "${plaintext.take(5)}••••${plaintext.takeLast(5)}"
    }

    fun unmask(masked: String): String = throw UnsupportedOperationException("Masked values cannot be unmasked")
}