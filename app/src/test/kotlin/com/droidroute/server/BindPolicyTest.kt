package com.droidroute.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The auth floor of T-014, as a matrix.
 *
 * The three acceptance criteria of this task are all "for every pair X the
 * outcome is Y", so the tests are written as the matrix itself and iterate over
 * it — a test per pair would be 3x3 near-identical functions, and the point of
 * a floor is that *adding a bind mode or an auth mode* must be a compile-time
 * decision, not a silent pass. `allBindModesAndAuthModes` is asserted against
 * an expected table, so a new enum constant fails here until somebody states
 * what it does.
 *
 * Plain JUnit, no Robolectric: `BindPolicy` holds no Android types, which is
 * the point of the D-012 pattern.
 */
class BindPolicyTest {

    /** A key that is present, so the only variable under test is the pair itself. */
    private val withKey = "dr_0123456789abcdef0123456789abcdef"

    /**
     * The documented matrix as data. Anything not listed here must be refused,
     * and the exhaustiveness check below keeps this list honest against the
     * enums.
     */
    private val allowedPairs: Set<Pair<BindMode, AuthMode>> = setOf(
        BindMode.LOCAL to AuthMode.NONE,
        BindMode.LOCAL to AuthMode.API_KEY,
        BindMode.LOCAL to AuthMode.OAUTH,
        BindMode.LAN to AuthMode.API_KEY,
        BindMode.LAN to AuthMode.OAUTH,
        BindMode.EXTERNAL to AuthMode.API_KEY,
        BindMode.EXTERNAL to AuthMode.OAUTH,
    )

    private fun configFor(bindMode: BindMode, authMode: AuthMode, consent: Boolean = true) =
        ServerConfig(
            port = 8787,
            bindMode = bindMode,
            authMode = authMode,
            apiKey = if (authMode == AuthMode.API_KEY) withKey else null,
            externalConsent = consent,
        )

    // --- Acceptance criterion 1: every (bind mode x auth mode) pair ----------

    @Test
    fun everyBindModeAndAuthModeCombinationBehavesAsDocumented() {
        for (bindMode in BindMode.entries) {
            for (authMode in AuthMode.entries) {
                val expected = (bindMode to authMode) in allowedPairs
                val decision = BindPolicy.evaluate(configFor(bindMode, authMode))
                assertEquals(
                    "${bindMode.label} + ${authMode.name.lowercase()} must be " +
                        (if (expected) "allowed" else "refused"),
                    expected,
                    decision is BindDecision.Allowed,
                )
            }
        }
    }

    /**
     * The matrix above is a literal list, so it can fall behind the enums
     * without any test failing. This closes that gap: all 3x3 combinations are
     * classified, and the refused ones are exactly the two that docs/05 names.
     */
    @Test
    fun theMatrixCoversEveryCombinationExactlyOnce() {
        val total = BindMode.entries.size * AuthMode.entries.size
        assertEquals("3 bind modes x 3 auth modes", 9, total)
        val refusedPairs = setOf(
            BindMode.LAN to AuthMode.NONE,
            BindMode.EXTERNAL to AuthMode.NONE,
        )
        assertEquals("allowed and refused must partition the matrix", total, allowedPairs.size + refusedPairs.size)
        assertTrue(
            "a pair must not be both allowed and refused",
            allowedPairs.intersect(refusedPairs).isEmpty(),
        )
        assertTrue(
            "every listed pair must be a real combination",
            allowedPairs.all { (bind, auth) -> bind in BindMode.entries && auth in AuthMode.entries },
        )
    }

    // --- The floor itself: a non-local bind is never unauthenticated --------

    @Test
    fun lanWithNoAuthIsRefused() {
        val decision = BindPolicy.evaluate(configFor(BindMode.LAN, AuthMode.NONE))
        val refusal = assertRefused(decision, RefusalCode.NO_CREDENTIAL_FOR_NON_LOCAL_BIND)
        assertEquals(BindMode.LAN, refusal.bindMode)
        assertEquals(AuthMode.NONE, refusal.authMode)
    }

    @Test
    fun externalWithNoAuthIsRefused() {
        val decision = BindPolicy.evaluate(configFor(BindMode.EXTERNAL, AuthMode.NONE))
        assertRefused(decision, RefusalCode.NO_CREDENTIAL_FOR_NON_LOCAL_BIND)
    }

    @Test
    fun localWithNoAuthIsTheDefaultAndIsAllowed() {
        val decision = BindPolicy.evaluate(ServerConfig())
        assertTrue(
            "a fresh install is localhost + no auth, and that must start",
            decision is BindDecision.Allowed,
        )
    }

    /**
     * The floor is about the *bind*, not about how many keys exist. Proving it
     * pairwise above is enough for the matrix; this proves the property the
     * owner actually cares about, in one assertion over the whole enum: there is
     * no non-local combination that is allowed without a credential.
     */
    @Test
    fun noNonLocalBindIsEverAllowedWithoutACredential() {
        for (bindMode in BindMode.entries.filter { it.isNonLocal }) {
            val decision = BindPolicy.evaluate(
                ServerConfig(bindMode = bindMode, authMode = AuthMode.NONE),
            )
            assertTrue(
                "${bindMode.label} must never start unauthenticated",
                decision is BindDecision.Refused,
            )
        }
    }

