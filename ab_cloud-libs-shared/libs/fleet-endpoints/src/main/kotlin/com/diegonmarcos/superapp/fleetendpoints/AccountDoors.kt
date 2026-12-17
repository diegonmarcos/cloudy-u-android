package com.diegonmarcos.superapp.fleetendpoints

/**
 * #2159 THE ACCOUNT DOORS MOVE FROM CLOUD ACCOUNT TO THE SUPERAPP. Every door another app uses (the `accountdata` provider with its
 * methods, the autofill provider, Cloud Mail's MAIL_OAUTH_CODE activity, the OPEN target) is served under a NEW name by the SuperApp, with
 * the same contract, the same signature permission and the same grant checks. An APK cannot declare an authority another installed app owns
 * (INSTALL_FAILED_CONFLICTING_PROVIDER), so the new names are different strings; the old ones stay served by Cloud Account for as long as it
 * is installed. A client asks the NEW door first and the OLD one as the fallback ([resolve]); nothing else about a call changes.
 */
object AccountDoors {
    const val OLD_PACKAGE = "com.diegonmarcos.cloudaccount"
    const val NEW_PACKAGE = "com.diegonmarcos.superapp"

    /** The packages that can host the doors, the one that answers first. */
    val PACKAGES: List<String> = listOf(NEW_PACKAGE, OLD_PACKAGE)

    const val NEW_AUTHORITY = "$NEW_PACKAGE.accountdata"
    const val OLD_AUTHORITY = "$OLD_PACKAGE.accountdata"
    /** The `accountdata` authorities in the order a client asks them. */
    val AUTHORITIES: List<String> = listOf(NEW_AUTHORITY, OLD_AUTHORITY)

    const val NEW_AUTOFILL_AUTHORITY = "$NEW_PACKAGE.autofill"
    const val OLD_AUTOFILL_AUTHORITY = "$OLD_PACKAGE.autofill"
    val AUTOFILL_AUTHORITIES: List<String> = listOf(NEW_AUTOFILL_AUTHORITY, OLD_AUTOFILL_AUTHORITY)

    /** Cloud Mail's browser trip of the OAuth code grant; same activity, same extras, a new action. */
    const val NEW_ACTION_MAIL_OAUTH_CODE = "$NEW_PACKAGE.MAIL_OAUTH_CODE"
    const val OLD_ACTION_MAIL_OAUTH_CODE = "$OLD_PACKAGE.MAIL_OAUTH_CODE"
    val ACTIONS_MAIL_OAUTH_CODE: List<String> = listOf(NEW_ACTION_MAIL_OAUTH_CODE, OLD_ACTION_MAIL_OAUTH_CODE)

    /** The OPEN target (the Account page): new action opens Setup > Apps > Account in the SuperApp. */
    const val NEW_ACTION_OPEN = "$NEW_PACKAGE.ACCOUNT_OPEN"
    const val OLD_ACTION_OPEN = "$OLD_PACKAGE.OPEN"
    val ACTIONS_OPEN: List<String> = listOf(NEW_ACTION_OPEN, OLD_ACTION_OPEN)

    /** The (package, action) pairs of an activity door, in the order a client asks them. */
    fun actionPairs(newAction: String, oldAction: String): List<Pair<String, String>> =
        listOf(NEW_PACKAGE to newAction, OLD_PACKAGE to oldAction)

    /**
     * New first, old as the fallback: the first answer [usable] wins (new wins when both answer). When nobody gives a usable one the first
     * answer that exists is returned (the refusal's reason survives); when nobody answers at all it is null. [ask] must never throw.
     */
    fun <T : Any> resolve(candidates: List<String>, ask: (String) -> T?, usable: (T) -> Boolean): T? {
        var first: T? = null
        for (c in candidates) {
            val r = ask(c) ?: continue
            if (usable(r)) return r
            if (first == null) first = r
        }
        return first
    }

    /** The first candidate for which [present] holds (an installed package, a resolvable action); null when none. */
    fun <T> firstPresent(candidates: List<T>, present: (T) -> Boolean): T? = candidates.firstOrNull(present)
}
