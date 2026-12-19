package com.busycall.app.ui

import android.app.Activity
import android.os.Build
import android.view.WindowManager

/** Which BusyCall call screen is in front, for the END-key service (keys/EndKeyService). */
object CallScreens {
    /** True between InCallActivity's onResume and onPause. */
    @Volatile
    var inCallInFront = false

    /**
     * Shows a call screen over the lock screen below Android 8.1, where the manifest's
     * `showWhenLocked` and `turnScreenOn` don't exist yet: the old window flags do the same.
     */
    @Suppress("DEPRECATION")
    fun showOverLock(activity: Activity, turnScreenOn: Boolean) {
        if (Build.VERSION.SDK_INT >= 27) return
        var flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        if (turnScreenOn) flags = flags or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        activity.window.addFlags(flags)
    }
}
