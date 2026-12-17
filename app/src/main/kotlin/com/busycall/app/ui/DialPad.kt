package com.busycall.app.ui

import android.app.Activity
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.busycall.app.dialer.KeypadMatcher
import com.tutpro.baresip.R

/**
 * The on-screen 3×4 dial pad (PLAN.md §3.2), **only on phones with no number keys** (AGENTS §3):
 * the Dialer types with it, In call sends keypad tones. Each key shows its letters (the same map
 * the Dialer matches names with), and holding 0 types `+`. Keys are focusable and tappable.
 */
object DialPad {

    private val ROWS = listOf("123", "456", "789", "*0#")

    /** Whether this phone gets the pad at all. */
    fun wanted(activity: Activity): Boolean = !SystemBars.isKeypadPhone(activity)

    /** Fills [container] (a vertical LinearLayout) with the pad and shows it, on touch-only phones. */
    fun attach(container: LinearLayout, onKey: (Char) -> Unit, onPlus: (() -> Unit)? = null) {
        val activity = container.context as Activity
        if (!wanted(activity)) {
            container.visibility = View.GONE
            return
        }
        container.removeAllViews()
        val gap = activity.resources.getDimensionPixelSize(R.dimen.bc_pad_gap)
        for (keys in ROWS) {
            val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in keys) {
                val key = TextView(activity, null, 0, R.style.BcButton_PadKey).apply {
                    text = label(activity, c)
                    contentDescription = c.toString()
                    setOnClickListener { onKey(c) }
                    if (c == '0' && onPlus != null) setOnLongClickListener { onPlus(); true }
                }
                row.addView(key, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { setMargins(gap, gap, gap, gap) })
            }
            container.addView(row)
        }
        container.visibility = View.VISIBLE
    }

    /** "2" over a smaller "ABC"; "0" over "+". */
    private fun label(activity: Activity, c: Char): CharSequence {
        val letters = if (c == '0') "+" else ('a'..'z').filter { KeypadMatcher.digitOf(it) == c }
            .joinToString("").uppercase()
        val text = SpannableStringBuilder(c.toString())
        // Every key has a second line, so all keys are the same height.
        val start = text.length
        text.append('\n').append(letters.ifEmpty { " " })
        text.setSpan(RelativeSizeSpan(0.55f), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(ForegroundColorSpan(activity.getColor(R.color.bc_accent_soft)), start, text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }
}
