package com.busycall.app.keys

import com.busycall.app.dialer.DialerCode
import com.busycall.app.dialer.DialerCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialerCodesTest {

    @Test fun `secret codes run while typing`() {
        // Sonim XP3800's own, from its apps' manifests: Settings 2387/0701/4636, Scout 726887…
        for (digits in listOf("2387", "0701", "4636", "625327", "726887", "34353", "8998378")) {
            val code = DialerCodes.classify("*#*#$digits#*#*")
            assertEquals(DialerCode.Secret(digits), code)
            assertTrue(DialerCodes.runsWhileTyping(code))
        }
        // Half typed: never run as a code while typing (it ends with #, so OK/CALL would send it
        // to the network like any other * / # code).
        val half = DialerCodes.classify("*#*#2387#*#")
        assertFalse(DialerCodes.runsWhileTyping(half))
        assertFalse(half is DialerCode.Secret)
        assertFalse(DialerCodes.classify("*#*#abc#*#*") is DialerCode.Secret) // only digits are a code
    }

    @Test fun `device id and regulatory info`() {
        assertEquals(DialerCode.DeviceId, DialerCodes.classify("*#06#"))
        assertEquals(DialerCode.Regulatory, DialerCodes.classify("*#07#"))
        assertFalse(DialerCodes.runsWhileTyping(DialerCodes.classify("*#06#")))
    }

    @Test fun `network codes go to the SIM`() {
        for (text in listOf("*123#", "##002#", "**04*1111*2222*2222#", "*#21#")) {
            assertEquals(DialerCode.Mmi(text), DialerCodes.classify(text))
        }
    }

    @Test fun `the phone maker's own codes are handed to its dialer`() {
        // Sonim XP3800's stock dialer runs these itself (SpecialCharSequenceMgr).
        assertEquals(DialerCode.Vendor("*#276738#*"), DialerCodes.classify("*#276738#*"))
    }

    @Test fun `ordinary numbers are not codes`() {
        for (text in listOf("", "  ", "5550198", "+15550198", "911", "*", "#", "*97")) {
            assertNull(DialerCodes.classify(text))
        }
    }
}

class OtherDialerTest {

    @Test fun `picks a dialer that is not BusyCall`() {
        assertEquals("com.android.dialer",
            com.busycall.app.dialer.OtherDialer.pick(listOf("com.busycall.app", "com.android.dialer"), "com.busycall.app"))
        assertNull(com.busycall.app.dialer.OtherDialer.pick(listOf("com.busycall.app"), "com.busycall.app"))
        assertNull(com.busycall.app.dialer.OtherDialer.pick(emptyList(), "com.busycall.app"))
    }
}
