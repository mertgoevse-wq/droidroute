package com.droidroute.vault

import kotlinx.serialization.Serializable

/**
 * Storage format for one vault record: ciphertext, its per-record IV and a format
 * version. Never contains plaintext. The field names are part of the security
 * surface; loading fails loudly on drift.
 */
@Serializable
data class VaultRecord(
    val version: Int,
    val ivBase64: String,
    val ciphertextBase64: String,
)

/** UI-safe view of a stored key. [createdAtMs] is null for records restored from disk. */
@Serializable
data class VaultMetadata(
    val keyId: String,
    val keyHash: String, // first5••••last5; short keys: first3 + fixed bullet run
    val providerId: String = "",
    val createdAtMs: Long? = null,
    val revealedOnce: Boolean = false,
)

/**
 * Contract for the secret store (docs/05-security.md). [retrieve] serves internal
 * callers (the router needs plaintext per request); [revealOnce] is the user-facing
 * one-time display and refuses a second reveal.
 */
interface KeyVault {
    suspend fun store(keyId: String, plaintext: CharArray, providerId: String = ""): VaultMetadata
    suspend fun retrieve(keyId: String): CharArray
    suspend fun revealOnce(keyId: String): CharArray
    suspend fun exists(keyId: String): Boolean
    suspend fun maskOf(keyId: String): String
    suspend fun delete(keyId: String): Boolean
    suspend fun listKeys(): List<VaultMetadata>
    suspend fun rotateKey(keyId: String, newPlaintext: CharArray): VaultMetadata
    fun clearPlaintext(plaintext: CharArray)
}
