package com.droidroute.server

import com.droidroute.store.ClientKeyDao
import com.droidroute.store.ClientKeyEntity
import com.droidroute.vault.Masking
import org.slf4j.LoggerFactory
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/**
 * The persisted half of client authentication: mint a named key, verify one,
 * revoke one, list them.
 *
 * ## Why this is not the verifier in [ApiKeyVerifier]
 *
 * T-015's verifier compares a presented key against one configured string in
 * [ServerConfig]. That is the right shape for a server with exactly one key,
 * and it stays exactly as it is — one SHA-256 of the presented value, memoised
 * on the expected side, no store in the request path.
 *
 * This class is the other half: many keys, each revocable on its own, each with
 * a last-used stamp. It owns the store, and it is called *from* the request path
 * once T-022 wires it in front of the admin surface. Keeping the two apart is
 * what stops a store lookup from leaking into [AuthGate], which stays a pure
 * function of a config value and a header.
 *
 * ## What never happens here
 *
 * - The plaintext is not persisted, not logged, and not recoverable. After
 *   [mint] returns, the only surviving trace is a salted digest.
 * - No log line, no exception message and no return value ever carries a
 *   plaintext key. Revocations and failures are logged by *name*.
 * - Verification does not stop at the first match. See [verify].
 */
class ClientKeyService(
    private val dao: ClientKeyDao,
    /** Injected so the throttle window can be tested without sleeping. */
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    /** Injectable so a test can assert exactly what was logged. */
    private val logLine: (String) -> Unit = ::defaultClientKeyLog,
) {

    /**
     * Creates a key named [name] and returns its plaintext.
     *
     * The plaintext is returned in a [CharArray] the caller owns and must
     * [MintedClientKey.wipe], mirroring [com.droidroute.vault.KeyVault.clearPlaintext].
     * A `String` would be simpler and is not an option: a String cannot be
     * zeroed, so every copy made by the collector outlives the reveal screen.
     *
     * @throws ClientKeyRejected if the name is unusable or already taken.
     */
    suspend fun mint(name: String): MintedClientKey {
        val cleanName = checkedName(name)
        if (dao.getByName(cleanName) != null) {
            // Named, not silent. Two keys with one name make "revoke the laptop
            // key" ambiguous, and ambiguity in a credential store is a defect.
            throw ClientKeyRejected("a client key named '${cleanName.maskForMessage()}' already exists")
        }

        val plaintext = generatePlaintext()
        try {
            val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
            val createdAtMs = nowMs()
            val masked = Masking.mask(String(plaintext))

            dao.insert(
                ClientKeyEntity(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    saltBase64 = Base64.getEncoder().encodeToString(salt),
                    hashBase64 = Base64.getEncoder().encodeToString(verifier(salt, plaintext)),
                    maskedValue = masked,
                    createdAtMs = createdAtMs,
                    // A key that has never been used has no last-used stamp;
                    // 0 would read as "used on 1 January 1970".
                    lastUsedAtMs = null,
                    revokedAtMs = null,
                ),
            )
            logLine("client key minted name=${cleanName.maskForMessage()} masked=$masked")
            return MintedClientKey(
                name = cleanName,
                plaintext = plaintext,
                maskedValue = masked,
                createdAtMs = createdAtMs,
            )
        } catch (failure: Throwable) {
            // The insert never made it to disk, so the only copy of the key is
            // about to go out of scope. Wipe it here rather than leaving it to a
            // collector that may never run.
            plaintext.fill('\u0000')
            throw failure
        }
    }

    /**
     * Checks [presented] against every live key.
     *
     * Two properties matter more than speed here.
     *
     * **No early exit.** A loop that returns on the first match makes the
     * response time a function of *which* key matched, which turns the key list
     * into a side channel. Every candidate is hashed and compared on every call,
     * and the results are folded together with a non-short-circuiting `or`.
     * With a handful of keys that is a few microseconds of SHA-256 — cheap
     * enough that hiding the position is free.
     *
     * **Revocation needs no check.** The candidate set comes from a query that
     * excludes revoked rows, so a revoked key is rejected by being absent. There
     * is no window in which a revocation has to be picked up, and no restart to
     * flush a cache.
     *
     * A blank credential never reaches the store: "no key" and "wrong key" are
     * both [ClientKeyVerification.Rejected], but only one of them should cost a
     * query.
     */
    suspend fun verify(presented: String): ClientKeyVerification {
        if (presented.isBlank()) return ClientKeyVerification.Rejected

        var matched: ClientKeyEntity? = null
        var found = false
        for (candidate in dao.getActive()) {
            val salt = Base64.getDecoder().decode(candidate.saltBase64)
            val stored = Base64.getDecoder().decode(candidate.hashBase64)
            // Kotlin's `or` on Boolean does not short-circuit — that is the
            // whole point of writing it here instead of `if (...) { matched = … }`.
            found = MessageDigest.isEqual(verifier(salt, presented.toCharArray()), stored) or found
            if (found && matched == null) matched = candidate
        }
        if (!found) return ClientKeyVerification.Rejected

        val key = matched ?: return ClientKeyVerification.Rejected
        // One reading of the clock for the whole call: two readings could fall
        // either side of a millisecond boundary and hand the DAO a `nowMs` older
        // than the cut-off it is about to compare against.
        val now = nowMs()
        // Throttled in the same statement the DAO writes. A stale stamp is
        // deliberately *not* an error: the key is valid either way.
        dao.touchLastUsed(key.id, now, ClientKeyUsage.staleBefore(now))
        return ClientKeyVerification.Accepted(key.id, key.name)
    }

    /**
     * Revokes the key with [id].
     *
     * Revocation is not deletion. The row stays so the settings list can show
     * what was revoked and when — a key that vanishes leaves the owner guessing
     * whether they pressed the button or lost the key.
     */
    suspend fun revoke(id: String): Revocation {
        val existing = dao.getById(id) ?: run {
            logLine("client key revoke failed reason=unknown")
            return Revocation.Unknown
        }
        if (existing.revokedAtMs != null) return Revocation.AlreadyRevoked(existing.name)

        val now = nowMs()
        return if (dao.revoke(id, now) == 1) {
            // By name, never by value — this line is written to a log file that
            // gets committed to the repository.
            logLine("client key revoked name=${existing.name.maskForMessage()} atMs=$now")
            Revocation.Revoked(existing.name, now)
        } else {
            // Lost a race with a concurrent revoke of the same key. The owner's
            // intent is satisfied either way, so this is a success, not a failure.
            logLine("client key revoke lost race name=${existing.name.maskForMessage()}")
            Revocation.AlreadyRevoked(existing.name)
        }
    }

    /** Every key, live and revoked, newest first. Carries no verifier material. */
    suspend fun list(): List<ClientKeySummary> = dao.getAll().map { row ->
        ClientKeySummary(
            id = row.id,
            name = row.name,
            maskedValue = row.maskedValue,
            createdAtMs = row.createdAtMs,
            lastUsedAtMs = row.lastUsedAtMs,
            revokedAtMs = row.revokedAtMs,
        )
    }

    /**
     * The owner's handle for a key, with the constraints that a log line and a
     * settings list impose on it.
     *
     * Control characters are the interesting rejection: the name is logged, and
     * a name carrying a newline writes a second log line — one an attacker who
     * can choose a key name could write with any content they liked.
     */
    private fun checkedName(raw: String): String {
        val name = raw.trim()
        if (name.isEmpty()) throw ClientKeyRejected("a client key needs a name")
        if (name.length > MAX_NAME_LENGTH) {
            throw ClientKeyRejected("a client key name may be at most $MAX_NAME_LENGTH characters")
        }
        if (name.any { it.isISOControl() }) {
            throw ClientKeyRejected("a client key name may not contain control characters")
        }
        return name
    }

    /**
     * `dr_` plus 32 characters from [ALPHABET] — the format docs/05-security.md
     * fixes, and 32 × log2(62) ≈ 190 bits of entropy.
     *
     * `SecureRandom.nextInt(bound)` is documented to be uniform; `nextInt() % 62`
     * would not be, because 62 does not divide 2³² and the first 36 residues
     * would come up slightly more often than the rest.
     */
    private fun generatePlaintext(): CharArray {
        val out = CharArray(PREFIX.length + RANDOM_CHARS)
        PREFIX.forEachIndexed { i, c -> out[i] = c }
        for (i in PREFIX.length until out.size) {
            out[i] = ALPHABET[random.nextInt(ALPHABET.length)]
        }
        return out
    }

    /**
     * SHA-256(salt ‖ key). The salt is prepended rather than appended so that
     * the digest input is distinguishable from an unsalted key of the same text.
     */
    private fun verifier(salt: ByteArray, key: CharArray): ByteArray {
        val digest = MessageDigest.getInstance(DIGEST_ALGORITHM)
        digest.update(salt)
        return digest.digest(String(key).toByteArray(StandardCharsets.UTF_8))
    }

    companion object {
        const val PREFIX = "dr_"

        /** 62 symbols: A–Z, a–z, 0–9. No padding, no separator to miscount. */
        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        private const val RANDOM_CHARS = 32
        private const val DIGEST_ALGORITHM = "SHA-256"

        /** 128 bits — the salt only has to be unique per key, not unguessable. */
        private const val SALT_BYTES = 16

        /** Long enough to name a machine and an agent; short enough for a list row. */
        private const val MAX_NAME_LENGTH = 64

        internal fun defaultClientKeyLog(line: String) {
            LoggerFactory.getLogger("droidroute.auth").warn(line)
        }
    }
}

