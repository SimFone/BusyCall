package com.busycall.app.keys

/**
 * Spots a worn or loose key registering twice for one press. On the Sonim XP3800, CALL, HOME, UP
 * and OK each sent a second press 10-20 ms after the first one's release; nobody presses that fast.
 */
class KeyBounce {

    private val lastUp = HashMap<Int, Long>()
    private val ignoring = HashSet<Int>()

    /** True if this event belongs to a bounce (its DOWN, repeats and UP): drop it. */
    fun ignore(keyCode: Int, down: Boolean, repeatCount: Int, eventTime: Long): Boolean {
        if (down && repeatCount == 0) {
            val gap = lastUp[keyCode]?.let { eventTime - it }
            if (gap != null && gap in 0 until WINDOW_MS) ignoring.add(keyCode) else ignoring.remove(keyCode)
        }
        val ignored = keyCode in ignoring
        if (!down) {
            lastUp[keyCode] = eventTime
            ignoring.remove(keyCode)
        }
        return ignored
    }

    companion object {
        const val WINDOW_MS = 30L
    }
}
