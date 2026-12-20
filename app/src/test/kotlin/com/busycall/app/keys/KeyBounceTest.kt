package com.busycall.app.keys

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyBounceTest {

    private val bounce = KeyBounce()
    private fun down(key: Int, at: Long, repeat: Int = 0) = bounce.ignore(key, true, repeat, at)
    private fun up(key: Int, at: Long) = bounce.ignore(key, false, 0, at)

    @Test fun `sonim xp3800 CALL registering twice counts once`() { // times from a real capture
        assertFalse(down(5, 240))
        assertFalse(up(5, 260))
        assertTrue(down(5, 270))
        assertTrue(down(5, 300, repeat = 1))
        assertTrue(up(5, 330))
        assertFalse(down(5, 530))
        assertFalse(up(5, 600))
    }

    @Test fun `fast typing is kept`() {
        assertFalse(down(8, 0)); assertFalse(up(8, 40))
        assertFalse(down(9, 45)) // another key
        assertFalse(down(8, 40 + KeyBounce.WINDOW_MS)) // the same digit twice, as fast as allowed
    }

    @Test fun `a bounce whose UP went to another window doesn't block the next press`() {
        down(5, 0); up(5, 20)
        assertTrue(down(5, 30))
        assertFalse(down(5, 500))
        assertFalse(up(5, 560))
    }
}
