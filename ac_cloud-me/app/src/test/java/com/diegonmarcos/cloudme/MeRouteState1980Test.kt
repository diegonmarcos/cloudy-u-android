package com.diegonmarcos.cloudme

import android.app.Application
import android.os.Bundle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #1980 an activity recreation keeps the page, not only the section: page:pers/personal must come back as Pers > Personal, never as
 * Pers' first page (the Personal hub). Mutations: test/test-route-state-1980.sh.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MeRouteState1980Test {
    @After fun reset() = LegacyRoutes.install(LegacyRoutes.Renamed.EMPTY)

    @Test fun `the page on screen survives a recreation with its section`() {
        val b = Bundle()
        MeRouteState.save(b, "pers", "personal")
        assertEquals("pers" to "personal", MeRouteState.restore(b))
    }

    @Test fun `a section saved without a page restores on the section alone, and nothing saved restores nothing`() {
        val b = Bundle()
        MeRouteState.save(b, "pers", null)
        assertEquals("pers" to null, MeRouteState.restore(b))
        assertNull(MeRouteState.restore(Bundle()))
        assertNull(MeRouteState.restore(null))
    }

    @Test fun `saved ids of an older layout land where they moved`() {
        LegacyRoutes.install(LegacyRoutes.Renamed(mapOf("proj" to "lnktree"), mapOf("lnktree/lt-personal" to "pers/ig0")))
        val b = Bundle()
        MeRouteState.save(b, "proj", "pj-home")
        assertEquals("lnktree" to "pj-home", MeRouteState.restore(b))
        MeRouteState.save(b, "lnktree", "lt-personal")
        assertEquals("pers" to "ig0", MeRouteState.restore(b))
    }
}
