package com.diegonmarcos.superapp.apps

import com.diegonmarcos.superapp.updater.VersionPreflight
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #2309 installed against published: the verdict, and the log fallback when the newest run published nothing. */
class VersionPreflightTest {
    @Test fun verdicts() {
        assertEquals(VersionPreflight.Verdict.STALE, VersionPreflight.verdict(33482375, 33869691))
        assertEquals(VersionPreflight.Verdict.CURRENT, VersionPreflight.verdict(33869691, 33869691))
        assertEquals(VersionPreflight.Verdict.UNKNOWN, VersionPreflight.verdict(1, null))
    }

    @Test fun publishedComesFromTheLogWhenTheLatestRunCarriesNoVersion() {
        val index = JSONObject("""{"apps":{"x":{"years":["2026"],"latest":{"version_code":null}}}}""")
        val log = "{\"version_code\":7,\"version_name\":\"0.1.7\"}\n{\"version_code\":null}\n"
        assertEquals(7L, VersionPreflight.published(index, "x") { log }?.code)
        assertNull(VersionPreflight.published(index, "nope") { log })
    }
}
