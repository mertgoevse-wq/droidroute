package com.droidroute.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mask format is fixed by docs/05-security.md:
 * >12 chars → first5••••last5; ≤12 chars → first3 + fixed bullet run.
 */
class MaskingTest {

    @Test
    fun longKeysShowFiveAtEachEnd() {
        assertEquals("sk-ex••••bcdef", Masking.mask("sk-example-0123456789abcdef"))
        assertEquals("ghp_e••••56789", Masking.mask("ghp_example12345678901234567890123456789"))
    }

    @Test
    fun exactlyTwelveCharactersUsesShortRule() {
        val key = "abcdefghijkl" // 12 chars: short rule, never 5+5
        assertEquals("abc••••", Masking.mask(key))
    }

    @Test
    fun thirteenCharactersSwitchesToLongRule() {
        assertEquals("abcde••••klmno", Masking.mask("abcdefghijklmno"))
    }

    @Test
    fun shortKeysNeverRevealEnoughToReconstruct() {
        assertEquals("abc••••", Masking.mask("abc"))
        assertEquals("abc••••", Masking.mask("abcdefgh")) // 8 chars still short rule
        assertEquals("••••", Masking.mask("")) // empty: nothing to reveal
        assertEquals("a••••", Masking.mask("a"))
    }

    @Test
    fun bulletRunIsFixedLengthRegardlessOfKeyLength() {
        assertEquals(Masking.BULLET_RUN.length, 4)
        val long = Masking.mask("sk-example-ant-api03-0000000000000000000000000000")
        assertTrue(long.substringAfter("••••", "").length + long.substringBefore("••••").length ==
            long.length - Masking.BULLET_RUN.length)
    }
}
