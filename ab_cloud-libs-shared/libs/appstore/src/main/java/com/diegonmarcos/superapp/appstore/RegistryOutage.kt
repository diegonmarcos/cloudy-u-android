package com.diegonmarcos.superapp.appstore

/**
 * #2338 WHEN "cannot resolve the registry" is worth an alert. Android-free, so the ladder's guard
 * runs it and its mutants as they are: ONE alert per outage, after [AFTER_MS] without an answer;
 * an answer ends the outage; a phone with no network at all is offline, not a resolver fault.
 */
object RegistryOutage {
    const val HOST = "ghcr.io"
    const val AFTER_MS = 30 * 60_000L

    /** [since] 0 = resolving. [alerted] = this outage's one alert is out. */
    data class State(val since: Long = 0L, val alerted: Boolean = false)
    /** ARM = look again once [AFTER_MS] is over; RAISE = alert now; CLEAR = take the alert back. */
    enum class Act { NONE, ARM, RAISE, CLEAR }
    data class Step(val state: State, val act: Act)

    fun observe(s: State, ok: Boolean, online: Boolean, now: Long): Step = when {
        ok -> Step(State(), if (s.alerted) Act.CLEAR else Act.NONE)
        !online -> Step(if (s.alerted) s else State(), Act.NONE)
        s.since == 0L -> Step(State(now), Act.ARM)
        !s.alerted && now - s.since >= AFTER_MS -> Step(s.copy(alerted = true), Act.RAISE)
        else -> Step(s, Act.NONE)
    }
}
