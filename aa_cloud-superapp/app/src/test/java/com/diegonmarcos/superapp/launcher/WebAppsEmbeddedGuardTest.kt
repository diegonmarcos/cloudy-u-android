package com.diegonmarcos.superapp.launcher

import android.app.Application
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2148 ANTI-REGRESSION (owner order 2026-12-17). Cloud ▸ WebApps is an EMBEDDED WEBPAGE: a WebView pane (WebPageFragment) of the declared
 * cloud-webapps site route with the embed flag, NEVER a native grid. Phone ▸ WebApps is the opposite, NATIVE (the Phone ▸ Apps page in web mode).
 * Neither has child pages, tabs or a menu. This page was made native by mistake once and the owner rejected it: this test fails first.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WebAppsEmbeddedGuardTest : KitPageHarness() {
    private fun page(section: String) = Sections.byId(section)!!.pages.first { it.id == "webapps" }
    private fun fragment(section: String) = SectionPages.pagesFor(section, includeHidden = true).first { it.id == "webapps" }.factory.invoke()

    @Test
    fun `Cloud WebApps is a WebView pane of the declared site URL with the embed flag`() {
        val p = page("cloud")
        assertEquals("https://diegonmarcos.github.io/cloud-webapps/cloud/webapps/?embed=1", p.url)
        assertTrue("embed flag", WebPageFragment.isEmbed(p.url))
        val f = fragment("cloud")
        assertTrue("Cloud WebApps must be the embedded browser, not ${f.javaClass.simpleName}", f is WebPageFragment)
        assertFalse("not a facet (a facet is the native route)", p.facet)
    }

    @Test
    fun `Cloud and Phone WebApps declare no sub pages, tabs, menu or hub sections`() {
        for (s in listOf("cloud", "phone")) {
            val p = page(s)
            assertTrue("$s no_subtabs", p.noSubtabs)
            assertTrue("$s sub pages", p.subPages.isEmpty())
            assertTrue("$s tabs", p.tabs.isEmpty())
            assertTrue("$s hub sections", p.hubSections.isEmpty())
        }
    }

    @Test
    fun `Cloud has no native WebApps grid and Phone WebApps is the native Apps page`() {
        assertTrue(Sections.byId("cloud")!!.tilesByPage["webapps"].isNullOrEmpty())
        val phone = fragment("phone")
        assertTrue("Phone WebApps is the Apps page in web mode, not ${phone.javaClass.simpleName}", phone is SuitePhoneAppsFragment)
        assertTrue(page("phone").url.isBlank())
    }
}
