package com.busycall.app.dialer

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.TelephonyManager
import com.tutpro.baresip.R

/** Which dialer app, other than BusyCall, can be handed a code BusyCall doesn't run itself. */
object OtherDialer {
    /** The first package that handles DIAL and isn't [self], or null. */
    fun pick(packages: List<String>, self: String): String? = packages.firstOrNull { it != self }
}

/**
 * Running the phone codes from [DialerCodes] on Android. The decisions are in DialerCodes (tested);
 * this is only the Android calls.
 */
object PhoneCodes {

    /** Shows the phone's IMEI (`*#06#`), as the phone's own dialer does. Never logged. */
    fun showDeviceId(activity: Activity) {
        AlertDialog.Builder(activity, R.style.BcDialog)
            .setTitle(R.string.bc_code_imei_title)
            .setMessage(deviceId(activity) ?: activity.getString(R.string.bc_code_imei_unavailable))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun deviceId(ctx: Context): String? = try {
        val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        @Suppress("DEPRECATION", "HardwareIds", "MissingPermission") // a refusal is caught below
        val id = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) tm.imei else tm.deviceId
        id?.takeIf { it.isNotBlank() }
    } catch (e: SecurityException) {
        null // Android 10+ keeps it from ordinary apps; the phone's own dialer still shows it.
    } catch (e: Exception) {
        null
    }

    /** Android's regulatory information screen (`*#07#`). False if this phone has none. */
    fun showRegulatoryInfo(activity: Activity): Boolean = try {
        activity.startActivity(Intent(Settings_ACTION_SHOW_REGULATORY_INFO))
        true
    } catch (e: Exception) {
        false
    }

    private const val Settings_ACTION_SHOW_REGULATORY_INFO = "android.settings.SHOW_REGULATORY_INFO"

    /**
     * Hands a code BusyCall doesn't run to the phone's own dialer, which opens with it typed in;
     * its own handler then reacts, as it would if the owner had typed it there. False if there is
     * no other dialer.
     */
    fun handToOtherDialer(activity: Activity, code: String): Boolean {
        val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", code, null))
        val handlers = activity.packageManager.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }
        val pkg = OtherDialer.pick(handlers, activity.packageName) ?: return false
        return try {
            activity.startActivity(intent.setPackage(pkg))
            true
        } catch (e: Exception) {
            false
        }
    }
}
