package app.sterna.core.data.mail

/**
 * #2064 step 2: when a stored JMAP session ([app.sterna.core.data.db.JmapSessionEntity]) may stand in for the four
 * start-up round trips (session, linked accounts, identities, mailboxes).
 *
 * - Fetched from the same session URL the account uses now (a different route, mesh or public, refetches).
 * - Younger than [MAX_AGE_MS]: identities and linked accounts are refreshed by the network path at most that often.
 * - The account has its folder tree stored (the role map comes from it).
 * - No 401 was seen in this process ([blocked]): a refused token must reach the session fetch, whose 401 forces the
 *   token refresh, exactly as before.
 */
object SessionReuse {
    const val MAX_AGE_MS: Long = 24L * 60 * 60 * 1000

    enum class Verdict { REUSE, NO_ROW, OTHER_ROUTE, TOO_OLD, NO_FOLDERS, BLOCKED }

    fun verdict(
        storedSessionUrl: String?,
        storedFetchedAt: Long,
        currentSessionUrl: String,
        nowMs: Long,
        storedFolderCount: Int,
        blocked: Boolean,
    ): Verdict = when {
        blocked -> Verdict.BLOCKED
        storedSessionUrl == null -> Verdict.NO_ROW
        storedSessionUrl != currentSessionUrl -> Verdict.OTHER_ROUTE
        nowMs - storedFetchedAt !in 0 until MAX_AGE_MS -> Verdict.TOO_OLD
        storedFolderCount <= 0 -> Verdict.NO_FOLDERS
        else -> Verdict.REUSE
    }
}
