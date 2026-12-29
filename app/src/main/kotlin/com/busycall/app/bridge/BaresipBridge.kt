package com.busycall.app.bridge

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.RestrictionsManager
import android.content.pm.PackageManager
import android.os.Build
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.PhoneStateListener
import android.telephony.ServiceState
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.busycall.app.data.Prefs
import com.busycall.app.blocking.SpamListJob
import com.tutpro.baresip.Account
import com.tutpro.baresip.Api
import com.tutpro.baresip.BaresipService
import com.tutpro.baresip.BlockRule
import com.tutpro.baresip.Blocked
import com.tutpro.baresip.Call
import com.tutpro.baresip.CallHistory
import com.tutpro.baresip.Config
import com.tutpro.baresip.Contact
import com.tutpro.baresip.Message
import com.tutpro.baresip.REGISTRATION_INTERVAL
import com.tutpro.baresip.UserAgent
import com.tutpro.baresip.Utils

/**
 * The only BusyCall code that touches baresip-studio's backend (AGENTS.md §2).
 * Everything here calls upstream functions the way upstream's own screens do;
 * no SIP or audio logic of our own. Never logs numbers, names or passwords.
 */
object BaresipBridge : Bridge {

    private const val TAG = "BusyCall"
    const val PERMISSIONS_REQUEST = 4201

    init {
        // BusyCall's call blocking, asked by upstream for every incoming call (UPSTREAM.md).
        BaresipService.callFilter = { aor, peerUri, callerName -> filterCall(aor, peerUri, callerName) }
        // Silent switch and business hours: upstream asks before it starts ringing (UPSTREAM.md).
        BaresipService.ringFilter = { aor ->
            BaresipService.instance?.let { Prefs.init(it) }
            ringsSilently(aor)
        }
    }

    private fun filterCall(aor: String, peerUri: String, callerName: String): Boolean {
        BaresipService.instance?.let { Prefs.init(it) }
        // The MDM's list wins over the user's own settings (owner, 2026-12-16).
        val ctx = BaresipService.instance
        if (ctx != null && !mdmAllows(ctx, peerUri)) {
            Prefs.setBlockReason(CallFilter.keyOf(peerUri), BlockReason.Mdm.key)
            return true
        }
        val mode = BlockMode.of(Prefs.blockMode(aor))
        if (mode == BlockMode.Off) return false
        val earlier = synchronized(BaresipService.blocked) {
            BaresipService.blocked.filter { it.aor == aor && it.request == "invite" }.map { it.peerUri to it.timeStamp }
        }
        val now = System.currentTimeMillis()
        val reason = CallFilter.decide(
            // A SIM call without a number arrives here as upstream's translated "Unknown".
            mode, if (peerUri == ctx?.getString(com.tutpro.baresip.R.string.unknown)) CallFilter.HIDDEN_URI else peerUri,
            callerName, contactIndex().keys,
            Prefs.callers(Prefs.LIST_ALLOWED), Prefs.callers(Prefs.LIST_BLOCKED),
            earlier, now, Prefs.emergencyTime(),
            known = { key -> KnownCallers.knows(key, pastCalls(), now) },
            reported = { key -> ctx != null && SpamListJob.isReported(ctx, key) },
        ) ?: return false
        Prefs.setBlockReason(CallFilter.keyOf(peerUri), reason.key)
        return true
    }

    private fun pastCalls(): List<PastCall> = synchronized(BaresipService.callHistory) {
        BaresipService.callHistory.map {
            PastCall(it.peerUri, it.direction == "out", it.startTime?.timeInMillis, it.stopTime.timeInMillis)
        }
    }

    override fun noteEmergencyCall(ctx: Context) {
        Prefs.init(ctx)
        Prefs.setEmergencyTime(System.currentTimeMillis())
    }

    @Volatile
    private var startRequested = false

    // ---- Service ----

    override fun isRunning(): Boolean = BaresipService.isServiceRunning

