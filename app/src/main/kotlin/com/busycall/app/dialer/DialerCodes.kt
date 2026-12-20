package com.busycall.app.dialer

/**
 * What a typed string means besides a number to call. The phone's own dialer runs these; a
 * replacement dialer has to, or the owner loses them (Sonim XP3800: `*#*#2387#*#*` is the only
 * way to developer options). Pure logic, so it is unit-tested.
 */
sealed class DialerCode {
    /** `*#*#<digits>#*#*`: an app on the phone listens for it (SecretCodes). Runs as it is typed. */
    data class Secret(val digits: String) : DialerCode()
    /** `*#06#`: show this phone's IMEI. */
    object DeviceId : DialerCode()
    /** `*#07#`: Android's regulatory information screen. */
    object Regulatory : DialerCode()
    /** A network code (`*123#`, `##002#`, `**04*…#`): the SIM and the network answer it. */
    data class Mmi(val code: String) : DialerCode()
    /**
     * Starts with `*` or `#` but is none of the above, so it is the phone maker's own dialer code
     * (Sonim: `*#0000#`, `*#92351#`, `*#276738#*`). BusyCall hands it to the phone's own dialer.
     */
    data class Vendor(val code: String) : DialerCode()
}

object DialerCodes {

    private val SECRET = Regex("""\*#\*#(\d+)#\*#\*""")

    /** Null when [text] is an ordinary number to call. */
    fun classify(text: String): DialerCode? {
        val t = text.trim()
        if (t.isEmpty()) return null
        SECRET.matchEntire(t)?.let { return DialerCode.Secret(it.groupValues[1]) }
        if (t == "*#06#") return DialerCode.DeviceId
        if (t == "*#07#") return DialerCode.Regulatory
        if (!t.startsWith("*") && !t.startsWith("#")) return null
        // A network code ends with #; anything else starting with * or # is the maker's own.
        if (t.endsWith("#") && t.length > 2) return DialerCode.Mmi(t)
        if (t.endsWith("*") && t.length > 2) return DialerCode.Vendor(t)
        return null
    }

    /** True for a code to run as soon as it is typed, without CALL (the phone's own dialers do). */
    fun runsWhileTyping(code: DialerCode?): Boolean = code is DialerCode.Secret
}
