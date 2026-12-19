package com.busycall.app.data

/** Settings › Theme. Stored by [key]; an unknown or missing value is [System]. */
enum class ThemeChoice(val key: String) {
    System("system"),
    Light("light"),
    Dark("dark");

    companion object {
        fun fromKey(key: String?): ThemeChoice = values().firstOrNull { it.key == key } ?: System
    }
}
