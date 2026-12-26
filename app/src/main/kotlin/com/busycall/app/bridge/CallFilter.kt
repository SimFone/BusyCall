package com.busycall.app.bridge

/** How a number blocks incoming calls (owner, 2026-11-20). Stored per number in BusyCall's Prefs. */
enum class BlockMode(val key: String) {
    Off("off"),
    /** Calls marked as spam or often reported, hidden numbers, impossible numbers, your list. */
    KnownSpam("spam"),
    /** Everything above, plus callers you don't know, unless they call again within 5 minutes. */
    NotInContacts("contacts");

    companion object {
        fun of(key: String?): BlockMode = values().firstOrNull { it.key == key } ?: Off
    }
}

/** Why a call was blocked, shown in Blocked calls. */
enum class BlockReason(val key: String) {
    Spam("spam"), Hidden("hidden"), YourList("list"), Impossible("impossible"), NotInContacts("contacts"),
    /** On the downloaded list of numbers people reported (blocking/SpamList). */
    Reported("reported"),
    /** The phone's MDM (SimFone) doesn't allow this number (MdmPolicy). */
    Mdm("mdm");

    companion object {
        fun of(key: String?): BlockReason? = values().firstOrNull { it.key == key }
    }
}

/**
 * BusyCall's call blocking decision. Pure and unit-tested; the bridge feeds it, and upstream
 * rejects and logs the call when it returns a reason (UPSTREAM.md, the callFilter hook).
 * A rejected call normally reaches voicemail (the phone system's or carrier's busy setting).
 */
object CallFilter {

    /** Another call within this long from the same number rings (unknown and reported numbers). */
    const val CALLBACK_WINDOW_MS = 5 * 60_000L

    /** …but not this soon after the first: robocallers redial at once. */
    const val CALLBACK_GAP_MS = 20_000L

    /** After an emergency call everyone rings this long: the dispatcher may call from any number. */
    const val EMERGENCY_WINDOW_MS = 2 * 3_600_000L

    /** A caller without a number, as SIP phone systems send it. */
    const val HIDDEN_URI = "sip:anonymous@anonymous.invalid"

    private val spamWords = Regex("spam|scam|fraud|telemarket|robocall", RegexOption.IGNORE_CASE)
    private val hiddenUsers = setOf("anonymous", "unknown", "restricted", "private", "unavailable")

    /** The comparison key for a caller: phone-number digits (NANP without the 1), or the SIP user. */
    fun keyOf(peerUri: String): String =
        PeerName.phoneNumber(peerUri)?.let { PeerName.matchKey(it) } ?: PeerName.userPart(peerUri).lowercase()

    /**
     * Null means the call rings. [contactKeys], [allowed] and [blocked] hold [keyOf] keys;
     * [earlierRejects] are earlier blocked attempts to this number: (peerUri, epoch millis).
     * [emergencyTime] is the last emergency call (epoch millis, 0 = never). [known] and [reported]
     * look a key up in the call log ([KnownCallers]) and the list of reported numbers.
     */
    fun decide(
        mode: BlockMode,
        peerUri: String,
        callerName: String,
        contactKeys: Set<String>,
        allowed: Set<String>,
        blocked: Set<String>,
        earlierRejects: List<Pair<String, Long>>,
        now: Long,
        emergencyTime: Long = 0L,
        known: (String) -> Boolean = { false },
        reported: (String) -> Boolean = { false },
    ): BlockReason? {
        if (mode == BlockMode.Off) return null
        // Either side of the emergency call, in case the phone's clock was corrected since.
        if (emergencyTime != 0L && kotlin.math.abs(now - emergencyTime) <= EMERGENCY_WINDOW_MS) return null
        val key = keyOf(peerUri)
        // Your own choices first: your block list, then your allowed list and contacts.
        if (key in blocked) return BlockReason.YourList
        if (key in allowed || key in contactKeys) return null

        val user = PeerName.userPart(peerUri).lowercase()
        if (user.isEmpty() || user in hiddenUsers || "anonymous" in peerUri.lowercase()) return BlockReason.Hidden
        if (known(key)) return null
        if (spamWords.containsMatchIn(callerName)) return BlockReason.Spam
        if (isImpossible(user)) return BlockReason.Impossible

        // Reports aren't checked by anyone and spammers fake real numbers, so these get a second chance.
        val reason = when {
            reported(key) -> BlockReason.Reported
            mode == BlockMode.NotInContacts -> BlockReason.NotInContacts
            else -> return null
        }
        val calledBack = earlierRejects.any { (uri, time) ->
            now - time in CALLBACK_GAP_MS..CALLBACK_WINDOW_MS && keyOf(uri) == key
        }
        return if (calledBack) null else reason
    }

    /** A digits-only caller that can't be a real number: over 15 digits, or 7+ of the same digit. */
    private fun isImpossible(user: String): Boolean {
        val digits = user.removePrefix("+")
        if (digits.isEmpty() || !digits.all { it.isDigit() }) return false
        return digits.length > 15 || (digits.length >= 7 && digits.all { it == digits[0] })
    }
}
