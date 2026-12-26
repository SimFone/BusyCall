package com.busycall.app

import android.app.Application
import android.app.job.JobScheduler
import android.content.Context
import com.busycall.app.blocking.SpamListJob
import com.busycall.app.bridge.BlockMode
import com.busycall.app.bridge.CallState
import com.busycall.app.bridge.CallUi
import com.busycall.app.call.CallRouter
import com.busycall.app.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The Android side of call blocking: the spam list's job, and noticing emergency calls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 36], application = Application::class)
class ScreeningTest {

    private val app: Context get() = RuntimeEnvironment.getApplication()

    /** Prefs keeps the first app of the process; each test has its own. */
    @Before fun setUp() {
        Prefs::class.java.getDeclaredField("app").apply { isAccessible = true }.set(null, null)
        Prefs.init(app)
    }

    @Test fun `the list's job runs only while a number blocks calls`() {
        val jobs = app.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        SpamListJob.sync(app)
        assertEquals(0, jobs.allPendingJobs.size)
        Prefs.setBlockMode("sip:104@pbx", BlockMode.KnownSpam.key)
        SpamListJob.sync(app)
        SpamListJob.sync(app)
        assertEquals(1, jobs.allPendingJobs.size)
        Prefs.setBlockMode("sip:104@pbx", null)
        SpamListJob.sync(app)
        assertEquals(0, jobs.allPendingJobs.size)
    }

    @Test fun `only an outgoing emergency call pauses blocking`() {
        val bridge = FakeBridge()
        bridge.calls += CallUi(1, "Mom", "tel:+15550142", "Phone (SIM)", false, CallState.Dialing, 0, isSim = true)
        bridge.calls += CallUi(2, "911", "tel:911", "Phone (SIM)", false, CallState.Dialing, 0, isSim = true)
        CallRouter.onOutgoingCall(app, 1, bridge)
        assertEquals(0, bridge.emergencyCalls)
        CallRouter.onOutgoingCall(app, 2, bridge)
        assertEquals(1, bridge.emergencyCalls)
    }
}
