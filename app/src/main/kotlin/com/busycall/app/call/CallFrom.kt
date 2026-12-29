package com.busycall.app.call

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import com.busycall.app.bridge.Bridge
import com.busycall.app.bridge.Bridges
import com.busycall.app.bridge.EmergencyRoute
import com.busycall.app.bridge.Emergency
import com.busycall.app.bridge.NumberStatus
import com.busycall.app.bridge.PlaceProblem
import com.busycall.app.bridge.PlaceResult
import com.busycall.app.dialer.OtherDialer
import com.busycall.app.ui.MenuItem
import com.busycall.app.ui.Menus
import com.busycall.app.ui.Words
import com.tutpro.baresip.R

/**
 * One way to call: a SIP number, or the phone's SIM. The SIM has [id] null when it only opens
 * the phone's dialer (ACTION_DIAL), or upstream's Mobile account id with [isSim] while BusyCall
 * is the phone's dialer (the call runs on BusyCall's screens).
 */
data class FromChoice(
    val id: String?,
    val label: String,
    val number: String,
    val status: NumberStatus? = null,
    val isSim: Boolean = false,
)

/** What pressing OK/CALL on a new call leads to. */
sealed class CallFromStep {
    /** Show the Call from… picker. */
    data class Pick(val choices: List<FromChoice>) : CallFromStep()
    /** Call now from this choice. */
    data class CallNow(val from: FromChoice) : CallFromStep()
    object NoNumber : CallFromStep()
}

/** Where a call from Phone (SIM) goes. */
sealed class SimRoute {
    /** Runs on BusyCall's screens, from upstream's Mobile account [id]. */
    data class InBusyCall(val id: String) : SimRoute()
    /** The phone's own dialer, number filled in. */
    object PhoneDialer : SimRoute()
    /** BusyCall is the dialer but has no SIM to call with (none in, or not ready yet). */
    object NotReady : SimRoute()
}

/**
 * Where a call goes out from (owner, 2026-11-20). Pure, unit-tested.
 * - A call-back (Recents, Call log) uses the number the call came in on, no picker (AGENTS §6).
 * - New calls: a hold of OK/CALL calls from ★ (the first choice); a short press opens the
 *   picker, unless there is only one way to call.
 */
object CallFromDecision {

    /**
     * SIP numbers, ★ default first, then Phone (SIM) when the phone has telephony; Phone (SIM)
     * first when it is ★ (owner, 2026-12-16).
     */
    fun choices(bridge: Bridge, hasTelephony: Boolean): List<FromChoice> {
        val sip = if (bridge.isRunning()) bridge.numbers().sortedByDescending { it.isDefault } else emptyList()
        val sim = (if (bridge.isRunning()) bridge.sim() else null)?.let {
            FromChoice(it.id, "", "", if (it.ready) NumberStatus.Registered else NumberStatus.NoConnection, isSim = true)
        } ?: if (hasTelephony) FromChoice(null, "", "") else null
        val sipChoices = sip.map { FromChoice(it.id, it.label, it.number, it.status) }
        return if (sim != null && bridge.simIsDefault()) listOf(sim) + sipChoices else sipChoices + listOfNotNull(sim)
    }

    /**
     * Never [SimRoute.PhoneDialer] while BusyCall is the phone's dialer: that request would come
     * straight back to BusyCall and no call would go out.
     */
    fun simRoute(isDefaultPhoneApp: Boolean, simId: String?): SimRoute = when {
        simId != null -> SimRoute.InBusyCall(simId)
        isDefaultPhoneApp -> SimRoute.NotReady
        else -> SimRoute.PhoneDialer
    }

    fun decide(held: Boolean, choices: List<FromChoice>, callBackFrom: String? = null): CallFromStep {
        callBackFrom?.let { id -> choices.firstOrNull { it.id == id }?.let { return CallFromStep.CallNow(it) } }
        if (choices.isEmpty()) return CallFromStep.NoNumber
        if (held || choices.size == 1) return CallFromStep.CallNow(choices.first())
        return CallFromStep.Pick(choices)
    }
}

/**
 * Places a new call the BusyCall way: decides with [CallFromDecision], shows the Call from…
 * picker when needed, then calls through the bridge, or hands a SIM call to the phone's dialer
 * (PLAN §5.2). Failures come back to [onProblem] in plain words.
 */
object Calling {

    fun start(
        activity: Activity,
        dial: String,
        shown: String,
        held: Boolean,
        callBackFrom: String? = null,
        onPlaced: () -> Unit = {},
        onProblem: (String) -> Unit = { Toast.makeText(activity, it, Toast.LENGTH_LONG).show() },
    ) {
        if (Bridges.current.isEmergencyNumber(activity, dial)) {
            emergency(activity, dial, onPlaced, onProblem)
            return
        }
        // Before Call from…: no point picking a number for a call the MDM refuses.
        if (!Bridges.current.mdmAllows(activity, dial)) {
            onProblem(activity.getString(R.string.bc_mdm_not_allowed))
            return
        }
        val hasTelephony = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        val choices = CallFromDecision.choices(Bridges.current, hasTelephony)
        when (val step = CallFromDecision.decide(held, choices, callBackFrom)) {
            CallFromStep.NoNumber -> onProblem(activity.getString(R.string.bc_dialer_no_numbers))
            is CallFromStep.CallNow -> place(activity, step.from, dial, onPlaced, onProblem)
            is CallFromStep.Pick -> Menus.show(
                activity,
                activity.getString(R.string.bc_callfrom_title, shown),
                step.choices.map { c ->
                    MenuItem(label(activity, c), subtitle(activity, c)) { place(activity, c, dial, onPlaced, onProblem) }
                },
                message = activity.getString(R.string.bc_callfrom_tip),
            )
        }
    }

