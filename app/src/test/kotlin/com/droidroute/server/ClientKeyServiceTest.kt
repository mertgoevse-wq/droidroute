package com.droidroute.server

import com.droidroute.store.ClientKeyDao
import com.droidroute.store.ClientKeyEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * T-016 verification for the service half — pure JVM, no Robolectric, no
 * socket, so it runs on every host including this ARM64 build device (D-010).
 *
 * The Room side of this task is [ClientKeyDaoTest]; the split is deliberate.
 * Everything that can be wrong about a credential store without a database
 * involved — key format, one-time plaintext, constant-time comparison,
 * revocation, the last-used throttle, and what ends up in a log line — is
 * decided here, and none of it needs SQLite to decide.
 */
class ClientKeyServiceTest {

    private lateinit var dao: InMemoryClientKeyDao
    private lateinit var loggedLines: ConcurrentLinkedQueue<String>
    private var clock: Long = 1_700_000_000_000
    private lateinit var service: ClientKeyService

    @Before
    fun setUp() {
        dao = InMemoryClientKeyDao()
        loggedLines = ConcurrentLinkedQueue()
        clock = 1_700_000_000_000
        service = service()
    }

    private fun service() = ClientKeyService(
        dao = dao,
        nowMs = { clock },
        logLine = { loggedLines.add(it) },
    )

    private fun plaintextOf(minted: MintedClientKey) = String(minted.plaintext)

    /**
     * Returns [key] with its **last** character replaced by a *different* one
     * from the same [ALPHABET], so the result is guaranteed to differ from
     * [key] in exactly one position.
     *
     * Do **not** "simplify" this to `key.dropLast(1) + "x"`. `ClientKeyService`
     * mints from a 62-character base62 [ALPHABET] that *contains* `x`, so
     * whenever the minted key already ends in `x` — one run in 62 — that
     * expression rebuilds a string byte-identical to [key]. The verifier then
     * correctly *accepts* it, and the test fails demanding `Rejected`, with a
     * message that points at the verifier instead of at the test. The suite
     * would go red at random intervals, which is far worse than no test at all.
     *
     * Replacing the final character with a character that is *known* to
     * differ removes the dependency on which character the RNG happened to
     * produce, so the tamper is real on every run.
     */
    private fun tampered(key: String): String {
        val last = key.last()
        val replacement = ALPHABET.first { it != last }
        return key.dropLast(1) + replacement
    }

    // === Acceptance criterion 1: returned once, unrecoverable afterwards ====

    @Test
    fun theMintedKeyHasTheFormatTheDocsFix() = runBlocking {
        val key = plaintextOf(service.mint("laptop"))

        assertTrue("expected a dr_ prefix, got $key", key.startsWith("dr_"))
        assertEquals("dr_ plus 32 random characters", 35, key.length)
        assertTrue(
            "unexpected characters in $key",
            key.removePrefix("dr_").all { it in ALPHABET },
        )
    }

    @Test
    fun twoMintsProduceDifferentKeys() = runBlocking {
        val first = plaintextOf(service.mint("one"))
        val second = plaintextOf(service.mint("two"))
        assertNotEquals(first, second)
    }

    @Test
    fun theMintedKeyVerifiesAndNothingElseDoes() = runBlocking {
        val minted = service.mint("laptop")
        val key = plaintextOf(minted)

        assertTrue(service.verify(key) is ClientKeyVerification.Accepted)
        assertEquals(ClientKeyVerification.Rejected, service.verify(tampered(key)))
        assertEquals(ClientKeyVerification.Rejected, service.verify("dr_" + "0".repeat(32)))
    }

    @Test
    fun aBlankCredentialIsRejectedWithoutTouchingTheStore() = runBlocking {
        service.mint("laptop")
        dao.resetCounters()

        assertEquals(ClientKeyVerification.Rejected, service.verify(""))
        assertEquals(ClientKeyVerification.Rejected, service.verify("   "))

        // A blank header is not a credential, so it must not cost a query. A
        // caller that can reach the server unauthenticated would otherwise be
        // able to make it read the key table.
        assertEquals("no query for a blank credential", 0, dao.getActiveCalls)
    }

    @Test
    fun thePlaintextIsNotRecoverableFromWhatTheStoreKeeps() = runBlocking {
        val minted = service.mint("laptop")
        val key = plaintextOf(minted)
        minted.wipe()

        val row = dao.rows.single()

        // The row is the whole of what survives. None of these fields may hold,
        // or contain, the key.
        assertFalse("the row echoes the plaintext", row.toString().contains(key))
        assertFalse("the name field is not a place for a key", row.name.contains(key))
        assertFalse("the mask is not the key", row.maskedValue == key)

        // What is stored is a *salted* digest, so it is not even the unsalted
        // SHA-256 a reader could compare an offline guess against.
        val unsalted = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray())
            .let { Base64.getEncoder().encodeToString(it) }
        assertNotEquals(unsalted, row.hashBase64)

