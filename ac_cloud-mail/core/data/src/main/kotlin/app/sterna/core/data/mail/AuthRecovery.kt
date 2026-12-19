package app.sterna.core.data.mail

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * #2203 an account whose login stopped working recovers by itself and says so ONCE.
 *
 *   1. a 401 (or a request with no credential to send) refreshes the token and retries once;
 *   2. a refresh that fails, or a retry that is refused again, re-authenticates from what is stored and retries once more;
 *   3. only then the account is NEEDS_SIGN_IN, and no request leaves for it until [AuthBackoff] allows the next attempt
 *      (30 s, doubling, at most 15 min) - the failure log showed ~20 requests per second;
 *   4. [AccountAuthStates] is the ONE account-state line the UI draws instead of an error per request.
 */

/** The account's sign-in state as the list and the reader tell it. */
enum class AccountAuthState { OK, NEEDS_SIGN_IN }

/** One account's state: [retryAtMillis] is when the next automatic attempt is allowed (0 while OK). */
data class AccountAuthStatus(val state: AccountAuthState, val failures: Int = 0, val retryAtMillis: Long = 0)

/** Raised instead of a request while an account is backing off: nothing was sent. */
class AuthBackoffException(val retryAtMillis: Long) : Exception("Sign-in failed; next automatic attempt at $retryAtMillis")

/** Per-account exponential back-off after a failed recovery, and the state the UI reads. Pure apart from the clock. */
class AuthBackoff(private val clock: () -> Long = System::currentTimeMillis) {
    private val _states = MutableStateFlow<Map<String, AccountAuthStatus>>(emptyMap())

    /** Every account that is not OK. An absent account is OK. */
    val states: StateFlow<Map<String, AccountAuthStatus>> = _states.asStateFlow()

    fun status(accountId: String): AccountAuthStatus = _states.value[accountId] ?: AccountAuthStatus(AccountAuthState.OK)

    /** The wait before attempt number [failures] + 1: [BASE_MS] doubling, never more than [MAX_MS]. */
    fun delayAfter(failures: Int): Long {
        if (failures <= 0) return 0
        val shift = (failures - 1).coerceAtMost(20)
        return (BASE_MS shl shift).coerceAtMost(MAX_MS)
    }

    /** Throws [AuthBackoffException] when [accountId] must not send a request yet. */
    fun check(accountId: String) {
        val s = status(accountId)
        if (s.state == AccountAuthState.NEEDS_SIGN_IN && clock() < s.retryAtMillis) throw AuthBackoffException(s.retryAtMillis)
    }

    fun recordFailure(accountId: String) {
        val failures = status(accountId).failures + 1
        _states.value = _states.value + (accountId to AccountAuthStatus(AccountAuthState.NEEDS_SIGN_IN, failures, clock() + delayAfter(failures)))
    }

    fun recordSuccess(accountId: String) {
        if (accountId in _states.value) _states.value = _states.value - accountId
    }

    companion object {
        const val BASE_MS = 30_000L
        const val MAX_MS = 15 * 60_000L
    }
}

/** The one text for an account that needs to sign in: a single line, whatever number of requests failed. */
fun accountAuthLine(status: AccountAuthStatus, now: Long, formatTime: (Long) -> String): String? {
    if (status.state != AccountAuthState.NEEDS_SIGN_IN) return null
    return if (status.retryAtMillis > now) "Sign-in needed. Retrying at ${formatTime(status.retryAtMillis)}." else "Sign-in needed. Retrying now."
}

/**
 * Run [block]; on an auth failure run [refresh] (a forced token refresh) and [block] again; when [refresh] throws, or the retry is
 * refused as well, run [reauthenticate] (sign in again from what is stored) and [block] one last time. A last refusal, or a
 * [reauthenticate] that throws, is a [SignInRequiredException]. Never more than three calls of [block].
 */
suspend fun <T> AuthRetry.withRecovery(
    refresh: suspend () -> Unit,
    reauthenticate: suspend () -> Unit,
    block: suspend () -> T,
): T {
    fun isAuth(t: Throwable) = t !is CancellationException && t !is SignInRequiredException && t !is AuthBackoffException && isAuthFailure(t)
    try {
        return block()
    } catch (t: Throwable) {
        if (!isAuth(t)) throw t
    }
    var refreshed = true
    try {
        refresh()
    } catch (t: Throwable) {
        if (t is CancellationException) throw t
        refreshed = false
    }
    if (refreshed) {
        try {
            return block()
        } catch (t: Throwable) {
            if (!isAuth(t)) throw t
        }
    }
    try {
        reauthenticate()
    } catch (t: Throwable) {
        if (t is CancellationException) throw t
        throw SignInRequiredException(t)
    }
    try {
        return block()
    } catch (t: Throwable) {
        if (isAuth(t)) throw SignInRequiredException(t)
        throw t
    }
}
