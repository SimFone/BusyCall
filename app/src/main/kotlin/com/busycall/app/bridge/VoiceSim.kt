package com.busycall.app.bridge

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager

/**
 * Which SIM phone calls use. A phone with two SIM slots can have no default SIM for calls, even
 * with one SIM in it (Uniwa H6, Android 11: text and data had one, calls didn't). Without a
 * default, the first SIM in slot order is used, so SIM calls work and the call never waits for a
 * "which SIM?" answer that BusyCall has no screen for.
 */
object VoiceSim {

    /** [default] if Android has one, else the first of [active] (in slot order), else none (-1). */
    fun pick(default: Int, active: List<Int>): Int =
        if (default != NONE) default else active.firstOrNull() ?: NONE

    /** The account to name when placing a call: only needed with no [default] and several SIMs. */
    fun <T> accountToName(default: T?, sims: List<T>): T? =
        if (default == null && sims.size > 1) sims.first() else null

    /** The subscription for calls, or `SubscriptionManager.INVALID_SUBSCRIPTION_ID`. */
    fun subscriptionId(ctx: Context): Int {
        val default = SubscriptionManager.getDefaultVoiceSubscriptionId()
        return if (default != NONE) default else pick(default, activeSims(ctx))
    }

    private fun activeSims(ctx: Context): List<Int> {
        if (!mayReadPhoneState(ctx)) return emptyList()
        return try {
            val sm = ctx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            sm.activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex }.map { it.subscriptionId }
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    /** Extras for `TelecomManager.placeCall` on the SIM: empty unless Android would ask which SIM. */
    fun callExtras(ctx: Context, scheme: String): Bundle {
        val extras = Bundle()
        if (!mayReadPhoneState(ctx)) return extras
        try {
            val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val sims: List<PhoneAccountHandle> = tm.callCapablePhoneAccounts.filter {
                tm.getPhoneAccount(it)?.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) == true
            }
            accountToName(tm.getDefaultOutgoingPhoneAccount(scheme), sims)
                ?.let { extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) }
        } catch (e: SecurityException) {
            // Android then picks the SIM itself.
        }
        return extras
    }

    private fun mayReadPhoneState(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    private const val NONE = SubscriptionManager.INVALID_SUBSCRIPTION_ID
}