/**
 * How often a key's last-used stamp may be written.
 *
 * An agent streaming a conversation sends a request every couple of seconds.
 * Writing a row per request would turn "last used" into the most frequent
 * write in the app, for a value that changes meaning once a minute at most.
 */
object ClientKeyUsage {
    const val TOUCH_INTERVAL_MS = 60_000L

    /** The cut-off [ClientKeyDao.touchLastUsed] compares `lastUsedAtMs` against. */
    fun staleBefore(nowMs: Long): Long = nowMs - TOUCH_INTERVAL_MS
}

/** A freshly minted key. The plaintext is returned here and nowhere else, ever. */
class MintedClientKey(
    val name: String,
    /** Owned by the caller — call [wipe] once the value has been shown or copied. */
    val plaintext: CharArray,
    val maskedValue: String,
    val createdAtMs: Long,
) {
    /** Overwrites the plaintext in place. Safe to call more than once. */
    fun wipe() = plaintext.fill('\u0000')

    override fun toString(): String =
        "MintedClientKey(name=$name, maskedValue=$maskedValue, plaintext=<withheld>)"
}

/** A key as the settings list shows it: no salt, no verifier, no plaintext. */
data class ClientKeySummary(
    val id: String,
    val name: String,
    val maskedValue: String,
    val createdAtMs: Long,
    val lastUsedAtMs: Long?,
    val revokedAtMs: Long?,
) {
    val isLive: Boolean get() = revokedAtMs == null
}

