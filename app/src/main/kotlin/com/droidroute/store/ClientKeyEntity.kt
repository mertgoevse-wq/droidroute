package com.droidroute.store

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One credential DroidRoute *issues*, as distinct from [KeyEntity], which is a
 * credential DroidRoute *presents* to a provider. The two must not share a
 * table: a client key and a provider key have opposite trust directions, and
 * one query that mixes them is one query that can leak one for the other.
 *
 * What is stored is a verifier and nothing else — a random per-key salt and
 * SHA-256(salt ‖ key). The plaintext exists for the duration of
 * [com.droidroute.server.ClientKeyService.mint] and cannot be recovered from
 * this row afterwards: not from the database file, not with the app's own keys,
 * not by anyone who copies the file off the device. SHA-256 rather than a
 * deliberately slow KDF is correct *here* and would be wrong for a
 * user-chosen password, because the input is 32 characters drawn from a
 * 62-symbol alphabet — roughly 190 bits, which no amount of guessing reaches.
 * Slow hashing buys nothing once guessing is already infeasible.
 *
 * [maskedValue] is the one deliberate exception, and it is the reason this
 * column exists. docs/05-security.md fixes the display format as
 * `first5••••last5`, and T-102 lists existing keys in the settings screen long
 * after the one-time reveal — so the mask has to outlive the mint. It discloses
 * ten characters of a 35-character key, which is a real if small leak, accepted
 * because the documentation asks for the format and because what remains is not
 * guessable. It is a display string: [com.droidroute.server.ClientKeyService]
 * never feeds it to a comparison, and a caller that does has a bug.
 *
 * [revokedAtMs] is a timestamp rather than a boolean so the settings list can
 * answer "when was this killed" — the question an owner actually has about a key
 * that stopped working. `null` means live, and every query that matters to
 * authentication filters on exactly that.
 */
@Entity(
    tableName = "client_keys",
    indices = [
        // Names are the owner's handle for a key. Two keys called "laptop" would
        // make revocation ambiguous, so the collision has to be a database error.
        Index(value = ["name"], unique = true),
        // Verification reads live keys only; the index keeps that a scan of the
        // few live rows rather than a scan of the table.
        Index(value = ["revokedAtMs"], unique = false),
    ]
)
data class ClientKeyEntity(
    @PrimaryKey val id: String,
    val name: String,
    val saltBase64: String,
    val hashBase64: String,
    val maskedValue: String,
    val createdAtMs: Long,
    val lastUsedAtMs: Long? = null,
    val revokedAtMs: Long? = null,
)
