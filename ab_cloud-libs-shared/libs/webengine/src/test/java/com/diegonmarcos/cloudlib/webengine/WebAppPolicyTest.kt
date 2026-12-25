package com.diegonmarcos.cloudlib.webengine

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2359 no web app ever opens in an external browser. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebAppPolicyTest {
    private val listing = "${WebAppPolicy.LISTING_BASE}cloud/webapps/?embed=1"

    @Test fun `every web app target stays in the host, from anywhere`() {
        for (app in listOf("cloud-calc/", "cloud-wiki/index.html", "cg-omniverse/?x=1", "hardtech-cad/#/a"))
            for (from in listOf(listing, "${WebAppPolicy.APPS_BASE}cloud-nav/", "https://example.org/", null))
                assertEquals("$from -> $app", WebAppPolicy.Route.HOST, WebAppPolicy.route(from, WebAppPolicy.APPS_BASE + app))
        assertEquals("cloud-calc", WebAppPolicy.slugOf("${WebAppPolicy.APPS_BASE}cloud-calc/index.html"))
    }

    @Test fun `a link leaving a web app goes to Cloud Browser and only there`() {
        for (target in listOf("https://github.com/x", "${WebAppPolicy.ORIGIN}/linktree/", "https://api.diegonmarcos.com/")) {
            assertEquals(WebAppPolicy.Route.CLOUD_BROWSER, WebAppPolicy.route(listing, target))
            assertEquals("com.diegonmarcos.cloudbrowser", WebAppPolicy.cloudBrowserIntent(target).`package`)
        }
        assertEquals("other pages keep their own rules", null, WebAppPolicy.route("https://example.org/", "https://github.com/x"))
    }
}
