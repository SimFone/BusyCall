package com.busycall.app

import android.app.Application
import android.os.Looper
import android.view.KeyEvent
import android.widget.ListView
import com.busycall.app.blocking.BlockedActivity
import com.busycall.app.blocking.CallBlocking
import com.busycall.app.bridge.BlockMode
import com.busycall.app.bridge.Bridges
import com.busycall.app.bridge.NumberStatus
import com.busycall.app.bridge.NumberUi
import com.busycall.app.bridge.SimUi
import com.busycall.app.bridge.Transport
import com.busycall.app.ui.SystemBars
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Call blocking (owner, 2026-12-19): every number's block mode, from Blocked calls and Settings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = KEYPAD)
class CallBlockingTest {

    private val office = NumberUi("sip:104@pbx", "Office", "104", "pbx", Transport.TLS, NumberStatus.Registered, 0, true)
    private val home = office.copy(id = "sip:200@pbx", label = "Home", number = "200")
    private val bridge = FakeBridge(numbers = mutableListOf(office))

    @Before fun setUp() { Bridges.override = bridge; SystemBars.keypad = null }
    @After fun tearDown() { Bridges.override = null }

    @Test fun `targets are the SIP numbers, then Phone (SIM) while BusyCall runs SIM calls`() {
        bridge.numbers += home
        bridge.simUi = SimUi("sip:mobile@pstn", ready = true)
        bridge.setBlockMode(office.id, BlockMode.KnownSpam)
        val blocking = CallBlocking(bridge)
        val targets = blocking.targets()
        assertEquals(listOf(office.id, home.id, "sip:mobile@pstn"), targets.map { it.id })
        assertEquals(listOf(false, false, true), targets.map { it.isSim })
        assertNull(blocking.shared(targets))
        targets.forEach { blocking.set(it, BlockMode.KnownSpam) }
        assertEquals(BlockMode.KnownSpam, blocking.shared(blocking.targets()))
        assertTrue(CallBlocking(FakeBridge(running = false)).targets().isEmpty())
        assertNull(blocking.shared(emptyList()))
    }

    @Test fun `Call blocking is the first row of Blocked calls, by key`() {
        val activity = Robolectric.buildActivity(BlockedActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle() // the list takes focus in a post
        val list = activity.findViewById<ListView>(com.tutpro.baresip.R.id.bc_listview)
        // Robolectric's Activity.currentFocus stays null here, so OK goes to the focused list itself
        // (what FlipBaseActivity.clickFocused does on a phone).
        assertTrue(list.isFocused)
        assertEquals(0, list.selectedItemPosition)
        list.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        list.onKeyUp(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(ShadowDialog.getLatestDialog()?.isShowing == true)
    }

    @Test fun `Call blocking opens by touch`() {
        val activity = Robolectric.buildActivity(BlockedActivity::class.java).setup().get()
        val list = activity.findViewById<ListView>(com.tutpro.baresip.R.id.bc_listview)
        list.performItemClick(list.getChildAt(0), 0, 0)
        assertTrue(ShadowDialog.getLatestDialog()?.isShowing == true)
    }
}
