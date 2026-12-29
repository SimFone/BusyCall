package com.busycall.app.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceSimTest {

    @Test fun `Android's default SIM for calls wins`() {
        assertEquals(3, VoiceSim.pick(default = 3, active = listOf(2, 3)))
        // Kept even when the list of SIMs can't be read (no phone permission).
        assertEquals(3, VoiceSim.pick(default = 3, active = emptyList()))
    }

    @Test fun `no default for calls uses the only SIM (Uniwa H6)`() {
        assertEquals(2, VoiceSim.pick(default = -1, active = listOf(2)))
    }

    @Test fun `no default and two SIMs uses the first slot`() {
        assertEquals(5, VoiceSim.pick(default = -1, active = listOf(5, 4)))
    }

    @Test fun `no SIM stays no SIM`() {
        assertEquals(-1, VoiceSim.pick(default = -1, active = emptyList()))
    }

    @Test fun `a call names its SIM only when Android would ask which one`() {
        assertEquals("sim1", VoiceSim.accountToName(default = null, sims = listOf("sim1", "sim2")))
        assertNull(VoiceSim.accountToName(default = "sim2", sims = listOf("sim1", "sim2")))
        assertNull(VoiceSim.accountToName(default = null, sims = listOf("sim1")))
        assertNull(VoiceSim.accountToName(default = null, sims = emptyList<String>()))
    }
}
