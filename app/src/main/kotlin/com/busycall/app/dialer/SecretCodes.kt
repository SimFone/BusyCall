package com.busycall.app.dialer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.TelephonyManager

/**
 * Android "secret codes" such as `*#*#2387#*#*` (developer options on the Sonim XP3800). The dialer
 * is what runs them, on the last `*`, without CALL (guide templates/SecretCodes.kt).
 */
object SecretCodes {

    private val PATTERN = Regex("""\*#\*#(\d+)#\*#\*""")

    /** The digits of a complete code, or null. */
    fun codeIn(typed: String): String? = PATTERN.matchEntire(typed)?.groupValues?.get(1)

    /** Hands [code] to Android. False if refused: from Android 8 only the default phone app may. */
    fun run(ctx: Context, code: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).sendDialerSpecialCode(code)
        } else {
            ctx.sendBroadcast(Intent("android.provider.Telephony.SECRET_CODE", Uri.parse("android_secret_code://$code")))
        }
        true
    } catch (e: SecurityException) {
        false
    }
}
