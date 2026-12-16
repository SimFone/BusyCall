package com.busycall.app.bridge

/**
 * Which numbers the phone's MDM lets BusyCall call and be called by (owner, 2026-12-16).
 *
 * Only for **SimFone MDM** (UncleAndy123/simfone-mdm). It runs on a Headwind server, which sends
 * each app's "Application settings" to that app as managed configuration
 * (`DevicePolicyManager.setApplicationRestrictions`). BusyCall reads its own with
 * `RestrictionsManager`. The keys copy SimFone's SMS filter (`sms_filter_mode` …) for calls:
 *
 * | key | value |
 * |---|---|
 * | `call_filter_mode` | `off` (default) · `whitelist` · `blocklist`; anything else = off |
 * | `call_allowed_numbers` | CSV; `*` = everyone (whitelist mode) |
 * | `call_blocked_numbers` | CSV (blocklist mode) |
 *
 * Numbers match as SimFone matches them: digits only, North American numbers without the
 * leading 1 ([PeerName.matchKey]). Emergency numbers are always allowed; the bridge checks those
 * before asking. Pure and unit-tested. Never log the lists or the numbers checked.
 */
data class MdmPolicy(
    val mode: Mode = Mode.Off,
    val allowAll: Boolean = false,
    val allowed: Set<String> = emptySet(),
    val blocked: Set<String> = emptySet(),
) {
    enum class Mode { Off, Whitelist, Blocklist }

    /** Whether the policy limits calls at all. */
    val active: Boolean get() = mode != Mode.Off

    /**
     * Whether a call to or from [address] is allowed: a typed number, `tel:…` or `sip:user@host`.
     * A caller with no number (hidden) passes only with whitelist `*` or in blocklist mode.
     */
    fun allows(address: String): Boolean {
        val key = keyOf(address)
        return when (mode) {
            Mode.Off -> true
            Mode.Whitelist -> allowAll || (key.isNotEmpty() && key in allowed)
            Mode.Blocklist -> key.isEmpty() || key !in blocked
        }
    }

    companion object {
        const val KEY_MODE = "call_filter_mode"
        const val KEY_ALLOWED = "call_allowed_numbers"
        const val KEY_BLOCKED = "call_blocked_numbers"

        /** The policy from the three managed-configuration values (null = not set). */
        fun from(mode: String?, allowedCsv: String?, blockedCsv: String?): MdmPolicy {
            val m = when (mode?.trim()?.lowercase()) {
                "whitelist" -> Mode.Whitelist
                "blocklist" -> Mode.Blocklist
                else -> return MdmPolicy()
            }
            val allowedEntries = entries(allowedCsv)
            return MdmPolicy(
                mode = m,
                allowAll = "*" in allowedEntries,
                allowed = allowedEntries.filter { it != "*" }.map(PeerName::matchKey).filter(String::isNotEmpty).toSet(),
                blocked = entries(blockedCsv).map(PeerName::matchKey).filter(String::isNotEmpty).toSet(),
            )
        }

        /** Digits of the number in [address], North American numbers without the 1; "" for none. */
        fun keyOf(address: String): String {
            val user = PeerName.userPart(address.trim().removePrefix("tel:"))
            return PeerName.matchKey(user)
        }

        private fun entries(csv: String?): List<String> =
            csv?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
    }
}
