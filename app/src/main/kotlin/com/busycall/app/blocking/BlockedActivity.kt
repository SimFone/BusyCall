package com.busycall.app.blocking

import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import com.busycall.app.bridge.Bridges
import com.busycall.app.bridge.PlaceResult
import com.busycall.app.call.Calling
import com.busycall.app.call.InCallActivity
import com.busycall.app.ui.FlipBaseActivity
import com.busycall.app.ui.RowList
import com.busycall.app.ui.MenuItem
import com.busycall.app.ui.Menus
import com.busycall.app.ui.RowTone
import com.busycall.app.ui.Rows
import com.busycall.app.ui.Words
import com.tutpro.baresip.R

/**
 * Blocked calls (owner, 2026-11-20): every call BusyCall's blocking rejected, newest first.
 * Works like Home's call log (owner, 2026-12-02): a red blocked-phone icon, the name, then
 * `Spam · Ohio · to Office · 9:42`; OK opens Blocked details, CALL (or holding OK) calls back
 * from the number it was to. A rejected caller normally reached voicemail. The first row is
 * Call blocking (owner, 2026-12-19), where each number's block mode is set.
 */
class BlockedActivity : FlipBaseActivity() {

    private val viewModel = BlockedViewModel()
    private lateinit var list: RowList<BlockedItem>
    private lateinit var hint: TextView
    private val blockedIcon by lazy { getDrawable(R.drawable.bc_ic_call_blocked) }

    override val usesCallHold = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.bc_activity_listview)
        findViewById<TextView>(R.id.bc_title).setText(R.string.bc_blocked_title)
        hint = findViewById(R.id.bc_list_hint)
        list = RowList(
            findViewById(R.id.bc_listview),
            listOf(R.layout.bc_row, R.layout.bc_call_row),
            layoutOf = { if (it is BlockedItem.Call) R.layout.bc_call_row else R.layout.bc_row },
            bind = ::bindRow,
            onClick = {
                when (it) {
                    BlockedItem.Setting -> CallBlockingMenu.open(this, onChanged = ::render)
                    is BlockedItem.Call -> BlockedDetailsActivity.open(this, it.row.item)
                }
            },
        )
        setFooterHint(getString(R.string.bc_blocked_footer))
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    /** CALL or a held OK calls back; a short OK opens details (the row's click). */
    override fun onCallOrOk(held: Boolean, callKey: Boolean): Boolean {
        val row = (list.selected() as? BlockedItem.Call)?.row ?: return false
        if (!held && !callKey) return false
        val (fromId, dial) = viewModel.callBackTarget(row)
        Calling.start(this, dial, row.item.peerName, held = false, callBackFrom = fromId)
        return true
    }

    private fun render() {
        val rows = viewModel.rows()
        hint.text = if (rows.isEmpty()) getString(R.string.bc_blocked_empty) else ""
        hint.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        list.submit(listOf(BlockedItem.Setting) + rows.map { BlockedItem.Call(it) })
        list.focusIfNothingFocused(currentFocus)
    }

    private fun bindRow(row: View, item: BlockedItem) {
        when (item) {
            BlockedItem.Setting -> {
                Rows.setText(row.findViewById(R.id.bc_row_title), getString(R.string.bc_blocking_title))
                Rows.setText(row.findViewById(R.id.bc_row_subtitle), CallBlockingMenu.summary(this))
                Rows.tone(row.findViewById(R.id.bc_row_subtitle), RowTone.Muted)
                Rows.setText(row.findViewById(R.id.bc_row_trailing), null)
            }
            is BlockedItem.Call -> {
                row.findViewById<ImageView>(R.id.bc_call_row_icon).apply {
                    setImageDrawable(blockedIcon)
                    contentDescription = getString(R.string.bc_reason_blocked)
                }
                row.findViewById<TextView>(R.id.bc_call_row_name).text = item.row.item.peerName
                row.findViewById<TextView>(R.id.bc_call_row_time).text = Words.time(this, item.row.time)
                row.findViewById<TextView>(R.id.bc_call_row_line).text = BlockedText.line(this, item.row)
            }
        }
    }
}

/** Blocked calls' rows: Call blocking, then the blocked calls. */
sealed class BlockedItem {
    object Setting : BlockedItem()
    data class Call(val row: BlockedRow) : BlockedItem()
}

/** "Spam · Ohio · to Office" (the place left out when unknown); the time is at the end of the line. */
object BlockedText {
    fun line(activity: android.app.Activity, row: BlockedRow): String {
        val why = Words.blockReason(activity, row.item.reason)
        val to = activity.getString(R.string.bc_recent_to, row.item.numberLabel)
        return row.item.place?.let { activity.getString(R.string.bc_blocked_line_place, why, it.name, to) }
            ?: activity.getString(R.string.bc_blocked_line, why, to)
    }
}
