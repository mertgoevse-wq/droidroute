package com.droidroute.vault

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Verification workstream for T-006: round-trip, tamper detection, one-time
 * reveal semantics and the canary rule (no secret value in any event the vault emits).
 */
class KeyVaultTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var storage: FileVaultStorage
    private lateinit var kek: SecretKey

    @Before
    fun setUp() {
        storage = FileVaultStorage(tmp.newFolder("vault"))
        kek = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }

    private fun newVault(): AesGcmKeyVault = AesGcmKeyVault(VaultKeyProvider { kek }, storage)

    @Test
    fun roundTripPersistsAndRestores() = runBlocking {
        val vault = newVault()
        vault.store("openai", SECRET.toCharArray())
        assertTrue(vault.exists("openai"))
        assertArrayEquals(SECRET.toCharArray(), vault.retrieve("openai"))

        // A fresh instance restores the record from storage; the mask still matches.
        val restored = newVault()
        assertTrue(restored.exists("openai"))
        assertEquals(Masking.mask(SECRET), restored.maskOf("openai"))
    }

    @Test
    fun perRecordIvIsActuallyRandom() = runBlocking {
        val vault = newVault()
        vault.store("id1", SECRET.toCharArray())
        vault.store("id2", SECRET.toCharArray())

        val a = storage.loadAll().getValue("id1")
        val b = storage.loadAll().getValue("id2")
        assertTrue("deterministic IV detected", a.ivBase64 != b.ivBase64)
        assertTrue("deterministic ciphertext detected", a.ciphertextBase64 != b.ciphertextBase64)
    }

    @Test
    fun tamperedCiphertextFailsInsteadOfReturningGarbage() = runBlocking {
        val vault = newVault()
        vault.store("tamper", SECRET.toCharArray())

        val record = storage.loadAll().getValue("tamper")
        storage.put(
            "tamper",
            record.copy(ciphertextBase64 = flipLastByte(record.ciphertextBase64)),
        )

        val victim = newVault()
        assertThrows(VaultCorruptionException::class.java) { runBlocking { victim.maskOf("tamper") } }
        Unit
    }

    @Test
    fun revealOnceSurfacesPlaintextExactlyOnce() = runBlocking {
        val vault = newVault()
        vault.store("once", SECRET.toCharArray())
        assertArrayEquals(SECRET.toCharArray(), vault.revealOnce("once"))
        assertThrows(VaultRevealException::class.java) { runBlocking { vault.revealOnce("once") } }

        // Records restored from storage count as already revealed.
        val restored = newVault()
        assertThrows(VaultRevealException::class.java) { runBlocking { restored.revealOnce("once") } }

        assertThrows(VaultRevealException::class.java) { runBlocking { vault.revealOnce("missing") } }
        Unit
    }

    @Test
    fun deleteRemovesRecordFromMemoryAndStorage() = runBlocking {
        val vault = newVault()
        vault.store("gone", SECRET.toCharArray())
        assertTrue(vault.delete("gone"))

        assertFalse(vault.exists("gone"))
        assertFalse(storage.loadAll().containsKey("gone"))
        assertFalse(vault.delete("gone")) // second delete is a no-op, not an error
        Unit
    }

    @Test
    fun clearPlaintextOverwritesBuffer() {
        val buffer = SECRET.toCharArray()
        newVault().clearPlaintext(buffer)
        assertTrue(buffer.all { it == '\u0000' })
    }

    @Test
    fun canaryNeverAppearsInAnyVaultEvent() = runBlocking {
        val vault = newVault()
        val events = mutableListOf<String>()
        vault.onEvent(events::add)

        vault.store("canary", CANARY.toCharArray())
        vault.maskOf("canary")
        vault.revealOnce("canary")
        vault.delete("canary")

        assertTrue(events.isNotEmpty())
        events.forEach { event ->
            assertFalse("canary leaked into event: $event", event.contains(CANARY))
        }
        Unit
    }

    @Test
    fun storeRejectsEmptyId() = runBlocking {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { newVault().store("", SECRET.toCharArray()) } }
        Unit
    }

    private fun flipLastByte(base64: String): String {
        val bytes = java.util.Base64.getDecoder().decode(base64)
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0x01).toByte()
        return java.util.Base64.getEncoder().encodeToString(bytes)
    }

    private companion object {
        // Example-shaped fixtures: plausible key format for the leak tests, but
        // clearly marked as examples so the secrets preflight lets them through.
        const val SECRET = "sk-example-0123456789abcdef"
        const val CANARY = "sk-example-CANARY-DEADBEEF-98765"
    }
}
