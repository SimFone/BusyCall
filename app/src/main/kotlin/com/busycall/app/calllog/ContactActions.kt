package com.busycall.app.calllog

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import android.widget.Toast
import com.busycall.app.bridge.Bridges
import com.busycall.app.bridge.PeerName
import com.busycall.app.ui.MenuItem
import com.busycall.app.ui.Menus
import com.tutpro.baresip.R

/** Which app a "Send a text" goes to (pure, unit-tested). */
object TextTarget {
    sealed interface Choice
    data class Package(val pkg: String) : Choice
    data object NoDefault : Choice

    /**
     * The phone's default SMS app, never BusyCall itself: upstream's manifest also offers
     * SENDTO smsto (its messaging screen, which BusyCall never shows).
     */
    fun decide(defaultPkg: String?, ownPkg: String): Choice =
        if (defaultPkg.isNullOrEmpty() || defaultPkg == ownPkg) NoDefault else Package(defaultPkg)
}

/** Add to contacts (new or existing), Open contact and Send a text, in the phone's own apps. */
object ContactActions {

    /** The number to put in a contact: `+13782343189` or `3782343189`. */
    fun numberOf(peerUri: String): String = PeerName.phoneNumber(peerUri) ?: PeerName.userPart(peerUri)

    fun addToContacts(activity: Activity, peerUri: String) = addNumberToContacts(activity, numberOf(peerUri))

    /** Add [number] (as typed, e.g. in the Dialer) to a new or existing contact. */
    fun addNumberToContacts(activity: Activity, number: String) {
        if (!Bridges.current.hasContactsPermission(activity)) {
            Toast.makeText(activity, R.string.bc_contacts_off, Toast.LENGTH_LONG).show()
            return
        }
        Menus.show(
            activity, activity.getString(R.string.bc_details_add_contact),
            listOf(
                MenuItem(activity.getString(R.string.bc_details_new_contact)) {
                    launch(activity, Intent(ContactsContract.Intents.Insert.ACTION)
                        .setType(ContactsContract.RawContacts.CONTENT_TYPE)
                        .putExtra(ContactsContract.Intents.Insert.PHONE, number))
                },
                MenuItem(activity.getString(R.string.bc_details_existing_contact)) {
                    launch(activity, Intent(Intent.ACTION_INSERT_OR_EDIT)
                        .setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                        .putExtra(ContactsContract.Intents.Insert.PHONE, number))
                },
            ),
        )
    }

    fun openContact(activity: Activity, peerUri: String) {
        val uri = Bridges.current.contactUri(activity, peerUri)
        if (uri == null) {
            Toast.makeText(activity, R.string.bc_details_no_contact, Toast.LENGTH_LONG).show()
            return
        }
        launch(activity, Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
    }

    /** Send a text: the default messaging app opens on [number] (owner, 2026-12-16). Never logged. */
    fun sendText(activity: Activity, number: String) {
        when (val target = TextTarget.decide(Telephony.Sms.getDefaultSmsPackage(activity), activity.packageName)) {
            TextTarget.NoDefault -> Toast.makeText(activity, R.string.bc_text_no_app, Toast.LENGTH_LONG).show()
            is TextTarget.Package -> try {
                activity.startActivity(
                    Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).setPackage(target.pkg)
                )
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(activity, R.string.bc_text_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun launch(activity: Activity, intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.bc_details_no_contacts_app, Toast.LENGTH_LONG).show()
        }
    }
}
