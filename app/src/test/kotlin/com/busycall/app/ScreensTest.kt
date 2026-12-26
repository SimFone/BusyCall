package com.busycall.app

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import com.busycall.app.bridge.Bridges
import com.busycall.app.bridge.CallDirection
import com.busycall.app.bridge.CallState
import com.busycall.app.bridge.CallUi
import com.busycall.app.bridge.ContactNumberUi
import com.busycall.app.bridge.ContactUi
import com.busycall.app.bridge.NumberStatus
import com.busycall.app.bridge.NumberUi
import com.busycall.app.bridge.RecentUi
import com.busycall.app.bridge.Transport
import com.busycall.app.call.CallRouter
import com.busycall.app.call.InCallActivity
import com.busycall.app.call.IncomingCallActivity
import com.busycall.app.contacts.ContactsActivity
import com.busycall.app.dialer.DialerActivity
import com.busycall.app.home.HomeActivity
import com.busycall.app.numbers.NumbersActivity
import com.busycall.app.settings.SettingsActivity
import com.busycall.app.ui.SystemBars
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.reflect.KClass

/** A Kyocera-style flip: 240×320 mdpi, number keys and a D-pad. */
internal const val KEYPAD = "w240dp-h320dp-port-mdpi-keyshidden-12key-dpad"

/** A touch-only phone: no number keys, so the on-screen dial pad shows. */
internal const val TOUCH = "w360dp-h640dp-port-hdpi-finger-nokeys-nonav"

