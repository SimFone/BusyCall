package com.busycall.app.blocking

import android.app.Activity
import android.widget.Toast
import com.busycall.app.bridge.BlockMode
import com.busycall.app.bridge.Bridge
import com.busycall.app.bridge.Bridges
import com.busycall.app.ui.BlockMenu
import com.busycall.app.ui.MenuItem
import com.busycall.app.ui.Menus
import com.busycall.app.ui.Words
import com.tutpro.baresip.R

/** A number whose calls can be blocked: a SIP number, or Phone (SIM) while BusyCall runs SIM calls. */
data class BlockTarget(val id: String, val label: String, val number: String, val isSim: Boolean, val mode: BlockMode)

/**
 * Call blocking in one place (owner, 2026-12-19: easier to find than Numbers › Edit), from the
 * top of Blocked calls and from Settings. Each number keeps its own mode, as before.
 */
class CallBlocking(private val bridge: Bridge = Bridges.current) {

    /** Every number that can block, SIP numbers first; empty until the phone service runs. */
    fun targets(): List<BlockTarget> {
        if (!bridge.isRunning()) return emptyList()
        val sip = bridge.numbers().map { BlockTarget(it.id, it.label, it.number, isSim = false, mode = bridge.blockMode(it.id)) }
        val sim = bridge.sim()?.let { BlockTarget(it.id, "", "", isSim = true, mode = bridge.blockMode(it.id)) }
        return sip + listOfNotNull(sim)
    }

    /** The mode every number shares; null when they differ or there are none. */
    fun shared(targets: List<BlockTarget>): BlockMode? = targets.map { it.mode }.distinct().singleOrNull()

    fun set(target: BlockTarget, mode: BlockMode) = bridge.setBlockMode(target.id, mode)
}

/** The Call blocking row and its menus, shared by Blocked calls and Settings. */
object CallBlockingMenu {

    /** "Known spam" when every number agrees, "Different for each number" when not, "Off" with none. */
    fun summary(activity: Activity, blocking: CallBlocking = CallBlocking()): String {
        val targets = blocking.targets()
        if (targets.isEmpty()) return Words.blockMode(activity, BlockMode.Off)
        return blocking.shared(targets)?.let { Words.blockMode(activity, it) }
            ?: activity.getString(R.string.bc_blocking_mixed)
    }

    /** One number: the Off · Known spam · Not in contacts choice at once. Several: which number first. */
    fun open(activity: Activity, onChanged: () -> Unit, blocking: CallBlocking = CallBlocking()) {
        val targets = blocking.targets()
        when (targets.size) {
            0 -> Toast.makeText(activity, R.string.bc_blocking_none, Toast.LENGTH_LONG).show()
            1 -> choose(activity, blocking, targets[0], onChanged)
            else -> Menus.show(activity, activity.getString(R.string.bc_blocking_title), targets.map { t ->
                MenuItem(name(activity, t), Words.blockMode(activity, t.mode)) { choose(activity, blocking, t, onChanged) }
            })
        }
    }

    private fun choose(activity: Activity, blocking: CallBlocking, target: BlockTarget, onChanged: () -> Unit) =
        BlockMenu.show(activity, activity.getString(R.string.bc_blocking_for, name(activity, target))) { mode ->
            blocking.set(target, mode)
            onChanged()
        }

    private fun name(activity: Activity, t: BlockTarget): String =
        if (t.isSim) activity.getString(R.string.bc_sim_title) else activity.getString(R.string.bc_number_title, t.label, t.number)
}
