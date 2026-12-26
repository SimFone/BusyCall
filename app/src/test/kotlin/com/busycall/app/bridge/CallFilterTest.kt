package com.busycall.app.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallFilterTest {

    private val now = 1_700_000_000_000L
    private val annaKey = CallFilter.keyOf("tel:+13782343189")

    private fun decide(
        mode: BlockMode,
        uri: String,
        name: String = "",
        contacts: Set<String> = setOf(annaKey),
        allowed: Set<String> = emptySet(),
        blocked: Set<String> = emptySet(),
        earlier: List<Pair<String, Long>> = emptyList(),
        emergency: Long = 0L,
        known: Set<String> = emptySet(),
        reported: Set<String> = emptySet(),
    ) = CallFilter.decide(mode, uri, name, contacts, allowed, blocked, earlier, now, emergency, { it in known }, { it in reported })

    @Test fun `off lets everything ring`() {
        assertNull(decide(BlockMode.Off, "sip:anonymous@anonymous.invalid", "SPAM LIKELY", blocked = setOf("anonymous")))
    }

    @Test fun `known spam blocks marked, hidden and fake numbers, not unknown ones`() {
        assertEquals(BlockReason.Spam, decide(BlockMode.KnownSpam, "tel:+15550001111", "Scam Likely"))
        assertEquals(BlockReason.Spam, decide(BlockMode.KnownSpam, "tel:+15550001111", "Potential SPAM"))
        assertEquals(BlockReason.Hidden, decide(BlockMode.KnownSpam, "sip:anonymous@anonymous.invalid"))
        assertEquals(BlockReason.Hidden, decide(BlockMode.KnownSpam, "tel:"))
        assertEquals(BlockReason.Impossible, decide(BlockMode.KnownSpam, "tel:0000000000"))
        assertNull(decide(BlockMode.KnownSpam, "tel:+15550001111")) // unknown, but not spam
        assertNull(decide(BlockMode.KnownSpam, "sip:104@pbx")) // an extension
    }

    @Test fun `your lists and contacts come first`() {
        val key = CallFilter.keyOf("sip:5550001111@10.1.10.247")
        assertEquals(BlockReason.YourList, decide(BlockMode.KnownSpam, "tel:+15550001111", blocked = setOf(key)))
        assertNull(decide(BlockMode.NotInContacts, "tel:5550001111", allowed = setOf(key)))
        // A contact rings even with a spam-looking caller name.
        assertNull(decide(BlockMode.NotInContacts, "sip:3782343189@10.1.10.247", "Spam Likely"))
    }

    @Test fun `not in contacts - a second call within 5 minutes rings`() {
        val uri = "sip:5550001111@10.1.10.247"
        assertEquals(BlockReason.NotInContacts, decide(BlockMode.NotInContacts, uri))
        assertNull(decide(BlockMode.NotInContacts, uri, earlier = listOf("tel:+15550001111" to now - 299_000)))
        assertEquals(BlockReason.NotInContacts, decide(BlockMode.NotInContacts, uri, earlier = listOf(uri to now - 301_000)))
        // A different number's attempt doesn't count.
        assertEquals(BlockReason.NotInContacts, decide(BlockMode.NotInContacts, uri, earlier = listOf("tel:5550002222" to now - 1_000)))
    }

    @Test fun `redialing at once doesn't ring, a later call does`() {
        val uri = "tel:+15550001111"
        assertEquals(BlockReason.NotInContacts, decide(BlockMode.NotInContacts, uri, earlier = listOf(uri to now - 19_000)))
        assertNull(decide(BlockMode.NotInContacts, uri, earlier = listOf(uri to now - 20_000)))
        // Trying again too soon in between doesn't start the wait over.
        assertNull(decide(BlockMode.NotInContacts, uri, earlier = listOf(uri to now - 25_000, uri to now - 5_000)))
    }

    @Test fun `everyone rings for two hours after an emergency call`() {
        val key = CallFilter.keyOf("tel:+15550001111")
        fun after(ms: Long, uri: String = "tel:+15550001111", blocked: Set<String> = emptySet()) =
            decide(BlockMode.NotInContacts, uri, blocked = blocked, emergency = now - ms)
        assertNull(after(60_000))
        assertNull(after(60_000, uri = CallFilter.HIDDEN_URI))
        assertNull(after(60_000, blocked = setOf(key)))
        assertNull(after(2 * 3_600_000L))
        assertNull(after(-60_000)) // the clock was set back
        assertEquals(BlockReason.NotInContacts, after(2 * 3_600_000L + 1))
        assertEquals(BlockReason.Hidden, after(3 * 3_600_000L, uri = CallFilter.HIDDEN_URI))
    }

    @Test fun `known callers ring, unless you blocked them`() {
        val key = CallFilter.keyOf("tel:+15550001111")
        assertNull(decide(BlockMode.NotInContacts, "sip:5550001111@pbx", known = setOf(key)))
        assertNull(decide(BlockMode.KnownSpam, "tel:5550001111", "Spam Likely", known = setOf(key), reported = setOf(key)))
        assertEquals(BlockReason.YourList, decide(BlockMode.NotInContacts, "tel:5550001111", known = setOf(key), blocked = setOf(key)))
    }

    @Test fun `reported numbers are blocked in both modes, with a second chance`() {
        val uri = "tel:+15550001111"
        val reported = setOf(CallFilter.keyOf(uri))
        assertEquals(BlockReason.Reported, decide(BlockMode.KnownSpam, uri, reported = reported))
        assertEquals(BlockReason.Reported, decide(BlockMode.NotInContacts, uri, reported = reported))
        assertNull(decide(BlockMode.KnownSpam, uri, reported = reported, earlier = listOf(uri to now - 60_000)))
        assertNull(decide(BlockMode.KnownSpam, "sip:3782343189@pbx", reported = setOf(annaKey))) // a contact
        assertNull(decide(BlockMode.Off, uri, reported = reported))
    }

    @Test fun `known callers are those you called, or talked to this week`() {
        val key = CallFilter.keyOf("tel:+15550001111")
        val day = 24 * 3_600_000L
        fun knows(call: PastCall) = KnownCallers.knows(key, listOf(call), now)
        fun answered(seconds: Long, ago: Long) =
            PastCall("tel:+15550001111", outgoing = false, startMillis = now - ago - seconds * 1000, stopMillis = now - ago)
        assertTrue(knows(PastCall("sip:5550001111@pbx", outgoing = true, startMillis = null, stopMillis = now - 90 * day)))
        assertTrue(knows(answered(15, day)))
        assertFalse(knows(answered(14, day)))
        assertFalse(knows(answered(60, 8 * day)))
        assertFalse(knows(PastCall("tel:+15550001111", outgoing = false, startMillis = null, stopMillis = now))) // missed
        assertFalse(knows(PastCall("tel:+15550002222", outgoing = true, startMillis = null, stopMillis = now)))
        assertFalse(KnownCallers.knows("", listOf(PastCall("tel:", true, null, now)), now))
    }

    @Test fun `modes are stored by key`() {
        for (m in BlockMode.values()) assertEquals(m, BlockMode.of(m.key))
        assertEquals(BlockMode.Off, BlockMode.of(null))
        for (r in BlockReason.values()) assertEquals(r, BlockReason.of(r.key))
    }
}