/**
 * Renders BusyCall's real screens from FakeBridge data into app/build/screenshots/
 * (AGENTS.md §11: 240×320, normal and largest font scale; plus a touch phone).
 * The plain Application stands in for BaresipApp, so the native library never loads.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = KEYPAD)
class ScreensTest {

    private val bridge = FakeBridge(
        numbers = mutableListOf(
            NumberUi("sip:104@pbx.school.org", "Office", "104", "pbx.school.org", Transport.TLS, NumberStatus.Registered, 2, true),
            NumberUi("sip:5550142@sip.example.net", "Home", "5550142", "sip.example.net", Transport.UDP, NumberStatus.NoConnection, 0, false),
        ),
        recents = mutableListOf(
            recent("Anna Becker", "sip:+15550198@pbx.school.org", "Office", CallDirection.In, missed = true, minutesAgo = 12),
            recent("Connor Diaz", "sip:221@pbx.school.org", "Office", CallDirection.Out, missed = false, minutesAgo = 95),
            recent("+1 555 0177", "sip:+15550177@sip.example.net", "Home", CallDirection.In, missed = false, minutesAgo = 60 * 26),
        ),
    ).apply {
        contacts += ContactUi("Anna Becker", listOf(ContactNumberUi("Mobile", "tel:+15550198", "+15550198")))
        contacts += ContactUi("Connor Diaz", listOf(ContactNumberUi("Work", "sip:221@pbx.school.org", "221")))
        contacts += ContactUi("Maria Lopez", listOf(ContactNumberUi("Mobile", "tel:+15550123", "+15550123")))
        blockedList += com.busycall.app.bridge.BlockedUi("sip:104@pbx.school.org", "Office", "tel:+15550111",
            "+1 555 0111", System.currentTimeMillis() - 40 * 60_000, com.busycall.app.bridge.BlockReason.Spam)
        setBlockMode("sip:104@pbx.school.org", com.busycall.app.bridge.BlockMode.KnownSpam)
    }

    @Before fun setUp() { Bridges.override = bridge; SystemBars.keypad = null }
    @After fun tearDown() { Bridges.override = null }

    @Test fun keypadScreens() = renderAll("")

    @Test fun keypadScreensLargestFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        renderAll("-largest-font")
    }

    @Test @Config(qualifiers = TOUCH)
    fun touchScreens() {
        shoot("touch-home", HomeActivity::class)
        shoot("touch-dialer", DialerActivity::class, Intent().putExtra(DialerActivity.EXTRA_NUMBER, "266"))
        ringing(); shoot("touch-incoming", IncomingCallActivity::class, callIntent())
        talking(); shoot("touch-in-call", InCallActivity::class, callIntent())
        shoot("touch-in-call-keypad", InCallActivity::class, callIntent()) {
            it.findViewById<android.view.View>(com.tutpro.baresip.R.id.bc_call_keypad).performClick()
        }
    }

    /** Android 7 (E4610): phone-only, Phone (SIM) the only number (SPIKES S1). Pictures at API 36. */
    @Test fun phoneOnlyScreens() {
        phoneOnly()
        shoot("phone-only-home", HomeActivity::class)
        shoot("phone-only-numbers", NumbersActivity::class)
    }

    /** The same on Android 7 itself: every screen opens, and Home offers phone (SIM) calls. */
    @Test @Config(sdk = [24]) @GraphicsMode(GraphicsMode.Mode.LEGACY)
    fun android7ScreensOpen() {
        phoneOnly()
        val home = open(HomeActivity::class)
        val want = home.getString(com.tutpro.baresip.R.string.bc_settings_phone_dialer)
        assertTrue("Home shows \"$want\"", want in texts(home.window.decorView))
        listOf(DialerActivity::class, ContactsActivity::class, NumbersActivity::class, SettingsActivity::class).forEach { open(it) }
        ringing(); open(IncomingCallActivity::class, callIntent())
        talking(); open(InCallActivity::class, callIntent())
    }

    /** At the largest font on the smallest screen, nothing the caller or call needs is cut off. */
    @Test fun importantTextFitsAtLargestFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        val home = open(HomeActivity::class)
        val names = all(home.window.decorView).filter { it.id == com.tutpro.baresip.R.id.bc_call_row_name }
        assertTrue("a phone number is in the log", names.any { it.text.startsWith("+1") })
        names.forEach(::assertNotCut)

        talking()
        bridge.speakerOn = true
        val call = open(InCallActivity::class, callIntent())
        assertNotCut(call.findViewById(com.tutpro.baresip.R.id.bc_call_speaker))
        assertNotCut(call.findViewById(com.tutpro.baresip.R.id.bc_call_add))
        assertNotCut(call.findViewById(com.tutpro.baresip.R.id.bc_footer_hint))
    }

    /** The Hold icon is set from code: it must still take the theme's colour, not stay white. */
    @Test fun holdIconTakesTheThemeColour() {
        talking()
        val call = open(InCallActivity::class, callIntent())
        val icon = call.findViewById<android.widget.TextView>(com.tutpro.baresip.R.id.bc_call_hold).compoundDrawablesRelative[1]
        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, 24, 24)
        icon.draw(Canvas(bitmap))
        org.junit.Assert.assertEquals(call.getColor(com.tutpro.baresip.R.color.bc_text), bitmap.getPixel(8, 12))
    }

    @Test fun dialerMatchHasASpaceBeforeTheNumber() {
        val dialer = open(DialerActivity::class, Intent().putExtra(DialerActivity.EXTRA_NUMBER, "266"))
        assertTrue("Mobile · +15550198" in texts(dialer.window.decorView))
    }

    private fun assertNotCut(view: android.widget.TextView) {
        val layout = view.layout
        val cut = (0 until layout.lineCount).sumOf { layout.getEllipsisCount(it) }
        org.junit.Assert.assertEquals("\"${view.text}\" is cut off", 0, cut)
    }

    private fun all(view: android.view.View): List<android.widget.TextView> = when (view) {
        is android.view.ViewGroup -> (0 until view.childCount).flatMap { all(view.getChildAt(it)) }
        is android.widget.TextView -> listOf(view)
        else -> emptyList()
    }

    private fun phoneOnly() {
        bridge.voip = false
        bridge.numbers.clear()
    }

    private fun texts(view: android.view.View): List<String> = when (view) {
        is android.view.ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        is android.widget.TextView -> listOf(view.text.toString())
        else -> emptyList()
    }

    private fun renderAll(suffix: String) {
        shoot("home$suffix", HomeActivity::class)
        shoot("dialer$suffix", DialerActivity::class, Intent().putExtra(DialerActivity.EXTRA_NUMBER, "266"))
        shoot("contacts$suffix", ContactsActivity::class)
        shoot("numbers$suffix", NumbersActivity::class)
        shoot("settings$suffix", SettingsActivity::class)
        shoot("blocked$suffix", com.busycall.app.blocking.BlockedActivity::class)
        ringing(); shoot("incoming$suffix", IncomingCallActivity::class, callIntent())
        talking(); shoot("in-call$suffix", InCallActivity::class, callIntent())
    }

    private fun ringing() = setCall(CallState.Ringing, incoming = true, seconds = 0)
    private fun talking() = setCall(CallState.Connected, incoming = false, seconds = 222)

    private fun setCall(state: CallState, incoming: Boolean, seconds: Int) {
        bridge.calls.clear()
        bridge.calls += CallUi(CALL_ID, "Anna Becker", "sip:+15550198@pbx.school.org", "Office · 104",
            incoming, state, seconds, numberId = "sip:104@pbx.school.org")
    }

    private fun callIntent() = Intent().putExtra(CallRouter.EXTRA_CALL_ID, CALL_ID)

    /** Opens a screen and lets its background work settle; the caller closes it. */
    private fun <T : Activity> start(screen: KClass<T>, extras: Intent): ActivityController<T> {
        val intent = Intent(RuntimeEnvironment.getApplication(), screen.java).putExtras(extras)
        val controller = Robolectric.buildActivity(screen.java, intent).setup()
        // Dialer matching runs on a background thread, then posts to the main looper.
        repeat(5) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        return controller
    }

    /** The Block calls menu, on a real screen's width: every choice's explanation is whole. */
    @Test fun blockCallsMenu() {
        val activity = start(com.busycall.app.settings.SettingsActivity::class, Intent()).get()
        com.busycall.app.ui.BlockMenu.show(activity) {}
        shadowOf(Looper.getMainLooper()).idle()
        val card = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        card.measure(View.MeasureSpec.makeMeasureSpec(232, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(312, View.MeasureSpec.AT_MOST))
        card.layout(0, 0, card.measuredWidth, card.measuredHeight)
        all(card).filter { it.isShown && it.layout != null }.forEach { assertNotCut(it) }
        val bitmap = Bitmap.createBitmap(card.width, card.height, Bitmap.Config.ARGB_8888)
        card.draw(Canvas(bitmap))
        OUT.mkdirs()
        File(OUT, "block-calls-menu.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Opens a screen, closes it, and returns the activity (for checks after it ran). */
    private fun <T : Activity> open(screen: KClass<T>, extras: Intent = Intent()): T {
        val controller = start(screen, extras)
        return controller.get().also { controller.pause().stop().destroy() }
    }

    private fun <T : Activity> shoot(name: String, screen: KClass<T>, extras: Intent = Intent(), before: (T) -> Unit = {}) {
        val controller = start(screen, extras)
        before(controller.get())
        shadowOf(Looper.getMainLooper()).idle()
        val root = controller.get().window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        OUT.mkdirs()
        File(OUT, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        controller.pause().stop().destroy()
    }

    private companion object {
        const val CALL_ID = 7L
        val OUT = File("build/screenshots")

        fun recent(name: String, uri: String, label: String, dir: CallDirection, missed: Boolean, minutesAgo: Long) =
            RecentUi(name, uri, label, "sip:104@pbx.school.org", dir, missed,
                System.currentTimeMillis() - minutesAgo * 60_000, inContacts = !name.startsWith("+"))
    }
}