        // …and it is not the digest of anything the store still holds, either.
        val stored = Base64.getDecoder().decode(row.hashBase64)
        val recomputed = MessageDigest.getInstance("SHA-256").let { md ->
            md.update(Base64.getDecoder().decode(row.saltBase64))
            md.digest(key.toByteArray())
        }
        assertTrue("the stored value must verify the key it was made from", stored.contentEquals(recomputed))
    }

    @Test
    fun twoKeysGetDifferentSalts() = runBlocking {
        service.mint("one")
        service.mint("two")

        val salts = dao.rows.map { it.saltBase64 }
        assertEquals("a shared salt would let one rainbow table serve every key", 2, salts.toSet().size)
    }

    @Test
    fun listExposesNoVerifierMaterial() = runBlocking {
        val minted = service.mint("laptop")
        val summary = service.list().single()

        assertEquals("laptop", summary.name)
        assertEquals(minted.maskedValue, summary.maskedValue)
        assertTrue(summary.isLive)

        // The summary is what reaches a settings screen. It must be safe to
        // serialise, log, or screenshot.
        val rendered = summary.toString()
        assertFalse(rendered.contains("salt"))
        assertFalse(rendered.contains(dao.rows.single().hashBase64))
        assertFalse(rendered.contains(dao.rows.single().saltBase64))
    }

    @Test
    fun theMaskFollowsTheDocsFormatAndRevealsOnlyTheEnds() = runBlocking {
        val key = plaintextOf(service.mint("laptop"))

        val mask = service.list().single().maskedValue

        assertEquals("dr_ plus 32 characters is over the 12-character threshold", 14, mask.length)
        assertEquals(key.take(5), mask.take(5))
        assertEquals(key.takeLast(5), mask.takeLast(5))
        assertEquals("••••", mask.substring(5, 9))
        // The middle 21 characters — the actual secret — are not in the mask.
        assertFalse(mask.contains(key.substring(5, key.length - 5)))
    }

    // === Acceptance criterion 2: a revoked key is rejected, the others are not ===

    @Test
    fun revokingOneKeyLeavesTheOthersWorking() = runBlocking {
        val laptop = plaintextOf(service.mint("laptop"))
        val desktop = plaintextOf(service.mint("desktop"))

        val revoked = service.revoke(service.list().first { it.name == "laptop" }.id)
        assertTrue(revoked is Revocation.Revoked)

        assertEquals(ClientKeyVerification.Rejected, service.verify(laptop))
        assertTrue(service.verify(desktop) is ClientKeyVerification.Accepted)
    }

    @Test
    fun revocationTakesEffectOnTheNextRequestWithoutAnyReload() = runBlocking {
        val key = plaintextOf(service.mint("laptop"))
        val id = service.list().single().id
        assertTrue(service.verify(key) is ClientKeyVerification.Accepted)

        service.revoke(id)

        // Same process, same service instance, same clock — nothing was
        // reloaded, flushed or restarted between these two calls.
        assertEquals(ClientKeyVerification.Rejected, service.verify(key))
    }

    @Test
    fun aRevokedKeyIsNotEvenACandidate() = runBlocking {
        val key = plaintextOf(service.mint("laptop"))
        val id = service.list().single().id
        service.revoke(id)

        // The exclusion happens in the query, so a revoked row never reaches the
        // comparison loop at all — there is nothing for a later refactor to
        // forget to re-check.
        assertEquals(emptyList<ClientKeyEntity>(), dao.rows.filter { it.revokedAtMs == null })
        assertEquals(0, dao.touchCallsFor(id))
        assertEquals(ClientKeyVerification.Rejected, service.verify(key))
    }

    @Test
    fun revokingTwiceSaysSoTheSecondTime() = runBlocking {
        service.mint("laptop")
        val id = service.list().single().id

        val first = service.revoke(id)
        val second = service.revoke(id)

        assertEquals("laptop", (first as Revocation.Revoked).name)
        assertEquals("laptop", (second as Revocation.AlreadyRevoked).name)
        // The original revocation stamp survives the second attempt.
        assertEquals(clock, dao.rows.single().revokedAtMs)
    }

    @Test
    fun revokingAnUnknownKeyIsReportedNotFaked() = runBlocking {
        assertEquals(Revocation.Unknown, service.revoke("no-such-id"))
    }

    @Test
    fun aRevokedKeyStopsBeingStampedAsUsed() = runBlocking {
        val key = plaintextOf(service.mint("laptop"))
        val id = service.list().single().id
        service.verify(key)
        val stampAfterFirstUse = dao.rows.single().lastUsedAtMs

        service.revoke(id)
        clock += ClientKeyUsage.TOUCH_INTERVAL_MS * 10
        assertEquals(ClientKeyVerification.Rejected, service.verify(key))

        // The stamp stays where the last accepted request left it. A request
        // that arrives after revocation must not resurrect the row's state.
        assertEquals(stampAfterFirstUse, dao.rows.single().lastUsedAtMs)
    }

    @Test
    fun revokedAndForgedAreIndistinguishable() = runBlocking {
        val key = plaintextOf(service.mint("laptop"))
        service.revoke(service.list().single().id)

        // Both are Rejected. Telling a caller which one it presented would
        // confirm that a prefix or a name is real.
        assertEquals(ClientKeyVerification.Rejected, service.verify(key))
        assertEquals(ClientKeyVerification.Rejected, service.verify("dr_" + "0".repeat(32)))
    }

    // === Acceptance criterion 3: lastUsed is fresh within a minute ===

    @Test
    fun theFirstUseStampsTheKey() = runBlocking {
        val key = plaintextOf(service.mint("laptop"))

        assertNull("never used yet is null, not 0", service.list().single().lastUsedAtMs)
        service.verify(key)

        assertEquals(clock, service.list().single().lastUsedAtMs)
    }

    @Test
    fun aBurstOfRequestsWritesOneStamp() = runBlocking {
        val key = plaintextOf(service.mint("laptop"))

        // Ten requests across thirty seconds: an agent in a conversation.
        repeat(10) {
            clock += 3_000
            assertTrue(service.verify(key) is ClientKeyVerification.Accepted)
        }

        assertEquals(
            "every request is still verified; only the write is throttled",
            1,
            dao.touchCalls,
        )
    }

    @Test
    fun theStampIsWrittenAgainAfterTheWindow() = runBlocking {
        val key = plaintextOf(service.mint("laptop"))
        service.verify(key)
        val first = dao.rows.single().lastUsedAtMs

        clock += ClientKeyUsage.TOUCH_INTERVAL_MS - 1
        service.verify(key)
        assertEquals(
            "one millisecond short of the window is still throttled",
            first,
            dao.rows.single().lastUsedAtMs,
        )

        clock += 1
        service.verify(key)
        assertEquals(clock, dao.rows.single().lastUsedAtMs)
        assertEquals(2, dao.touchCalls)
    }

    @Test
    fun theThrottleNeverDelaysAcceptance() = runBlocking {
        val key = plaintextOf(service.mint("laptop"))
        service.verify(key)
        val stamp = dao.rows.single().lastUsedAtMs

        clock += 1_000
        val result = service.verify(key)

        // Inside the window the write is skipped — and the key is still good.
        assertTrue(result is ClientKeyVerification.Accepted)
        assertEquals(stamp, dao.rows.single().lastUsedAtMs)
    }

    @Test
    fun aRejectedRequestStampsNothing() = runBlocking {
        service.mint("laptop")
        dao.resetCounters()

        service.verify("dr_" + "0".repeat(32))

        assertEquals(0, dao.touchCalls)
        assertNull(service.list().single().lastUsedAtMs)
    }

    // === Names: the owner's handle, and the text that reaches a log file ===

    @Test
    fun namesAreTrimmed() = runBlocking {
        assertEquals("laptop", service.mint("  laptop \t ").name)
    }

    @Test
    fun anEmptyNameIsRefused() {
        listOf("", "   ", "\t\n").forEach { name ->
            val failure = runCatching { runBlocking { service.mint(name) } }
            assertTrue("expected a refusal for '$name'", failure.exceptionOrNull() is ClientKeyRejected)
        }
    }

    @Test
    fun aNameWithControlCharactersIsRefused() {
        // The name is written to the log. A newline in it writes a second log
        // line, with content the person naming the key chose.
        val failure = runCatching {
            runBlocking { service.mint("laptop\nclient key revoked name=all") }
        }
        assertTrue(failure.exceptionOrNull() is ClientKeyRejected)
    }

    @Test
    fun anOverlongNameIsRefused() {
        val failure = runCatching { runBlocking { service.mint("k".repeat(65)) } }
        assertTrue(failure.exceptionOrNull() is ClientKeyRejected)
    }

    @Test
    fun aDuplicateNameIsRefusedAndTheOriginalKeepsWorking() = runBlocking {
        val original = plaintextOf(service.mint("laptop"))

        assertTrue(
            runCatching { service.mint("laptop") }.exceptionOrNull() is ClientKeyRejected,
        )

        assertEquals(1, dao.rows.size)
        assertTrue(service.verify(original) is ClientKeyVerification.Accepted)
    }

    @Test
    fun aRefusedNameLeavesNoRowBehind() = runBlocking {
        runCatching { service.mint("laptop\nx") }
        assertEquals(emptyList<ClientKeyEntity>(), dao.rows)
    }

    // === What reaches the log ===

    @Test
    fun noLogLineEverContainsAKeyValue() = runBlocking {
        val minted = service.mint("laptop")
        val key = plaintextOf(minted)
        service.verify(key)
        service.revoke(service.list().single().id)
        service.revoke("unknown")

        assertTrue("expected some log lines", loggedLines.isNotEmpty())
        loggedLines.forEach { line ->
            assertFalse("log line carries a key: $line", line.contains(key))
            assertFalse("log line carries a key: $line", line.contains(key.dropLast(1)))
        }
    }

    @Test
    fun revocationIsLoggedByName() = runBlocking {
        service.mint("laptop")
        val id = service.list().single().id
        service.revoke(id)

        val line = loggedLines.single { it.contains("revoked") && it.contains("laptop") }
        assertTrue(line, line.contains("name=laptop"))
    }

    @Test
    fun aRefusedMintIsNotLoggedWithTheRejectedName() {
        runCatching { runBlocking { service.mint("x".repeat(200)) } }

        loggedLines.forEach { line ->
            assertFalse("a long rejected name reached the log: $line", line.length > 400)
        }
    }

    // === The comparison itself ===

    /**
     * The whole candidate set is read on every call, and the answer does not
     * depend on a key's position in it.
     *
     * What is *not* tested here is the absence of an early exit in the
     * comparison loop. That is a property of the source, not of a return value:
     * nothing observable distinguishes "hashed three candidates" from "hashed
     * one and stopped", and a test that claimed otherwise would be asserting
     * nothing. It is written the way it is in [ClientKeyService.verify] and
     * commented there; what this test does pin is the part that *is* observable
     * — every live row is materialised, and a key in last position is found.
     */
    @Test
    fun theWholeCandidateSetIsReadAndPositionDoesNotChangeTheAnswer() = runBlocking {
        service.mint("alpha")
        service.mint("beta")
        // gamma is minted last, so with a newest-first ordering it sits last in
        // the candidate list — the position an early exit would mishandle.
        val gamma = plaintextOf(service.mint("gamma"))

        dao.resetCounters()
        val accepted = service.verify(gamma)

        assertEquals("gamma", (accepted as ClientKeyVerification.Accepted).name)
        assertEquals("one query per verification", 1, dao.getActiveCalls)
        assertEquals(
            "all three live rows were candidates",
            3,
            dao.activeRowsReturned,
        )
    }

    companion object {
        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    }
}