    /** Where an emergency call would go out now (for the Dialer's hint and for [start]). */
    fun emergencyRoute(activity: Activity): EmergencyRoute {
        val bridge = Bridges.current
        return Emergency.route(bridge.cellState(activity), if (bridge.isRunning()) bridge.numbers() else emptyList())
    }

    /**
     * An emergency number: no picker and no ★ (owner, 2026-11-20). The phone network while there
     * is any cell service; with none, right away over a connected VoIP number.
     */
    private fun emergency(activity: Activity, dial: String, onPlaced: () -> Unit, onProblem: (String) -> Unit) {
        when (val route = emergencyRoute(activity)) {
            is EmergencyRoute.Voip -> {
                val n = route.number
                Toast.makeText(
                    activity,
                    activity.getString(R.string.bc_emergency_over_voip, Emergency.digitsOf(dial), n.label, n.number),
                    Toast.LENGTH_LONG,
                ).show()
                place(activity, FromChoice(n.id, n.label, n.number, n.status), dial, onPlaced, onProblem)
            }
            EmergencyRoute.PhoneNetwork -> {
                if (Bridges.current.placeEmergencyCall(activity, dial)) {
                    // BusyCall is the dialer: upstream's InCallService shows the call on our screen.
                    activity.startActivity(Intent(activity, InCallActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    onPlaced()
                    return
                }
                // The phone's own dialer, number filled in: one press of CALL there.
                openPhoneDialer(activity, Emergency.digitsOf(dial), onProblem)
            }
        }
    }

    fun label(activity: Activity, c: FromChoice): String = when {
        c.id == null || c.isSim -> activity.getString(R.string.bc_sim_title)
        else -> activity.getString(R.string.bc_number_title, c.label, c.number)
    }

    private fun subtitle(activity: Activity, c: FromChoice): String = when {
        c.isSim -> activity.getString(if (c.status == NumberStatus.Registered) R.string.bc_sim_ready else R.string.bc_sim_no_service)
        c.status == null -> activity.getString(
            if (Bridges.current.isDefaultPhoneApp(activity)) R.string.bc_sim_no_service else R.string.bc_sim_subtitle)
        else -> Words.status(activity, c.status)
    }

    private fun place(activity: Activity, from: FromChoice, dial: String, onPlaced: () -> Unit, onProblem: (String) -> Unit) {
        if (from.id == null) {
            val bridge = Bridges.current
            val isDialer = bridge.isDefaultPhoneApp(activity)
            // The SIM may have become ready since the choices were made; this also adds it.
            if (isDialer && bridge.isRunning()) bridge.startSimCalls(activity)
            when (val route = CallFromDecision.simRoute(isDialer, if (isDialer) bridge.sim()?.id else null)) {
                is SimRoute.InBusyCall -> place(activity, from.copy(id = route.id, isSim = true), dial, onPlaced, onProblem)
                // Phone (SIM): the phone's own dialer, number filled in (PLAN §5.2). Never ACTION_CALL.
                SimRoute.PhoneDialer ->
                    openPhoneDialer(activity, dial.substringAfter("tel:").substringAfter("sip:").substringBefore('@'), onProblem)
                SimRoute.NotReady -> onProblem(activity.getString(
                    if (bridge.isRunning()) R.string.bc_sim_not_ready else R.string.bc_problem_not_running))
            }
            return
        }
        when (val result = Bridges.current.placeCall(activity, from.id, dial)) {
            PlaceResult.Placed -> {
                // A second call from "+ Call": back to the existing In call screen (CLEAR_TOP), not a new one.
                activity.startActivity(Intent(activity, InCallActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                onPlaced()
            }
            is PlaceResult.Failed -> onProblem(activity.getString(problemText(result.problem)))
        }
    }

    private fun openPhoneDialer(activity: Activity, number: String, onProblem: (String) -> Unit) {
        try {
            val intent = OtherDialer.intent(activity, Uri.fromParts("tel", number, null))
            if (intent != null) return activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // Told below.
        }
        onProblem(activity.getString(R.string.bc_sim_no_dialer))
    }

    fun problemText(problem: PlaceProblem): Int = when (problem) {
        PlaceProblem.ServiceNotRunning -> R.string.bc_problem_not_running
        PlaceProblem.NoNumber -> R.string.bc_dialer_no_numbers
        PlaceProblem.InvalidAddress -> R.string.bc_dialer_invalid
        PlaceProblem.PhoneBusy -> R.string.bc_dialer_phone_busy
        PlaceProblem.Failed -> R.string.bc_dialer_failed
        PlaceProblem.Emergency -> R.string.bc_emergency_phone_network
        PlaceProblem.NotAllowed -> R.string.bc_mdm_not_allowed
    }
}
