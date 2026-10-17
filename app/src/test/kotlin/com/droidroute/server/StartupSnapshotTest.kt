package com.droidroute.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupSnapshotTest {

    private fun build(
        port: Int? = null,
        bind: String? = null,
        auth: String? = null,
        consent: Boolean = false,
        providers: List<StoredProvider> = emptyList(),
        known: Set<String> = emptySet(),
    ) = StartupSnapshot.build(port, bind, auth, consent, providers, known)

    @Test
    fun nothingStoredStartsWithTheDocumentedDefaults() {
        val s = build()
        assertEquals(8787, s.config.port)
        assertEquals(BindMode.LOCAL, s.config.bindMode)
        assertEquals(AuthMode.NONE, s.config.authMode)
        assertEquals(0, s.providerCount)
        assertTrue("a clean start repairs nothing", s.notes.isEmpty())
    }

    @Test
    fun aValidStoredPortAndModesAreRestoredExactly() {
        val s = build(port = 9000, bind = "LAN", auth = "API_KEY")
        assertEquals(9000, s.config.port)
        assertEquals(BindMode.LAN, s.config.bindMode)
        assertEquals(AuthMode.API_KEY, s.config.authMode)
        assertTrue(s.notes.isEmpty())
    }

    @Test
    fun anOutOfRangePortFallsBackToTheDefaultAndSaysSo() {
        val s = build(port = 0)
        assertEquals(8787, s.config.port)
        assertEquals(1, s.notes.size)
        assertTrue(s.notes.single().contains("out of range"))
    }

    @Test
    fun anUnknownBindModeFallsBackToLocalAndIsReported() {
        val s = build(bind = "PLANET")
        assertEquals(BindMode.LOCAL, s.config.bindMode)
        assertTrue(s.notes.single().contains("'PLANET'"))
    }

    @Test
    fun anUnknownAuthModeFallsBackToNoneAndIsReported() {
        val s = build(auth = "BASIC")
        assertEquals(AuthMode.NONE, s.config.authMode)
        assertTrue(s.notes.single().contains("'BASIC'"))
    }

    @Test
    fun consentIsPassedThroughButNeverInventedHere() {
        assertEquals(false, build(consent = false).config.externalConsent)
        assertEquals(true, build(consent = true).config.externalConsent)
    }

    @Test
    fun enabledProvidersTheRegistryKnowsAreRestoredAndCounted() {
        val s = build(
            providers = listOf(StoredProvider("groq", true), StoredProvider("openrouter", true)),
            known = setOf("groq", "openrouter"),
        )
        assertEquals(2, s.providerCount)
        assertTrue(s.notes.isEmpty())
    }

    @Test
    fun anEnabledProviderUnknownToTheRegistryIsDisabledWithAReason() {
        val s = build(
            providers = listOf(StoredProvider("ghost", true), StoredProvider("groq", true)),
            known = setOf("groq"),
        )
        assertEquals("only the known provider starts", 1, s.providerCount)
        assertEquals(1, s.notes.size)
        assertTrue(s.notes.single().contains("ghost") && s.notes.single().contains("disabled"))
    }

    @Test
    fun aDisabledProviderIsNotReportedAsCorruption() {
        val s = build(providers = listOf(StoredProvider("old", false)), known = emptySet())
        assertEquals(0, s.providerCount)
        assertTrue(s.notes.isEmpty())
    }

    @Test
    fun everyCorruptedValueIsReportedNotSwallowed() {
        val s = build(port = -5, bind = "X", auth = "Y", providers = listOf(StoredProvider("z", true)))
        assertEquals(8787, s.config.port)
        assertEquals(BindMode.LOCAL, s.config.bindMode)
        assertEquals(AuthMode.NONE, s.config.authMode)
        assertEquals(4, s.notes.size)
    }
}