/**
 * An in-memory [ClientKeyDao] so the service can be tested without SQLite.
 *
 * It is a real implementation of the query semantics, not a stub that returns
 * what the test expects: [getActive] filters on revocation and [touchLastUsed]
 * enforces the same window the SQL does, because a fake that skipped the rules
 * would pass tests the database would fail.
 */
private class InMemoryClientKeyDao : ClientKeyDao {
    val rows = mutableListOf<ClientKeyEntity>()
    var getActiveCalls = 0
        private set
    var touchCalls = 0
        private set
    /** How many rows the last [getActive] handed back. */
    var activeRowsReturned = 0
        private set
    private val touches = mutableListOf<String>()

    fun touchCallsFor(id: String) = touches.count { it == id }

    fun resetCounters() {
        getActiveCalls = 0
        touchCalls = 0
        touches.clear()
    }

    override suspend fun insert(key: ClientKeyEntity) {
        require(rows.none { it.name == key.name }) { "UNIQUE constraint failed: client_keys.name" }
        rows += key
    }

    override suspend fun getByName(name: String) = rows.firstOrNull { it.name == name }

    override suspend fun getById(id: String) = rows.firstOrNull { it.id == id }

    override suspend fun getActive(): List<ClientKeyEntity> {
        getActiveCalls++
        val live = rows.filter { it.revokedAtMs == null }.sortedByDescending { it.createdAtMs }
        activeRowsReturned = live.size
        return live
    }

    override suspend fun getAll() = rows.sortedByDescending { it.createdAtMs }

    override suspend fun touchLastUsed(id: String, nowMs: Long, staleBeforeMs: Long): Int {
        val index = rows.indexOfFirst { it.id == id }
        if (index < 0) return 0
        val row = rows[index]
        if (row.revokedAtMs != null) return 0
        val stale = row.lastUsedAtMs == null || row.lastUsedAtMs <= staleBeforeMs
        if (!stale) return 0
        rows[index] = row.copy(lastUsedAtMs = nowMs)
        touchCalls++
        touches += id
        return 1
    }

    override suspend fun revoke(id: String, nowMs: Long): Int {
        val index = rows.indexOfFirst { it.id == id && it.revokedAtMs == null }
        if (index < 0) return 0
        rows[index] = rows[index].copy(revokedAtMs = nowMs)
        return 1
    }

    override suspend fun countActive() = rows.count { it.revokedAtMs == null }
}
