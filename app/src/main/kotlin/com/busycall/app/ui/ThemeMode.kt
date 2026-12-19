package com.busycall.app.ui

import com.busycall.app.data.ThemeChoice

/**
 * Light or dark (owner, 2026-12-19; AGENTS §9). Pure, so it is tested without a phone.
 *
 * [systemNight] is the phone's own dark-mode setting, or null when the phone has none
 * (Android 9 and older): then "Follow system" means light, the default look.
 */
object ThemeMode {
    fun night(choice: ThemeChoice, systemNight: Boolean?): Boolean = when (choice) {
        ThemeChoice.Light -> false
        ThemeChoice.Dark -> true
        ThemeChoice.System -> systemNight ?: false
    }
}
