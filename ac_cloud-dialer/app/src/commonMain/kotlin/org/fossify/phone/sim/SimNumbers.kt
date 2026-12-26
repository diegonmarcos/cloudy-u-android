package org.fossify.phone.sim

/**
 * #2102 the line number of one SIM, per SIM, in the order Android gives it: SubscriptionManager.getPhoneNumber(subId) on API 33+ with
 * READ_PHONE_NUMBERS, then TelephonyManager.getLine1Number (READ_PHONE_NUMBERS or READ_PHONE_STATE), then the SubscriptionInfo number.
 * Each source is a lambda so a source that is not allowed is never called. Pure: JVM-tested (SimNumbersTest).
 */
object SimNumbers {
    const val API_GET_PHONE_NUMBER = 33

    fun resolve(
        sdk: Int, hasNumbers: Boolean, hasState: Boolean,
        viaManager: () -> String?, viaLine1: () -> String?, viaInfo: () -> String?,
    ): String? {
        val chain = buildList<() -> String?> {
            if (sdk >= API_GET_PHONE_NUMBER && hasNumbers) add(viaManager)
            if (hasNumbers || hasState) add(viaLine1)
            add(viaInfo)
        }
        for (src in chain) {
            val v = runCatching { src() }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() && SimVCard.number(it).isNotEmpty() }
            if (v != null) return v
        }
        return null
    }
}

/** #2102 which Perms row an "n/a (needs ...)" line belongs to: the catalogue id of the permission it names, else null (no permission can fix it). */
object SimPermsLink {
    fun target(value: String): String? {
        if (!value.startsWith("n/a")) return null
        val v = value.lowercase()
        return when {
            "phone numbers" in v -> "phone_numbers"
            "location" in v -> "fine_location"
            "phone state" in v -> "phone_state"
            else -> null
        }
    }
}
