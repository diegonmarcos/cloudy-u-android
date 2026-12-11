package com.diegonmarcos.cloudme

import android.app.Application
import com.diegonmarcos.superapp.profile.AccountDrift
import com.diegonmarcos.superapp.profile.SyncEngine
import com.diegonmarcos.superapp.profile.SyncEngine.Lane
import com.diegonmarcos.superapp.profile.SyncEngine.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2091 P4 the sync engine's rules on fixtures: every state, both lanes, the observed gate, the plan, the baseline, and that no value is ever in a row. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SyncEngine2091Test {
    private val sep = AccountDrift.SEP
    private val apps = listOf(AccountDrift.App("mail", "Mail", listOf("mail")), AccountDrift.App("calc", "Calc", listOf("settings${sep}calc")))
    private val markers = listOf("token", "password", "secret")
    private fun p(vararg k: String) = k.joinToString(sep)

    private fun rows(repo: Map<String, Any>, dev: Map<String, Any>, obs: Set<String>, base: Map<String, String> = emptyMap()) =
        SyncEngine.classify(repo, dev, obs, base, markers, apps).associateBy { it.path }

    @Test fun everyStateIsReached() {
        val same = p("mail", "host"); val drift = p("mail", "port"); val missing = p("mail", "user"); val newer = p("settings", "calc", "theme")
        val r = rows(
            mapOf(same to "a", drift to "1", missing to "bob"),
            mapOf(same to "a", drift to "2", newer to "dark"),
            setOf(same, drift, missing, newer),
        )
        assertEquals(State.IN_SYNC, r.getValue(same).state)
        assertEquals(State.DRIFTED, r.getValue(drift).state)
        assertEquals(State.MISSING, r.getValue(missing).state)
        assertEquals(State.NEWER_ON_DEVICE, r.getValue(newer).state)
    }

    @Test fun aFieldTheAppDidNotObserveIsNeverDrift() {
        val x = p("mail", "port")
        assertTrue(rows(mapOf(x to "1"), emptyMap(), emptySet()).isEmpty())
        assertEquals(State.MISSING, rows(mapOf(x to "1"), emptyMap(), setOf(x)).getValue(x).state)
    }

    @Test fun theLastSyncDecidesWhoMovedAndTheOrderOfKeysIsNotDrift() {
        val x = p("mail", "port")
        val base = mapOf(x to SyncEngine.fp("1"))
        assertEquals("repo still holds what was pushed, the app moved off it", State.NEWER_ON_DEVICE, rows(mapOf(x to "1"), mapOf(x to "2"), setOf(x), base).getValue(x).state)
        assertEquals("the repo moved since the push", State.DRIFTED, rows(mapOf(x to "3"), mapOf(x to "2"), setOf(x), base).getValue(x).state)
        assertEquals("no record of a sync: the declared file wins", State.DRIFTED, rows(mapOf(x to "1"), mapOf(x to "2"), setOf(x)).getValue(x).state)
        val a = org.json.JSONObject("{\"k\":1,\"j\":2}"); val b = org.json.JSONObject("{\"j\":2,\"k\":1}")
        assertEquals(State.IN_SYNC, rows(mapOf(x to a), mapOf(x to b), setOf(x)).getValue(x).state)
    }

    @Test fun lanesFollowTheDeclaredMarkersAndSecretsNeverGoBackToTheRepo() {
        val sec = p("mail", "password"); val cfg = p("mail", "port")
        val r = rows(emptyMap(), mapOf(sec to "hunter2-secret", cfg to "993"), setOf(sec, cfg))
        assertEquals(Lane.SECRETS, r.getValue(sec).lane); assertEquals(Lane.CONFIGS, r.getValue(cfg).lane)
        val plan = SyncEngine.plan(r.values.toList())
        assertEquals(listOf(cfg), plan.pull)
        assertEquals("a secret newer on the device is held back", listOf(sec), plan.heldBack)
        assertFalse(sec in plan.pull)
    }

    @Test fun thePlanPushesDriftedAndMissingOfBothLanes() {
        val a = p("mail", "port"); val b = p("mail", "password"); val c = p("mail", "host")
        val r = rows(mapOf(a to "1", b to "x-secret", c to "h"), mapOf(a to "2", c to "h"), setOf(a, b, c))
        val plan = SyncEngine.plan(r.values.toList())
        assertEquals(setOf(a, b), plan.push.toSet())
        assertTrue(plan.pull.isEmpty() && plan.heldBack.isEmpty())
    }

    @Test fun perAppCountsEveryLane() {
        val r = rows(mapOf(p("mail", "port") to "1", p("mail", "password") to "s"), mapOf(p("mail", "port") to "1"), setOf(p("mail", "port"), p("mail", "password")))
        val mail = SyncEngine.perApp(r.values.toList(), apps).first { it.app == "mail" }
        assertEquals(1, mail.configs.inSync); assertEquals(1, mail.secrets.missing); assertEquals(1, mail.attention)
        assertEquals(listOf("mail", "calc"), SyncEngine.perApp(r.values.toList(), apps).map { it.app })
    }

    @Test fun rebaseRemembersWhatWentOutAndForgetsWhatWasPulled() {
        val x = p("mail", "port"); val y = p("mail", "host")
        val out = SyncEngine.rebase(mapOf(y to "old"), mapOf(x to "1", y to "h"), listOf(x), listOf(y))
        assertEquals(SyncEngine.fp("1"), out[x]); assertFalse(y in out)
    }

    @Test fun noValueIsEverInARowOrAPlanLine() {
        val sec = p("mail", "password"); val v = "hunter2-very-secret-value"
        val r = rows(mapOf(sec to v), mapOf(sec to "other-secret-value-2"), setOf(sec)).values.toList()
        val text = r.toString() + SyncEngine.plan(r) + SyncEngine.line(SyncEngine.plan(r)) + SyncEngine.perApp(r, apps)
        assertFalse(text.contains(v)); assertFalse(text.contains("other-secret-value-2"))
    }
}