    /** The same runtime permissions upstream's MainActivity asks for before starting the service. */
    fun requiredPermissions(): Array<String> = when {
        // Phone-only (below Android 9): no microphone of ours, no backups.
        !BaresipService.voip -> emptyArray()
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECORD_AUDIO,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        Build.VERSION.SDK_INT >= 31 -> arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_CONNECT)
        Build.VERSION.SDK_INT < 29 -> arrayOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        )
        else -> arrayOf(Manifest.permission.RECORD_AUDIO)
    }

    fun missingPermissions(ctx: Context): List<String> =
        requiredPermissions().filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    override fun startService(activity: Activity) {
        loadPlaces(activity)
        // Know the cell connection before anyone dials an emergency number.
        if (activity.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) watchCell(activity)
        val missing = missingPermissions(activity)
        if (missing.isNotEmpty()) {
            // The activity calls startService() again from onRequestPermissionsResult.
            activity.requestPermissions(missing.toTypedArray(), PERMISSIONS_REQUEST)
            return
        }
        // Once per process: the permission result and onResume can both get here.
        if (BaresipService.isStartReceived || startRequested) return
        startRequested = true
        Prefs.init(activity)
        SpamListJob.sync(activity)
        // Same intent as upstream's MainActivity.
        val intent = Intent(activity, BaresipService::class.java)
        intent.action = "Start"
        try {
            ContextCompat.startForegroundService(activity, intent)
        } catch (e: Exception) {
            startRequested = false
            Log.e(TAG, "Failed to start service: ${e.javaClass.simpleName}")
        }
    }

    // ---- Reading ----

    private fun sipAgents(): List<UserAgent> = BaresipService.uas.value.filter { !it.account.isMobile }

    private fun agentOf(id: String): UserAgent? = sipAgents().firstOrNull { it.account.aor == id }

    override fun numbers(): List<NumberUi> {
        val agents = sipAgents()
        // Phone (SIM) ★: no SIP number is the default (owner, 2026-12-16).
        val defaultAor = if (Prefs.simDefault()) null else BaresipService.uas.value.firstOrNull()?.account?.aor
        logPasswordStateOnce(agents)
        return agents.map { ua ->
            val acc = ua.account
            val parts = SipAddress.parse(acc.luri.ifEmpty { acc.aor })
            val status = statusOf(ua)
            NumberUi(
                id = acc.aor,
                label = acc.nickName.ifEmpty { parts.user },
                number = parts.user,
                server = parts.host,
                transport = parts.transport ?: Transport.UDP,
                status = status,
                voicemailNew = acc.vmNew,
                isDefault = acc.aor == defaultAor,
                problem = if (status == NumberStatus.NoConnection)
                    RegistrationReason.of(BaresipService.registrationFailures[acc.aor]) else null,
            )
        }
    }

    // ---- Password diagnostics: yes/no only, never the password or the full number (AGENTS §10) ----

    @Volatile
    private var loggedAfterStart = false

    /** Once per process, when the accounts are first read: did each come back with its password? */
    private fun logPasswordStateOnce(agents: List<UserAgent>) {
        if (loggedAfterStart || agents.isEmpty()) return
        loggedAfterStart = true
        agents.forEach { logPasswordState("loaded", it.account) }
    }

    private fun logPasswordState(event: String, acc: Account) {
        val hasPassword = acc.authPass.isNotEmpty() && acc.authPass != com.tutpro.baresip.NO_AUTH_PASS
        val memoryOnly = BaresipService.aorPasswords.containsKey(acc.aor)
        val savedLine = try {
            java.io.File(BaresipService.filesPath, "accounts").readLines().firstOrNull { it.contains("<${acc.luri}>") }
        } catch (e: Exception) {
            null
        }
        val inFile = when {
            savedLine == null -> "no line"
            savedLine.contains(";auth_pass=") -> "yes"
            else -> "no"
        }
        val masked = "***" + SipAddress.parse(acc.aor).user.takeLast(2)
        Log.i(TAG, "Number $masked $event: password set=${yesNo(hasPassword)}, memory only=${yesNo(memoryOnly)}, saved in file=$inFile")
    }

    private fun yesNo(b: Boolean) = if (b) "yes" else "no"

    private fun statusOf(ua: UserAgent): NumberStatus = when {
        ua.account.regint == 0 -> NumberStatus.NotRegistering
        ua.status in BaresipService.circleGreen.values -> NumberStatus.Registered
        ua.status in BaresipService.circleRed.values -> NumberStatus.NoConnection
        else -> NumberStatus.Connecting // yellow, or white before the first attempt
    }

    override fun recentsVersion(): Long {
        val (size, newest) = synchronized(BaresipService.callHistory) {
            BaresipService.callHistory.size to (BaresipService.callHistory.lastOrNull()?.stopTime?.timeInMillis ?: 0L)
        }
        return (size.toLong() * 1_000_003L) xor newest xor System.identityHashCode(BaresipService.contacts).toLong()
    }

    override fun recents(limit: Int): List<RecentUi> {
        val history = synchronized(BaresipService.callHistory) { BaresipService.callHistory.toList() }
        return history.asReversed().take(limit).map { toRecentUi(it) }
    }

    override fun recent(peerUri: String, stopMillis: Long): RecentUi? {
        val h = synchronized(BaresipService.callHistory) {
            BaresipService.callHistory.lastOrNull { it.peerUri == peerUri && it.stopTime.timeInMillis == stopMillis }
        } ?: return null
        return toRecentUi(h)
    }

    private fun toRecentUi(h: CallHistory): RecentUi {
        val ua = UserAgent.ofAor(h.aor)
        // A phone number: its contact or the formatted number (PeerName); else upstream's own rule.
        val name = voicemailName(h.peerUri) ?: PeerName.of(h.peerUri, contactIndex())
            ?: if (ua != null) Utils.friendlyUri(h.peerUri, ua.account) else Utils.uriUserPart(h.peerUri)
        val incoming = h.direction == "in"
        return RecentUi(
            peerName = name,
            peerUri = h.peerUri,
            numberLabel = if (ua?.account?.isMobile == true || isSimAor(h.aor)) simLabel()
                else ua?.account?.nickName?.ifEmpty { null } ?: SipAddress.parse(h.aor).user,
            numberId = h.aor,
            direction = if (incoming) CallDirection.In else CallDirection.Out,
            missed = incoming && h.startTime == null,
            timeMillis = (h.startTime ?: h.stopTime).timeInMillis,
            startMillis = h.startTime?.timeInMillis,
            stopMillis = h.stopTime.timeInMillis,
            place = placeOf(h.peerUri),
            inContacts = PeerName.phoneNumber(h.peerUri)?.let { PeerName.matchKey(it) in contactIndex() } ?: false,
        )
    }

    override fun draftOf(id: String): NumberDraft? {
        val acc = agentOf(id)?.account ?: return null
        val parts = SipAddress.parse(acc.luri.ifEmpty { acc.aor })
        val vm = acc.vmUri
        val vmParts = SipAddress.parse(vm)
        return NumberDraft(
            name = acc.nickName,
            server = parts.host,
            port = parts.port,
            user = parts.user,
            authUser = if (acc.authUser == parts.user) "" else acc.authUser,
            password = "",
            transport = parts.transport ?: Transport.UDP,
            voicemail = when {
                vm.isEmpty() -> ""
                vmParts.host == parts.host -> vmParts.user
                else -> vm
            },
            plusRule = plusRuleOf(acc.aor),
            parkNumber = parkNumber(acc.aor),
            blockMode = blockMode(acc.aor),
            nat = NatMode.fromParam(acc.mediaNat),
            stunServer = acc.stunServer.removePrefix("stun:"),
        )
    }

    // ---- Writing ----

    private fun validate(draft: NumberDraft, ownId: String? = null): SaveProblem? {
        if (!isRunning()) return SaveProblem.ServiceNotRunning
        if (!SipAddress.isValidHost(draft.server.trim())) return SaveProblem.InvalidServer
        if (!SipAddress.isValidUser(draft.user.trim())) return SaveProblem.InvalidUser
        if (draft.authUser.isNotBlank() && !Account.checkAuthUser(draft.authUser.trim())) return SaveProblem.InvalidUser
        if (!SipAddress.isValidPort(draft.port)) return SaveProblem.InvalidPort
        if (draft.password.isNotEmpty() && !Account.checkAuthPass(draft.password)) return SaveProblem.InvalidPassword
        val name = draft.name.trim()
        if (!Account.checkDisplayName(name)) return SaveProblem.InvalidName
        if (draft.nat != NatMode.Off && SipAddress.stunUri(draft.stunServer) == null) return SaveProblem.InvalidStun
        if (name.isNotEmpty() && sipAgents().any { it.account.nickName == name && it.account.aor != ownId }) {
            return SaveProblem.NameTaken
        }
        return null
    }

    override fun addNumber(draft: NumberDraft): SaveResult {
        validate(draft)?.let { return SaveResult.Failed(it) }
        val aor = SipAddress.aorOf(draft)
        if (BaresipService.uas.value.any { Utils.uriMatch(it.account.aor, aor) }) {
            return SaveResult.Failed(SaveProblem.AlreadyExists)
        }

        // The account line baresip parses, as upstream's Account.print() writes it.
        // The password is set afterwards, so it never appears in an allocation-failure log line.
        val line = buildString {
            append("<").append(aor).append(">")
            val authUser = draft.authUser.trim()
            if (authUser.isNotEmpty()) append(";auth_user=\"").append(authUser).append("\"")
            val vm = SipAddress.voicemailUri(draft)
            if (vm.isNotEmpty()) append(";mwi=yes;vm_uri=\"").append(vm).append("\"") else append(";mwi=no")
            append(";regint=").append(REGISTRATION_INTERVAL).append(";regq=0.5;pubint=0")
            // Network help for call audio, as upstream's Account.print writes it.
            if (draft.nat != NatMode.Off) {
                append(";medianat=").append(draft.nat.param)
                append(";stunserver=\"").append(SipAddress.stunUri(draft.stunServer)).append("\"")
            }
            val name = draft.name.trim()
            if (name.isNotEmpty()) append(";extra=\"nickname=").append(name).append(";last=empty\"")
        }
        val uap = UserAgent.uaAlloc(line)
        if (uap == 0L) return SaveResult.Failed(SaveProblem.AllocationFailed)

        // Use the agent baresip itself listed. ua_alloc fires baresip's "create" event
        // synchronously, and BaresipService.uaEvent adds its own UserAgent for this uap; a second
        // UserAgent(uap) would not be the one in `uas`, so a password set on it would never reach
        // Account.saveAccounts() and the file would keep upstream's NO_AUTH_PASS placeholder
        // (401 Unauthorized after the next restart).
        val ua = UserAgent.ofUap(uap) ?: UserAgent(uap).also { it.add() }
        val acc = ua.account
        acc.nickName = draft.name.trim()
        if (draft.password.isNotEmpty() && Api.account_set_auth_pass(acc.accp, draft.password) == 0) {
            acc.authPass = Api.account_auth_pass(acc.accp)
        }
        BaresipService.aorPasswords.remove(acc.aor)
        Account.saveAccounts()
        savePlusRule(acc.aor, draft.plusRule)
        savePark(acc.aor, draft)
        logPasswordState("added", acc)
        if (acc.regint > 0) ua.reRegister()
        return SaveResult.Saved(acc.aor)
    }

    override fun updateNumber(id: String, draft: NumberDraft): SaveResult {
        val ua = agentOf(id) ?: return addNumber(draft)
        validate(draft, ownId = id)?.let { return SaveResult.Failed(it) }

        val acc = ua.account
        val old = draftOf(id)
        val addressChanged = old == null ||
            SipAddress.aorOf(draft) != SipAddress.aorOf(old) ||
            SipAddress.voicemailUri(draft) != SipAddress.voicemailUri(old)
        if (addressChanged) {
            // baresip has no setter for these, so the account is recreated (upstream does the same
            // by delete + new). Keep the old password if none was typed.
            val wasDefault = BaresipService.uas.value.firstOrNull()?.account?.aor == id
            val password = draft.password.ifEmpty { acc.authPass.takeIf { it != com.tutpro.baresip.NO_AUTH_PASS } ?: "" }
            deleteNumber(id)
            val result = addNumber(draft.copy(password = password))
            if (wasDefault && result is SaveResult.Saved) setDefault(result.id)
            return result
        }

        var reRegister = false
        acc.nickName = draft.name.trim()
        val authUser = draft.authUser.trim().ifEmpty { SipAddress.parse(acc.aor).user }
        if (authUser != acc.authUser && Api.account_set_auth_user(acc.accp, authUser) == 0) {
            acc.authUser = Api.account_auth_user(acc.accp)
            reRegister = true
        }
        if (draft.password.isNotEmpty() && draft.password != acc.authPass &&
            Api.account_set_auth_pass(acc.accp, draft.password) == 0
        ) {
            acc.authPass = Api.account_auth_pass(acc.accp)
            BaresipService.aorPasswords.remove(acc.aor)
            reRegister = true
        }
        applyNat(acc, draft)
        Account.saveAccounts()
        savePlusRule(acc.aor, draft.plusRule)
        savePark(acc.aor, draft)
        logPasswordState("updated", acc)
        if (reRegister && acc.regint > 0) ua.reRegister()
        return SaveResult.Saved(acc.aor)
    }

    override fun deleteNumber(id: String) {
        val ua = agentOf(id) ?: return
        // As upstream's Accounts screen deletes an account.
        CallHistory.clear(id)
        Message.clearMessagesOfAor(id)
        Blocked.clear(id)
        BlockRule.clear(id)
        ua.remove()
        Api.ua_destroy(ua.uap)
        Account.saveAccounts()
        Prefs.setPlusRule(id, null, null)
        Prefs.setParkNumber(id, null)
        Prefs.setBlockMode(id, null)
    }

    /** Network help, set through upstream's own account functions (as its account screen does). */
    private fun applyNat(acc: Account, draft: NumberDraft) {
        if (draft.nat.param != acc.mediaNat && Api.account_set_medianat(acc.accp, draft.nat.param) == 0) {
            acc.mediaNat = Api.account_medianat(acc.accp)
        }
        val stun = if (draft.nat == NatMode.Off) "" else SipAddress.stunUri(draft.stunServer).orEmpty()
        if (stun.isNotEmpty() && stun != acc.stunServer && Api.account_set_stun_uri(acc.accp, stun) == 0) {
            acc.stunServer = Api.account_stun_uri(acc.accp)
        }
    }

    // "Numbers starting with +", kept in BusyCall's own Prefs per number (no upstream change).
    private fun plusRuleOf(aor: String): PlusRule {
        val (key, prefix) = Prefs.plusRule(aor)
        return PlusRule.of(key, prefix)
    }

    private fun savePlusRule(aor: String, rule: PlusRule) {
        Prefs.setPlusRule(aor, rule.key(), (rule as? PlusRule.ReplaceWith)?.prefix)
    }

    private fun savePark(aor: String, draft: NumberDraft) {
        Prefs.setParkNumber(aor, draft.parkNumber.trim())
        setBlockMode(aor, draft.blockMode)
    }

    override fun setDefault(id: String) {
        val ua = agentOf(id) ?: return
        Prefs.setSimDefault(false)
        ua.makeDefault()
        Account.saveAccounts()
    }

    override fun simIsDefault(): Boolean = Prefs.simDefault()

    override fun setSimDefault() = Prefs.setSimDefault(true)

    override fun retry(id: String) {
        agentOf(id)?.reRegister()
    }

    // ---- Calls ----

    // Phone (SIM) calls stay with the phone's own dialer (PLAN §5.2), so they're left out.
    // SIM calls are shown only while BusyCall is the phone's dialer (upstream's Mobile account).
    override fun calls(): List<CallUi> = Call.calls().filter { !it.ua.account.isMobile || sim() != null }.map { c ->
        val acc = c.ua.account
        val parts = SipAddress.parse(acc.luri.ifEmpty { acc.aor })
        val label = acc.nickName.ifEmpty { parts.user }
        CallUi(
            id = c.callp,
            peerName = voicemailName(c.peerUri) ?: PeerName.of(c.peerUri, contactIndex()) ?: Utils.friendlyUri(c.peerUri, acc),
            peerUri = c.peerUri,
            numberLabel = when {
                acc.isMobile -> simLabel()
                label == parts.user -> parts.user
                else -> "$label · ${parts.user}"
            },
            isSim = acc.isMobile,
            incoming = c.dir == "in",
            state = stateOf(c),
            durationSec = when {
                c.status.value != "connected" -> 0
                // Upstream's SIM calls report 0; count from when it was answered.
                acc.isMobile -> c.startTime?.let { ((System.currentTimeMillis() - it.timeInMillis) / 1000).toInt() } ?: 0
                else -> c.duration()
            },
            numberId = acc.aor,
            place = placeOf(c.peerUri),
        )
    }

    // ---- Where a number is from (assets generated by tools/area-codes) ----

    @Volatile
    private var places: NumberPlaces? = null

    /** Loads the area-code tables once (a few KB). */
    fun loadPlaces(ctx: Context) {
        if (places != null) return
        places = try {
            val assets = ctx.applicationContext.assets
            NumberPlaces.parse(
                assets.open("bc_area_codes.csv").bufferedReader().use { it.readText() },
                assets.open("bc_regions.csv").bufferedReader().use { it.readText() },
            )
        } catch (e: Exception) {
            Log.e(TAG, "Area codes failed to load: ${e.javaClass.simpleName}")
            NumberPlaces.EMPTY
        }
    }

    override fun contactUri(ctx: Context, peerUri: String): String? {
        if (!hasContactsPermission(ctx)) return null
        val number = PeerName.phoneNumber(peerUri) ?: return null
        val lookup = Uri.withAppendedPath(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return try {
            ctx.contentResolver.query(
                lookup,
                arrayOf(android.provider.ContactsContract.PhoneLookup._ID, android.provider.ContactsContract.PhoneLookup.LOOKUP_KEY),
                null, null, null,
            )?.use { c ->
                if (!c.moveToFirst()) null
                else android.provider.ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1))?.toString()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Contact lookup failed: ${e.javaClass.simpleName}")
            null
        }
    }

    override fun placeOf(peerUri: String): Place? {
        if (places == null) BaresipService.instance?.let { loadPlaces(it) }
        return places?.of(peerUri)
    }

    /** Upstream's Call.status strings, as BusyCall states. */
    private fun stateOf(c: Call): CallState = when {
        c.terminated.value || c.status.value == "closed" -> CallState.Ended
        c.status.value == "incoming" -> CallState.Ringing
        c.status.value == "outgoing" -> CallState.Dialing
        c.status.value == "answered" -> CallState.Connecting
        c.onhold -> CallState.OnHold
        else -> CallState.Connected // "connected", "transferring"
    }

    /**
     * What [dial] becomes as a SIP address on number [ua]: the + rule, upstream's own
     * number-to-address rules (MainScreen.makeCall), and the number's own port and transport.
     * Null if it isn't callable.
     */
    private fun addressFor(ua: UserAgent, dial: String): String? {
        // Numbers starting with + as this number's phone system wants them (PlusRule).
        val text = plusRuleOf(ua.account.aor).apply(dial.trim())
        val peerUri = if (Utils.isTelNumber(text)) "tel:$text" else text
        val built = if (Utils.isTelUri(peerUri)) Utils.telToSip(peerUri, ua.account) else Utils.uriComplete(peerUri, ua.account.aor)
        // Same port and transport as the number signs in with (SipAddress.withAccountRoute).
        val uri = SipAddress.withAccountRoute(built, ua.account.luri.ifEmpty { ua.account.aor })
        return uri.takeIf { Utils.checkUri(it) }
    }

    override fun placeCall(activity: Activity, fromId: String?, dial: String, holdCallId: Long?): PlaceResult {
        if (!isRunning()) return PlaceResult.Failed(PlaceProblem.ServiceNotRunning)
        if (!mdmAllows(activity, dial)) return PlaceResult.Failed(PlaceProblem.NotAllowed)
        if (fromId != null && fromId == sim()?.id) return placeSimCall(activity, dial)
        // Last guard: an emergency number goes out on a SIP number only with no cell service.
        if (isEmergencyNumber(activity, dial) && !Emergency.allowsVoip(cellState(activity), numbers())) {
            return PlaceResult.Failed(PlaceProblem.Emergency)
        }
        // A second call goes out on the same number as the held one.
        val held = holdCallId?.let { Call.ofCallp(it) }
        val ua = held?.ua ?: (fromId?.let { agentOf(it) } ?: sipAgents().firstOrNull())
            ?: return PlaceResult.Failed(PlaceProblem.NoNumber)
        val uri = addressFor(ua, dial) ?: return PlaceResult.Failed(PlaceProblem.InvalidAddress)
        // A phone (SIM) call is in progress and none of ours: upstream refuses too.
        if (Utils.isAudioMode(activity, AudioManager.MODE_IN_CALL) && Call.calls().none { it.ua.uap == ua.uap }) {
            return PlaceResult.Failed(PlaceProblem.PhoneBusy)
        }
        val extras = Bundle()
        extras.putParcelable(
            TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE,
            BaresipService.getPhoneAccountHandle(activity, BaresipService.SIP_ACCOUNT_ID),
        )
        val callExtras = Bundle()
        callExtras.putBoolean("conferenceCall", false)
        callExtras.putLong("uap", ua.uap)
        // Upstream links the new call to the held one (runCall's onHoldCallp), for connectCalls.
        if (held != null) callExtras.putLong("onHoldCallp", held.callp)
        extras.putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, callExtras)
        return try {
            val tm = activity.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            tm.placeCall(Uri.parse(uri), extras)
            PlaceResult.Placed
        } catch (e: SecurityException) {
            Log.e(TAG, "placeCall failed: ${e.javaClass.simpleName}")
            PlaceResult.Failed(PlaceProblem.Failed)
        }
    }

    /** Upstream's service commands for calls (they also stop ringing and update notifications). */
    private fun serviceCommand(ctx: Context, action: String, callId: Long) {
        val call = Call.ofCallp(callId) ?: return
        val intent = Intent(ctx, BaresipService::class.java)
        intent.action = action
        intent.putExtra("uap", call.ua.uap)
        intent.putExtra("callp", callId)
        try {
            if (isRunning()) ctx.startService(intent) else ContextCompat.startForegroundService(ctx, intent)
        } catch (e: Exception) {
            Log.e(TAG, "$action failed: ${e.javaClass.simpleName}")
        }
    }

    override fun answer(ctx: Context, callId: Long) = serviceCommand(ctx, "Call Answer", callId)
    override fun decline(ctx: Context, callId: Long) = serviceCommand(ctx, "Call Reject", callId)
    override fun hangup(ctx: Context, callId: Long) = serviceCommand(ctx, "Call Hangup", callId)

    /** Ringing SIM calls are upstream's `Call.ExternalCall`, wrapping Android's Telecom call. */
    private fun ringingSimCall(callId: Long): android.telecom.Call? {
        val call = Call.ofCallp(callId) as? Call.ExternalCall ?: return null
        val telecom = call.telecomCall
        if (telecom.state != android.telecom.Call.STATE_RINGING) return null
        return telecom.takeIf { it.details.can(android.telecom.Call.Details.CAPABILITY_RESPOND_VIA_TEXT) }
    }

    override fun declineTexts(callId: Long): List<String>? =
        ringingSimCall(callId)?.let { it.cannedTextResponses ?: emptyList() }

    override fun declineWithText(ctx: Context, callId: Long, message: String) {
        val telecom = ringingSimCall(callId)
        if (telecom == null) {
            decline(ctx, callId)
            return
        }
        // Android's Telecom declines it and sends the text from the SIM (its respond-via-SMS).
        telecom.reject(true, message)
        // Then upstream's own decline: stops ringing, clears its notification, logs it rejected.
        decline(ctx, callId)
    }

    override fun setKeptAlive(alive: Boolean) {
        if (BaresipService.hideStatusNotification == alive) return
        BaresipService.hideStatusNotification = alive
        BaresipService.instance?.updateStatusNotification()
    }

    /**
     * A SIM call while BusyCall is the phone's dialer: Android places it on the SIM (no SIP
     * account handle), and upstream's InCallService then hands it to its Mobile account, so it
     * shows on BusyCall's call screens. Numbers are dialed as typed (no + rule).
     */
    private fun placeSimCall(activity: Activity, dial: String): PlaceResult {
        // Calling voicemail back: Android dials the SIM's voicemail number itself.
        if (PeerName.isVoicemail(dial)) {
            return try {
                val tm = activity.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                tm.placeCall(Uri.fromParts("voicemail", "", null), VoiceSim.callExtras(activity, "voicemail"))
                PlaceResult.Placed
            } catch (e: SecurityException) {
                Log.e(TAG, "Voicemail placeCall failed: ${e.javaClass.simpleName}")
                PlaceResult.Failed(PlaceProblem.Failed)
            }
        }
        val number = dial.trim().removePrefix("tel:").substringBefore('@').removePrefix("sip:")
        if (!Utils.isTelNumber(number)) return PlaceResult.Failed(PlaceProblem.InvalidAddress)
        return try {
            val tm = activity.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            tm.placeCall(Uri.fromParts("tel", number, null), VoiceSim.callExtras(activity, "tel"))
            PlaceResult.Placed
        } catch (e: SecurityException) {
            Log.e(TAG, "SIM placeCall failed: ${e.javaClass.simpleName}")
            PlaceResult.Failed(PlaceProblem.Failed)
        }
    }

    // ---- Emergency numbers ----

    // ---- MDM call list (SimFone, MdmPolicy) ----

    @Volatile
    private var mdm: MdmPolicy? = null
    private var mdmWatched = false

    override fun mdmAllows(ctx: Context, address: String): Boolean {
        val policy = mdmPolicy(ctx)
        if (!policy.active || PeerName.isVoicemail(address)) return true
        val number = PeerName.userPart(address)
        if (number.isNotEmpty() && isEmergencyNumber(ctx, number)) return true
        return policy.allows(address)
    }

    /** BusyCall's managed configuration, read once and again whenever the MDM changes it. */
    private fun mdmPolicy(ctx: Context): MdmPolicy {
        mdm?.let { return it }
        val app = ctx.applicationContext
        synchronized(this) {
            mdm?.let { return it }
            if (!mdmWatched) {
                mdmWatched = true
                ContextCompat.registerReceiver(
                    app,
                    object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) { mdm = null }
                    },
                    IntentFilter(Intent.ACTION_APPLICATION_RESTRICTIONS_CHANGED),
                    ContextCompat.RECEIVER_EXPORTED, // a platform broadcast (guide §5)
                )
            }
            val bundle = try {
                (app.getSystemService(Context.RESTRICTIONS_SERVICE) as RestrictionsManager).applicationRestrictions
            } catch (e: Exception) {
                Bundle()
            }
            // Headwind stores "104" as an Int and "[a,b]" as a String array: read any of them as text.
            fun text(key: String): String? = when (val v = bundle.get(key)) {
                null -> null
                is Array<*> -> v.joinToString(",")
                else -> v.toString()
            }
            val policy = MdmPolicy.from(
                text(MdmPolicy.KEY_MODE), text(MdmPolicy.KEY_ALLOWED), text(MdmPolicy.KEY_BLOCKED),
            )
            // Never the numbers themselves (AGENTS §10).
            Log.d(TAG, "MDM call list: ${policy.mode}, ${policy.allowed.size} allowed, ${policy.blocked.size} blocked")
            mdm = policy
            return policy
        }
    }

    override fun isEmergencyNumber(ctx: Context, dial: String): Boolean =
        Emergency.isEmergency(dial) { number ->
            if (Build.VERSION.SDK_INT >= 29) {
                (ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).isEmergencyNumber(number)
            } else {
                @Suppress("DEPRECATION") PhoneNumberUtils.isEmergencyNumber(number)
            }
        }

    @Volatile
    private var serviceState: Int? = null
    private var cellListener: PhoneStateListener? = null

    /** Starts listening to the cell connection (no permission needed for this). Main thread only. */
    private fun watchCell(ctx: Context) {
        if (cellListener != null) return
        val tm = ctx.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        val listener = object : PhoneStateListener() {
            override fun onServiceStateChanged(state: ServiceState?) {
                serviceState = state?.state
            }
        }
        try {
            tm.listen(listener, PhoneStateListener.LISTEN_SERVICE_STATE)
            cellListener = listener
        } catch (e: Exception) {
            Log.e(TAG, "Cell listener failed: ${e.javaClass.simpleName}")
        }
    }

    override fun cellState(ctx: Context): CellState {
        if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return CellState.NoRadio
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) watchCell(ctx)
        val airplane = Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        if (airplane) return CellState.RadioOff
        return when (serviceState) {
            ServiceState.STATE_IN_SERVICE -> CellState.InService
            ServiceState.STATE_EMERGENCY_ONLY -> CellState.EmergencyOnly
            ServiceState.STATE_POWER_OFF -> CellState.RadioOff
            ServiceState.STATE_OUT_OF_SERVICE -> CellState.NoService
            else -> CellState.Unknown
        }
    }

    // Only as the default phone app, which holds CALL_PHONE; a SecurityException is caught below.
    @SuppressLint("MissingPermission")
    override fun placeEmergencyCall(activity: Activity, dial: String): Boolean {
        if (!isDefaultPhoneApp(activity)) return false
        val number = Emergency.digitsOf(dial)
        return try {
            val tm = activity.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            tm.placeCall(Uri.fromParts("tel", number, null), Bundle())
            true
        } catch (e: Exception) {
            Log.e(TAG, "Emergency placeCall failed: ${e.javaClass.simpleName}")
            false
        }
    }

    // ---- BusyCall as the phone's dialer ----

    /** READ_PHONE_NUMBERS exists from Android 8; below that READ_PHONE_STATE covers it. */
    private val phonePermissions: Array<String>
        get() = listOfNotNull(
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_NUMBERS.takeIf { Build.VERSION.SDK_INT >= 26 },
        ).toTypedArray()

    override fun voipAvailable(): Boolean = BaresipService.voip

    override fun isDefaultPhoneApp(ctx: Context): Boolean =
        (ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).defaultDialerPackage == ctx.packageName

    override fun askToBeDefaultPhoneApp(activity: Activity) {
        val intent = if (Build.VERSION.SDK_INT >= 29) {
            val rm = activity.getSystemService(android.app.role.RoleManager::class.java)
            rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_DIALER)
        } else {
            Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, activity.packageName)
        }
        try {
            activity.startActivityForResult(intent, Bridge.DIALER_REQUEST)
        } catch (e: Exception) {
            Log.e(TAG, "Default dialer request failed: ${e.javaClass.simpleName}")
        }
    }

    override fun startSimCalls(activity: Activity): Boolean {
        val missing = phonePermissions.filter { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            activity.requestPermissions(missing.toTypedArray(), Bridge.PHONE_REQUEST)
            return false
        }
        // As upstream's own "Default Phone App" setting does once the role is granted.
        BaresipService.instance?.addMobileUserAgent()
        return true
    }

    override fun sim(): SimUi? {
        val mobile = BaresipService.uas.value.firstOrNull { it.account.isMobile } ?: return null
        return SimUi(id = mobile.account.aor, ready = mobile.status in BaresipService.circleGreen.values)
    }

    /** "Voicemail" for the phone's voicemail call (`voicemail:`), which otherwise shows as "voicemail:". */
    private fun voicemailName(peerUri: String): String? =
        if (PeerName.isVoicemail(peerUri)) BaresipService.instance?.getString(com.tutpro.baresip.R.string.bc_voicemail) ?: "Voicemail" else null

    /** Upstream's Phone (SIM) account, also while it's gone (SIM not ready yet after a reboot). */
    private fun isSimAor(aor: String): Boolean = Utils.uriMatch(aor, "sip:mobile@pstn")

    /** "Phone (SIM)", from BusyCall's strings. */
    private fun simLabel(): String =
        BaresipService.instance?.getString(com.tutpro.baresip.R.string.bc_sim_title) ?: "Phone (SIM)"

    override fun transfer(callId: Long, dial: String): Boolean {
        val call = Call.ofCallp(callId) ?: return false
        // Never hand someone else's call to an emergency number.
        BaresipService.instance?.let { if (isEmergencyNumber(it, dial)) return false }
        val uri = addressFor(call.ua, dial) ?: return false
        // Upstream's blind transfer: holds the call, then REFERs it (Call.transfer).
        return call.transfer(uri)
    }

    override fun connectCalls(callIdA: Long, callIdB: Long): ConnectResult {
        // Exactly as upstream's own attended transfer (MainScreen, the transfer button): the call
        // placed second carries the link (onHoldCall); check Replaces, hold it, then
        // executeTransfer REFERs the held call to it with Replaces, which joins the two.
        val calls = listOfNotNull(Call.ofCallp(callIdA), Call.ofCallp(callIdB))
        val second = calls.firstOrNull { it.onHoldCall != null && it.onHoldCall in calls }
            ?: return ConnectResult.Failed
        return try {
            if (!Api.call_supported(second.callp, Api.REPLACES)) return ConnectResult.NoReplaces
            second.hold()
            if (second.executeTransfer()) ConnectResult.Connected else ConnectResult.Failed
        } catch (e: Exception) {
            Log.e(TAG, "connectCalls failed: ${e.javaClass.simpleName}")
            ConnectResult.Failed
        }
    }

    override fun blockMode(numberId: String): BlockMode = BlockMode.of(Prefs.blockMode(numberId))

    override fun screenSimCall(handle: String, callerName: String): Boolean {
        val mobile = BaresipService.uas.value.firstOrNull { it.account.isMobile } ?: return false
        // The same form upstream's handleExternalCall uses for the caller's address.
        val peerUri = if (handle.isEmpty()) CallFilter.HIDDEN_URI else Utils.uriUnescape(handle)
        if (!filterCall(mobile.account.aor, peerUri, callerName)) return false
        // Android rejects it now, so upstream never sees it: log it as upstream does.
        if (mobile.account.callHistory) {
            Blocked(aor = mobile.account.aor, peerUri = peerUri, request = "invite", timeStamp = System.currentTimeMillis()).add()
        }
        return true
    }

    override fun silent(numberId: String): Boolean = Prefs.silent(numberId)
    override fun setSilent(numberId: String, on: Boolean) = Prefs.setSilent(numberId, on)
    override fun businessHours(numberId: String): BusinessHours = BusinessHours.decode(Prefs.hours(numberId))
    override fun setBusinessHours(numberId: String, hours: BusinessHours) = Prefs.setHours(numberId, hours.encode())
    override fun ringsSilently(numberId: String): Boolean =
        RingRule.silent(silent(numberId), businessHours(numberId), java.time.LocalDateTime.now())

    override fun setBlockMode(numberId: String, mode: BlockMode) {
        Prefs.setBlockMode(numberId, if (mode == BlockMode.Off) null else mode.key)
        BaresipService.instance?.let { SpamListJob.sync(it) }
    }

    override fun blockedCalls(limit: Int): List<BlockedUi> {
        val list = synchronized(BaresipService.blocked) { BaresipService.blocked.filter { it.request == "invite" } }
        return list.sortedByDescending { it.timeStamp }.take(limit).map { b ->
            val ua = UserAgent.ofAor(b.aor)
            BlockedUi(
                numberId = b.aor,
                numberLabel = if (ua?.account?.isMobile == true || isSimAor(b.aor)) simLabel()
                    else ua?.account?.nickName?.ifEmpty { null } ?: SipAddress.parse(b.aor).user,
                peerUri = b.peerUri,
                peerName = PeerName.of(b.peerUri, contactIndex())
                    ?: if (ua != null) Utils.friendlyUri(b.peerUri, ua.account) else Utils.uriUserPart(b.peerUri),
                timeMillis = b.timeStamp,
                reason = BlockReason.of(Prefs.blockReason(CallFilter.keyOf(b.peerUri))),
                place = placeOf(b.peerUri),
                inContacts = PeerName.phoneNumber(b.peerUri)?.let { PeerName.matchKey(it) in contactIndex() } ?: false,
            )
        }
    }

    override fun allowCaller(peerUri: String) {
        val key = CallFilter.keyOf(peerUri)
        Prefs.setCaller(Prefs.LIST_BLOCKED, key, false)
        Prefs.setCaller(Prefs.LIST_ALLOWED, key, true)
    }

    override fun blockCaller(peerUri: String) {
        val key = CallFilter.keyOf(peerUri)
        Prefs.setCaller(Prefs.LIST_ALLOWED, key, false)
        Prefs.setCaller(Prefs.LIST_BLOCKED, key, true)
    }

    override fun deleteBlocked(item: BlockedUi) {
        synchronized(BaresipService.blocked) {
            BaresipService.blocked.removeAll { it.aor == item.numberId && it.peerUri == item.peerUri && it.timeStamp == item.timeMillis }
        }
        Blocked.save()
    }

    override fun parkNumber(numberId: String): String = Prefs.parkNumber(numberId) ?: DEFAULT_PARK_NUMBER

    override fun sendDigit(callId: Long, digit: Char) {
        Call.ofCallp(callId)?.sendDigit(digit)
    }

    override fun isMuted(): Boolean = BaresipService.isMicMuted
    override fun setMuted(muted: Boolean) = BaresipService.setMicMute(muted)
    override fun isSpeakerOn(): Boolean = BaresipService.speakerPhone
    override fun toggleSpeaker() {
        BaresipService.instance?.toggleSpeakerphone()
    }

    override fun hold(callId: Long) {
        Call.ofCallp(callId)?.hold()
    }

    override fun resume(callId: Long) {
        Call.ofCallp(callId)?.resume()
    }

    /** Sound and vibration both (upstream's "Ringer Silence", UPSTREAM.md); the call keeps ringing on screen. */
    override fun silenceRinger() {
        BaresipService.rt?.stop()
        val ctx = BaresipService.instance ?: return
        try {
            ctx.startService(Intent(ctx, BaresipService::class.java).setAction("Ringer Silence"))
        } catch (e: Exception) {
            Log.e(TAG, "Ringer Silence failed: ${e.javaClass.simpleName}")
        }
    }

    // ---- Contacts and call log ----

    // Contact names by phone-number digits (PeerName), rebuilt when upstream replaces its list.
    @Volatile private var indexedContacts: Any? = null
    @Volatile private var contactIndexCache: Map<String, String> = emptyMap()

    @Synchronized // Home reads the log on a background thread too
    private fun contactIndex(): Map<String, String> {
        val current = BaresipService.contacts
        if (current !== indexedContacts) {
            contactIndexCache = PeerName.index(contacts())
            indexedContacts = current
        }
        return contactIndexCache
    }

    private val contactsPermissions = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)

    override fun contactsOn(): Boolean = BaresipService.contactsMode != "baresip"

    override fun hasContactsPermission(ctx: Context): Boolean = Utils.checkPermissions(ctx, contactsPermissions)

    override fun turnContactsOn(activity: Activity): Boolean {
        // Upstream's Config falls back to its own list unless both are granted (Config.initialize).
        if (!Utils.checkPermissions(activity, contactsPermissions)) {
            activity.requestPermissions(contactsPermissions, Bridge.CONTACTS_REQUEST)
            return false
        }
        if (!Config.isInitialized()) return false
        if (BaresipService.contactsMode == "both") return true
        // Exactly upstream's ContactsScreen.setContactsMode("both").
        Config.replaceVariable("contacts_mode", "both")
        BaresipService.contactsMode = "both"
        Contact.restoreBaresipContacts()
        Contact.loadAndroidContacts(activity)
        Contact.contactsUpdate()
        Config.save()
        val intent = Intent(activity, BaresipService::class.java)
        intent.action = "Start Content Observer"
        try {
            if (isRunning()) activity.startService(intent) else ContextCompat.startForegroundService(activity, intent)
        } catch (e: Exception) {
            Log.e(TAG, "Content observer start failed: ${e.javaClass.simpleName}")
        }
        return true
    }

    override fun contacts(): List<ContactUi> = BaresipService.contacts.toList().map { c ->
        ContactUi(
            name = c.name(),
            numbers = c.uris().map { u ->
                ContactNumberUi(label = u.label, uri = u.uri, display = u.uri.substringAfter(":"))
            },
        )
    }

    override fun deleteRecent(recent: RecentUi) {
        val entry = synchronized(BaresipService.callHistory) {
            BaresipService.callHistory.firstOrNull {
                it.aor == recent.numberId && it.peerUri == recent.peerUri &&
                    it.stopTime.timeInMillis == recent.stopMillis && it.startTime?.timeInMillis == recent.startMillis
            }
        } ?: return
        CallHistory.remove(entry.startTime, entry.stopTime)
    }

    override fun clearMissedCalls(ctx: Context) {
        if (isRunning()) BaresipService.uas.value.forEach { it.account.missedCalls = false }
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager)
            .cancel(com.tutpro.baresip.CALL_MISSED_NOTIFICATION_ID)
        // Android's own missed-call notification for SIM calls (only works while BusyCall is the
        // phone's dialer; otherwise it logs and does nothing).
        Utils.cancelMissedCallsNotification(ctx)
    }

    override fun acceptTransfer(activity: Activity, callId: Long, target: String): PlaceResult {
        if (!mdmAllows(activity, target)) return PlaceResult.Failed(PlaceProblem.NotAllowed)
        val call = Call.ofCallp(callId)
        val fromId = call?.ua?.account?.aor
        if (call != null) call.hangup(487, "Request Terminated")
        return placeCall(activity, fromId, target)
    }
}