    // --- A configured key that is not there is not "no auth" ---------------

    @Test
    fun apiKeyModeWithoutAKeyIsRefusedOnEveryBindMode() {
        for (bindMode in BindMode.entries) {
            for (missing in listOf(null, "", "   ")) {
                val decision = BindPolicy.evaluate(
                    ServerConfig(
                        bindMode = bindMode,
                        authMode = AuthMode.API_KEY,
                        apiKey = missing,
                        externalConsent = true,
                    ),
                )
                assertRefused(decision, RefusalCode.MISSING_API_KEY)
            }
        }
    }

    // --- Acceptance criterion 3: external needs recorded consent ------------

    @Test
    fun externalWithoutRecordedConsentDoesNotStart() {
        val decision = BindPolicy.evaluate(
            configFor(BindMode.EXTERNAL, AuthMode.API_KEY, consent = false),
        )
        assertRefused(decision, RefusalCode.EXTERNAL_CONSENT_MISSING)
    }

    @Test
    fun lanDoesNotRequireConsent() {
        val decision = BindPolicy.evaluate(configFor(BindMode.LAN, AuthMode.API_KEY, consent = false))
        assertTrue("LAN needs a key, not a confirmation", decision is BindDecision.Allowed)
    }

    @Test
    fun externalWithKeyAndConsentIsAllowed() {
        val decision = BindPolicy.evaluate(configFor(BindMode.EXTERNAL, AuthMode.API_KEY, consent = true))
        assertTrue(decision is BindDecision.Allowed)
    }

    /**
     * Consent does not substitute for the floor: ticking the box is not a way
     * to buy an unauthenticated external bind. This is the mistake a future
     * refactor is most likely to make.
     */
    @Test
    fun consentNeverBypassesTheAuthFloor() {
        val decision = BindPolicy.evaluate(configFor(BindMode.EXTERNAL, AuthMode.NONE, consent = true))
        assertRefused(decision, RefusalCode.NO_CREDENTIAL_FOR_NON_LOCAL_BIND)
    }

    // --- The reason a human reads -------------------------------------------

    @Test
    fun everyRefusalCarriesAnActionableReasonAndNeverAKey() {
        val cases = listOf(
            ServerConfig(bindMode = BindMode.LAN, authMode = AuthMode.NONE) to RefusalCode.NO_CREDENTIAL_FOR_NON_LOCAL_BIND,
            // A key is present here on purpose: without it the refusal would be
            // MISSING_API_KEY, which is the documented order (the thing that
            // would expose the port is named before the confirmation).
            ServerConfig(
                bindMode = BindMode.EXTERNAL,
                authMode = AuthMode.API_KEY,
                apiKey = withKey,
            ) to RefusalCode.EXTERNAL_CONSENT_MISSING,
            ServerConfig(bindMode = BindMode.LOCAL, authMode = AuthMode.API_KEY) to RefusalCode.MISSING_API_KEY,
        )
        for ((config, expectedCode) in cases) {
            val refusal = assertRefused(BindPolicy.evaluate(config), expectedCode)
            assertTrue(
                "a refusal must say something an owner can act on, was: '${refusal.reason}'",
                refusal.reason.length > 40 && refusal.reason.contains('.'),
            )
            assertFalse(
                "a refusal must never echo a key",
                refusal.reason.contains(withKey) || refusal.reason.contains("dr_"),
            )
        }
    }

    @Test
    fun theNonLocalRefusalNamesTheAddressItRefusedToBind() {
        val refusal = assertRefused(
            BindPolicy.evaluate(configFor(BindMode.LAN, AuthMode.NONE)),
            RefusalCode.NO_CREDENTIAL_FOR_NON_LOCAL_BIND,
        )
        assertTrue(
            "the owner needs to see which address was refused, was: ${refusal.reason}",
            refusal.reason.contains(BindMode.LAN.host),
        )
    }

    // --- Addresses --------------------------------------------------------

    @Test
    fun onlyLocalBindsALoopbackAddress() {
        assertEquals(BindMode.LOCAL_HOST, BindMode.LOCAL.host)
        assertEquals(BindMode.ANY_HOST, BindMode.LAN.host)
        assertEquals(BindMode.ANY_HOST, BindMode.EXTERNAL.host)
        assertFalse(BindMode.LOCAL.isNonLocal)
        assertTrue(BindMode.LAN.isNonLocal)
        assertTrue(BindMode.EXTERNAL.isNonLocal)
    }

    // --- requireAuth is the request-time half of the same rule --------------

    @Test
    fun requireAuthFollowsTheAuthModeAndNotTheKeyPresence() {
        assertFalse(ServerConfig(authMode = AuthMode.NONE, apiKey = withKey).requireAuth())
        assertTrue(ServerConfig(authMode = AuthMode.API_KEY).requireAuth())
        assertTrue(ServerConfig(authMode = AuthMode.OAUTH).requireAuth())
    }

    private fun assertRefused(decision: BindDecision, expected: RefusalCode): BindRefusal {
        assertNotNull("expected a refusal, got $decision", decision)
        val refusal = (decision as? BindDecision.Refused)?.refusal
        assertNotNull("expected a refusal, got $decision", refusal)
        assertEquals(
            "wrong refusal code for $decision",
            expected,
            refusal!!.code,
        )
        return refusal
    }
}
