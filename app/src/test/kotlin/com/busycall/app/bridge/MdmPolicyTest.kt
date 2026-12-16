package com.busycall.app.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SimFone MDM's call list (owner, 2026-12-16). Numbers are made up. */
class MdmPolicyTest {

    @Test fun noSettingsOrOffAllowsEverything() {
        assertFalse(MdmPolicy.from(null, null, null).active)
        assertTrue(MdmPolicy.from(null, "5550001111", null).allows("tel:5559998888"))
        assertFalse(MdmPolicy.from("off", "5550001111", "5559998888").active)
        assertFalse(MdmPolicy.from("sometimes", "", "").active)
    }

    @Test fun whitelistMatchesTheWaySimFoneDoes() {
        val p = MdmPolicy.from("whitelist", " +1 (555) 000-1111, 104 ", null)
        assertTrue(p.allows("5550001111"))
        assertTrue(p.allows("tel:+15550001111"))
        assertTrue(p.allows("sip:15550001111@pbx.example;user=phone"))
        assertTrue(p.allows("sip:104@pbx.example"))
        assertFalse(p.allows("5550002222"))
        assertFalse(p.allows("sip:anonymous@anonymous.invalid"))
    }

    @Test fun whitelistStarAllowsAllAndEmptyBlocksAll() {
        val all = MdmPolicy.from("Whitelist", "*", null)
        assertTrue(all.allows("5550002222"))
        assertTrue(all.allows("sip:anonymous@anonymous.invalid"))
        val none = MdmPolicy.from("whitelist", "", null)
        assertTrue(none.active)
        assertFalse(none.allows("5550001111"))
    }

    @Test fun blocklistBlocksOnlyItsNumbers() {
        val p = MdmPolicy.from("blocklist", "*", "15550001111,555-000-3333")
        assertFalse(p.allows("tel:5550001111"))
        assertFalse(p.allows("+15550003333"))
        assertTrue(p.allows("5550002222"))
        assertTrue(p.allows("sip:anonymous@anonymous.invalid"))
    }

    @Test fun keyDropsTheNorthAmericanOne() {
        assertEquals("5550001111", MdmPolicy.keyOf("tel:+1-555-000-1111"))
        assertEquals("", MdmPolicy.keyOf("sip:anonymous@host"))
    }
}
