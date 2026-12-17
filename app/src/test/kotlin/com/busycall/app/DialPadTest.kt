package com.busycall.app

import android.app.Application
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.busycall.app.bridge.Bridges
import com.busycall.app.bridge.CallState
import com.busycall.app.bridge.CallUi
import com.busycall.app.call.CallRouter
import com.busycall.app.call.InCallActivity
import com.busycall.app.dialer.DialerActivity
import com.busycall.app.home.HomeActivity
import com.busycall.app.ui.SystemBars
import com.tutpro.baresip.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The on-screen dial pad (ui/DialPad): touch-only phones get it, keypad phones never do (AGENTS §3, §5). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = TOUCH)
class DialPadTest {

    private val bridge = FakeBridge()

    @Before fun setUp() { Bridges.override = bridge; SystemBars.keypad = null }
    @After fun tearDown() { Bridges.override = null }

    /** The pad key showing [c], found by its content description. */
    private fun ViewGroup.key(c: Char): View {
        val found = ArrayList<View>()
        findViewsWithText(found, c.toString(), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        return found.single()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test fun touchDialerTypesDeletesAndHoldsZeroForPlus() {
        val dialer = Robolectric.buildActivity(DialerActivity::class.java).setup().get()
        val pad = dialer.findViewById<ViewGroup>(R.id.bc_dialer_pad)
        val number = dialer.findViewById<TextView>(R.id.bc_dialer_number)
        val delete = dialer.findViewById<View>(R.id.bc_dialer_delete)
        assertEquals(View.VISIBLE, pad.visibility)
        assertEquals(View.VISIBLE, delete.visibility)

        pad.key('0').performLongClick()
        "15550198".forEach { pad.key(it).performClick() }
        assertEquals("+15550198", number.text.toString())
        delete.performClick()
        assertEquals("+1555019", number.text.toString())
        delete.performLongClick()
        assertEquals("", number.text.toString())
    }

    @Test fun touchHomeOpensTheDialer() {
        val home = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val newCall = home.findViewById<View>(R.id.bc_home_new_call)
        assertEquals(View.VISIBLE, newCall.visibility)
        newCall.performClick()
        assertEquals(DialerActivity::class.java.name, shadowOf(home).nextStartedActivity.component?.className)
    }

    @Test fun touchInCallKeypadSendsTonesAndEndStaysOnScreen() {
        bridge.calls += CallUi(7L, "Voicemail", "sip:*97@pbx", "Office · 104", false, CallState.Connected, 5)
        val screen = Robolectric.buildActivity(InCallActivity::class.java,
            Intent().putExtra(CallRouter.EXTRA_CALL_ID, 7L)).setup().get()
        val ring = screen.findViewById<View>(R.id.bc_call_ring)
        val pad = screen.findViewById<ViewGroup>(R.id.bc_call_pad)
        val padEnd = screen.findViewById<View>(R.id.bc_call_pad_end)

        screen.findViewById<View>(R.id.bc_call_keypad).performClick()
        assertEquals(View.VISIBLE, pad.visibility)
        assertEquals(View.GONE, ring.visibility)
        assertEquals(View.VISIBLE, padEnd.visibility)

        "1234#".forEach { pad.key(it).performClick() }
        assertEquals("1234#", bridge.digits.toString())
        padEnd.performClick()
        idle()
        assertEquals(listOf(7L), bridge.hungUp)
        assertTrue(screen.isFinishing)
    }

    @Test @Config(qualifiers = KEYPAD)
    fun keypadPhonesNeverShowThePad() {
        val dialer = Robolectric.buildActivity(DialerActivity::class.java).setup().get()
        assertEquals(View.GONE, dialer.findViewById<View>(R.id.bc_dialer_pad).visibility)
        assertEquals(View.GONE, dialer.findViewById<View>(R.id.bc_dialer_delete).visibility)
        val home = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        assertEquals(View.GONE, home.findViewById<View>(R.id.bc_home_new_call).visibility)
        bridge.calls += CallUi(7L, "Anna", "sip:1@pbx", "Office · 104", false, CallState.Connected, 5)
        val call = Robolectric.buildActivity(InCallActivity::class.java,
            Intent().putExtra(CallRouter.EXTRA_CALL_ID, 7L)).setup().get()
        assertEquals(View.GONE, call.findViewById<View>(R.id.bc_call_pad_bar).visibility)
    }
}