/** The outcome of a verification attempt. Carries the key's *identity*, never its value. */
sealed interface ClientKeyVerification {
    data class Accepted(val id: String, val name: String) : ClientKeyVerification

    /**
     * Unknown, revoked and forged keys are indistinguishable here on purpose.
     * Telling a caller "that key was revoked" would confirm which names and
     * which prefixes are real, which is reconnaissance the caller does not need.
     */
    data object Rejected : ClientKeyVerification
}

/** The outcome of a revocation, so the caller can say something true about it. */
sealed interface Revocation {
    data class Revoked(val name: String, val atMs: Long) : Revocation

    data class AlreadyRevoked(val name: String) : Revocation

    data object Unknown : Revocation
}

/** A mint that was refused. The message is for the owner, never for a client. */
class ClientKeyRejected(message: String) : IllegalArgumentException(message)

/**
 * Keeps a name out of a message verbatim when it reaches a log line.
 *
 * Long names are truncated rather than escaped: an exception message is not a
 * transport for arbitrary text, and the truncation makes an over-long or
 * hostile name obvious in the log instead of invisible.
 */
private fun String.maskForMessage(): String =
    if (length <= MAX_LOGGED_NAME) this else take(MAX_LOGGED_NAME) + "…"

private const val MAX_LOGGED_NAME = 32
