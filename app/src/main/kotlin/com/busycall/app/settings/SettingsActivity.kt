package com.busycall.app.settings

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import com.busycall.app.blocking.CallBlockingMenu
import com.busycall.app.bridge.Bridge
import com.busycall.app.bridge.Bridges
import android.widget.LinearLayout
import android.widget.TextView
import com.busycall.app.data.Prefs
import com.busycall.app.data.ThemeChoice
import com.busycall.app.keys.KeyLog
import com.busycall.app.keys.LoggedKey
import com.busycall.app.ui.EndKeySetup
import com.busycall.app.ui.FlipBaseActivity
import com.busycall.app.ui.MenuItem
import com.busycall.app.ui.Menus
import com.busycall.app.ui.RowTone
import com.busycall.app.ui.Rows
import com.tutpro.baresip.R

/**
 * Settings (PLAN.md S9): Use for phone (SIM) calls, the END key (and staying ready without a
 * notification), which side the Options key is on, and About/licenses.
 * Audio and update settings come later.
 */
class SettingsActivity : FlipBaseActivity() {

    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.bc_activity_list)
        findViewById<TextView>(R.id.bc_title).setText(R.string.bc_settings_title)
        list = findViewById(R.id.bc_list)
        render()
        list.getChildAt(0)?.let { first -> first.post { if (currentFocus == null) first.requestFocus() } }
    }

    private enum class Item { DefaultFrom, Blocking, PhoneDialer, DeclineTexts, EndKey, KeyLog, OptionsSide, Theme, About }

    override fun onResume() {
        super.onResume()
        render() // the default dialer may have changed in Android's settings
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != Bridge.DIALER_REQUEST) return
        if (Bridges.current.isDefaultPhoneApp(this)) {
            if (Bridges.current.startSimCalls(this)) Toast.makeText(this, R.string.bc_dialer_on, Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, R.string.bc_dialer_not_set, Toast.LENGTH_LONG).show()
        }
        render()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != Bridge.PHONE_REQUEST) return
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            if (Bridges.current.startSimCalls(this)) Toast.makeText(this, R.string.bc_dialer_on, Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, R.string.bc_dialer_no_permission, Toast.LENGTH_LONG).show()
        }
        render()
    }

    /** "Use for phone (SIM) calls": on asks Android; off goes to Android's default-apps screen. */
    private fun togglePhoneDialer() {
        val bridge = Bridges.current
        if (!bridge.isDefaultPhoneApp(this)) {
            bridge.askToBeDefaultPhoneApp(this)
            return
        }
        Menus.confirm(this, getString(R.string.bc_dialer_off_title), getString(R.string.bc_dialer_off_message),
            getString(R.string.bc_dialer_off_open)) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
    }

    /** Every way to call, ★ first (the same list as Call from…). */
    private fun defaultChoices(): List<com.busycall.app.call.FromChoice> =
        com.busycall.app.call.CallFromDecision.choices(Bridges.current, packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY))

    private fun choiceLabel(c: com.busycall.app.call.FromChoice): String =
        if (c.id == null || c.isSim) getString(R.string.bc_sim_title) else getString(R.string.bc_number_title, c.label, c.number)

    private fun chooseDefault(choices: List<com.busycall.app.call.FromChoice>) {
        Menus.show(this, getString(R.string.bc_settings_default_from), choices.mapIndexed { i, c ->
            val label = choiceLabel(c)
            MenuItem(if (i == 0) getString(R.string.bc_number_default, label) else label) {
                if (c.id == null || c.isSim) Bridges.current.setSimDefault() else Bridges.current.setDefault(c.id)
                Toast.makeText(this, getString(R.string.bc_default_set,
                    if (c.id == null || c.isSim) getString(R.string.bc_sim_title) else c.label), Toast.LENGTH_SHORT).show()
                render()
            }
        })
    }

    private fun themeLabel(t: ThemeChoice): String = getString(when (t) {
        ThemeChoice.System -> if (android.os.Build.VERSION.SDK_INT >= 29) R.string.bc_theme_system else R.string.bc_theme_system_old
        ThemeChoice.Light -> R.string.bc_theme_light
        ThemeChoice.Dark -> R.string.bc_theme_dark
    })

    /** Settings › Theme (owner, 2026-12-19): this screen redraws now, the others when they come back. */
    private fun chooseTheme() {
        val current = Prefs.theme(this)
        Menus.show(this, getString(R.string.bc_settings_theme), ThemeChoice.values().map { t ->
            MenuItem(if (t == current) getString(R.string.bc_theme_current, themeLabel(t)) else themeLabel(t)) {
                if (t != current) {
                    Prefs.setTheme(this, t)
                    recreate()
                }
            }
        })
    }

    /** Android's quick-responses editor; phones without it get the path in their own dialer. */
    private fun openQuickResponses() {
        try {
            startActivity(Intent(android.telecom.TelecomManager.ACTION_SHOW_RESPOND_VIA_SMS_SETTINGS))
        } catch (e: android.content.ActivityNotFoundException) {
            Toast.makeText(this, R.string.bc_settings_decline_texts_missing, Toast.LENGTH_LONG).show()
        } catch (e: SecurityException) {
            Toast.makeText(this, R.string.bc_settings_decline_texts_missing, Toast.LENGTH_LONG).show()
        }
    }

    private fun describe(k: LoggedKey): String =
        getString(R.string.bc_settings_key_log_entry, k.name, k.keyCode, k.scanCode, getString(
            if (k.source == "service") R.string.bc_settings_key_log_service else R.string.bc_settings_key_log_screen))

    private fun render() {
        // Only phones with a SIM can use BusyCall for phone calls.
        val sim = packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
        val items = Item.values().filter { (it != Item.PhoneDialer && it != Item.DeclineTexts) || sim }
        Rows.fill(list, items) { row, title, subtitle, _, item ->
            when (item) {
                Item.PhoneDialer -> {
                    val on = Bridges.current.isDefaultPhoneApp(this)
                    Rows.setText(title, getString(R.string.bc_settings_phone_dialer))
                    Rows.setText(subtitle, getString(if (on) R.string.bc_settings_phone_dialer_on else R.string.bc_settings_phone_dialer_off))
                    Rows.tone(subtitle, RowTone.Muted)
                    row.setOnClickListener { togglePhoneDialer() }
                }
                Item.DefaultFrom -> {
                    // ★: where a held OK/CALL calls from (owner, 2026-12-16).
                    val running = Bridges.current.isRunning()
                    val choices = defaultChoices()
                    val star = choices.firstOrNull()
                    Rows.setText(title, getString(R.string.bc_settings_default_from))
                    Rows.setText(subtitle, when {
                        !running -> getString(R.string.bc_home_starting)
                        star == null -> getString(R.string.bc_settings_default_from_none)
                        else -> getString(R.string.bc_number_default, choiceLabel(star))
                    })
                    Rows.tone(subtitle, RowTone.Muted)
                    row.setOnClickListener {
                        when {
                            !running -> render()
                            star == null -> startActivity(Intent(this, com.busycall.app.numbers.NumbersActivity::class.java))
                            else -> chooseDefault(choices)
                        }
                    }
                }
                Item.Blocking -> {
                    // Also at the top of Blocked calls (owner, 2026-12-19).
                    val running = Bridges.current.isRunning()
                    Rows.setText(title, getString(R.string.bc_blocking_title))
                    Rows.setText(subtitle, if (running) CallBlockingMenu.summary(this) else getString(R.string.bc_home_starting))
                    Rows.tone(subtitle, RowTone.Muted)
                    row.setOnClickListener { if (running) CallBlockingMenu.open(this, onChanged = ::render) else render() }
                }
                Item.DeclineTexts -> {
                    // Android's own quick responses: the same list the phone's dialer edits (owner, 2026-12-16).
                    Rows.setText(title, getString(R.string.bc_settings_decline_texts))
                    Rows.setText(subtitle, getString(R.string.bc_settings_decline_texts_sub))
                    Rows.tone(subtitle, RowTone.Muted)
                    row.setOnClickListener { openQuickResponses() }
                }
                Item.EndKey -> {
                    val on = EndKeySetup.isOn(this)
                    Rows.setText(title, getString(R.string.bc_settings_end_key))
                    Rows.setText(subtitle, getString(if (on) R.string.bc_settings_end_key_on else R.string.bc_settings_end_key_off))
                    Rows.tone(subtitle, RowTone.Muted)
                    // On or off, both happen in Android's Accessibility settings.
                    row.setOnClickListener { if (on) EndKeySetup.open(this) else EndKeySetup.offer(this) }
                }
                Item.KeyLog -> {
                    // What this phone sends for END, Clear… (SPIKES S8; guide §7).
                    val keys = KeyLog.entries()
                    Rows.setText(title, getString(R.string.bc_settings_key_log))
                    Rows.setText(subtitle, keys.firstOrNull()?.let { describe(it) } ?: getString(R.string.bc_settings_key_log_empty))
                    Rows.tone(subtitle, RowTone.Muted)
                    row.setOnClickListener {
                        val text = if (keys.isEmpty()) getString(R.string.bc_settings_key_log_empty)
                            else KeyLog.entries().joinToString("\n") { describe(it) }
                        Menus.notice(this, getString(R.string.bc_settings_key_log), text)
                        render()
                    }
                }
                Item.OptionsSide -> {
                    Rows.setText(title, getString(R.string.bc_settings_options_side))
                    Rows.setText(subtitle, getString(
                        if (Prefs.isOptionsOnLeft(this)) R.string.bc_settings_side_left else R.string.bc_settings_side_right,
                    ))
                    Rows.tone(subtitle, RowTone.Muted)
                    row.setOnClickListener {
                        Prefs.setOptionsOnLeft(this, !Prefs.isOptionsOnLeft(this))
                        placeOptionsLabel()
                        render()
                    }
                }
                Item.Theme -> {
                    Rows.setText(title, getString(R.string.bc_settings_theme))
                    Rows.setText(subtitle, themeLabel(Prefs.theme(this)))
                    Rows.tone(subtitle, RowTone.Muted)
                    row.setOnClickListener { chooseTheme() }
                }
                Item.About -> {
                    Rows.setText(title, getString(R.string.bc_settings_about))
                    Rows.setText(subtitle, getString(R.string.bc_settings_about_sub))
                    Rows.tone(subtitle, RowTone.Muted)
                    row.setOnClickListener {
                        Menus.notice(this, getString(R.string.bc_settings_about), getString(R.string.bc_about_text))
                    }
                }
            }
        }
    }
}
