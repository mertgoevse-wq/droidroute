package com.droidroute.vault

import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Thrown when a vault record cannot be decrypted or parsed. */
class VaultCorruptionException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Thrown when the one-time reveal contract is violated. */
class VaultRevealException(message: String) : Exception(message)

/**
 * AES-256-GCM secret store per docs/05-security.md: per-record random IV,
 * tamper-detecting ciphertext, one-time reveal, masked views only. Key material is
 * wrapped by Android Keystore in production ([AndroidKeystoreKeyProvider]) with
 * `setUserAuthenticationRequired(false)` so long-running agents survive screen locks.
 *
 * Storage and KEK are injected so tests run on the JVM with a software key.
 */
class AesGcmKeyVault(
    private val keyProvider: VaultKeyProvider,
    private val storage: VaultStorage,
    private val random: SecureRandom = SecureRandom(),
) : KeyVault {

    private val records = ConcurrentHashMap<String, VaultRecord>(storage.loadAll())
    private val revealedOnce: MutableSet<String> = ConcurrentHashMap.newKeySet<String>()
    private val storageLock = Any()
    private val _count = MutableStateFlow(records.size)
    val recordCount: StateFlow<Int> = _count.asStateFlow()

    /** Observability hook; events carry ids and masks only. The canary test asserts this. */
    fun onEvent(listener: (String) -> Unit) {
        synchronized(listeners) { listeners += listener }
    }

    private val listeners = mutableListOf<(String) -> Unit>()

    init {
        // Records restored from storage were revealed at entry time in an earlier
        // session; revealOnce is strictly for the moment of entry.
        revealedOnce.addAll(records.keys)
    }

    override suspend fun store(keyId: String, plaintext: CharArray, providerId: String): VaultMetadata {
        validateId(keyId)
        val (iv, ciphertext) = encrypt(plaintext)
        val record = VaultRecord(VERSION, iv, ciphertext)
        records[keyId] = record
        synchronized(storageLock) { storage.put(keyId, record) }
        emit("stored keyId=$keyId")
        return VaultMetadata(
            keyId = keyId,
            keyHash = Masking.mask(plaintext.concatToString()),
            providerId = providerId,
            createdAtMs = System.currentTimeMillis(),
            revealedOnce = false,
        )
    }

    override suspend fun retrieve(keyId: String): CharArray {
        validateId(keyId)
        return decrypt(existingRecord(keyId)).toCharArray()
    }

    override suspend fun revealOnce(keyId: String): CharArray {
        validateId(keyId)
        if (!revealedOnce.add(keyId)) throw VaultRevealException("keyId=$keyId was already revealed")
        val plaintext = decrypt(existingRecord(keyId))
        emit("revealed keyId=$keyId mask=${Masking.mask(plaintext)}")
        return plaintext.toCharArray()
    }

    override suspend fun exists(keyId: String): Boolean {
        validateId(keyId)
        return records.containsKey(keyId)
    }

    override suspend fun maskOf(keyId: String): String {
        validateId(keyId)
        return Masking.mask(decrypt(existingRecord(keyId)))
    }

    override suspend fun delete(keyId: String): Boolean {
        validateId(keyId)
        val removed = records.remove(keyId) != null
        if (removed) {
            revealedOnce.remove(keyId)
            synchronized(storageLock) { storage.delete(keyId) }
            _count.value = records.size
            emit("deleted keyId=$keyId")
        }
        return removed
    }

    override suspend fun listKeys(): List<VaultMetadata> {
        return records.keys.sorted().map { id ->
            VaultMetadata(
                keyId = id,
                keyHash = Masking.mask(decrypt(records.getValue(id))),
                revealedOnce = id in revealedOnce,
            )
        }
    }

    override suspend fun rotateKey(keyId: String, newPlaintext: CharArray): VaultMetadata {
        // Rotation re-encrypts under a fresh IV; the provider association lives in the
        // store layer, not the vault, so it is not carried through here.
        return store(keyId, newPlaintext)
    }

    override fun clearPlaintext(plaintext: CharArray) {
        plaintext.fill('\u0000')
    }

    private fun existingRecord(keyId: String): VaultRecord =
        records[keyId] ?: throw VaultRevealException("no vault record for keyId=$keyId")

    private fun encrypt(plaintext: CharArray): Pair<String, String> {
        val iv = ByteArray(IV_LENGTH_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.key(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val bytes = plaintext.concatToString().toByteArray(Charsets.UTF_8)
        return Base64.getEncoder().encodeToString(iv) to
            Base64.getEncoder().encodeToString(cipher.doFinal(bytes))
    }

    private fun decrypt(record: VaultRecord): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(TAG_LENGTH_BITS, Base64.getDecoder().decode(record.ivBase64))
        cipher.init(Cipher.DECRYPT_MODE, keyProvider.key(), spec)
        return try {
            String(cipher.doFinal(Base64.getDecoder().decode(record.ciphertextBase64)), Charsets.UTF_8)
        } catch (e: Exception) {
            throw VaultCorruptionException("vault record failed AEAD verification", e)
        }
    }

    private fun emit(event: String) {
        synchronized(listeners) { listeners.forEach { it(event) } }
    }

    private fun validateId(keyId: String) {
        require(keyId.isNotEmpty()) { "vault keyId must not be empty" }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH_BYTES = 12
        const val TAG_LENGTH_BITS = 128
        const val VERSION = 1
    }
}
