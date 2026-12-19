package com.busycall.app.ui

import com.busycall.app.data.ThemeChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Theme (owner, 2026-12-19). */
class ThemeModeTest {

    @Test fun `light and dark ignore the phone`() {
        for (sys in listOf(true, false, null)) {
            assertFalse(ThemeMode.night(ThemeChoice.Light, sys))
            assertTrue(ThemeMode.night(ThemeChoice.Dark, sys))
        }
    }

    @Test fun `follow system tracks the phone`() {
        assertTrue(ThemeMode.night(ThemeChoice.System, true))
        assertFalse(ThemeMode.night(ThemeChoice.System, false))
    }

    @Test fun `follow system is light on a phone with no dark mode (Android 9)`() {
        assertFalse(ThemeMode.night(ThemeChoice.System, null))
    }

    @Test fun `stored keys round-trip and unknown means follow system`() {
        for (t in ThemeChoice.values()) assertEquals(t, ThemeChoice.fromKey(t.key))
        assertEquals(ThemeChoice.System, ThemeChoice.fromKey(null))
        assertEquals(ThemeChoice.System, ThemeChoice.fromKey("sepia"))
    }
}
