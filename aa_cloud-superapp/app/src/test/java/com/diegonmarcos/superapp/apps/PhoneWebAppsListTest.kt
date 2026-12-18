package com.diegonmarcos.superapp.apps

import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.Entry
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.Folder
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.Group
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2148 follow-up: Phone > WebApps lists WEB apps (an entry of the phone-webapps dataset, which carries a web URL or a declared "no web
 * version"), never the user's installed-APK Quickmark adds. Regression: 94a46057d put Quickmarks.apply on the web page, so every APK the
 * user had added to Quickmarks showed there as a tile with no web version. PhonePageFleet.webOnly is the narrowing; the page source must call it.
 */
class PhoneWebAppsListTest {
    private val dir = System.getProperty("user.dir")
    private fun e(p: String) = Entry(p, p)
    private val seed = JSONObject(File(dir, "src/main/assets/seed/phone-webapps.json").readText())
    private val webPkgs: Set<String> = buildSet {
        val gs = seed.getJSONArray("groups")
        for (i in 0 until gs.length()) { val a = gs.getJSONObject(i).getJSONArray("apps"); for (k in 0 until a.length()) add(a.getJSONObject(k).getString("pkg")) }
    }
    private val withUrl: Set<String> = buildSet {
        val gs = seed.getJSONArray("groups")
        for (i in 0 until gs.length()) { val a = gs.getJSONObject(i).getJSONArray("apps")
            for (k in 0 until a.length()) a.getJSONObject(k).let { if (!it.isNull("url") && it.getString("url").startsWith("https://")) add(it.getString("pkg")) } }
    }

    @Test fun datasetListsWebAppsWithWebUrls() {
        assertTrue("dataset has web apps with an https URL", withUrl.size >= 20)
        assertTrue(withUrl.all { it.contains('.') })
    }

    @Test fun userApkAddsNeverReachTheWebPage() {
        val web = withUrl.first()
        val groups = listOf(
            Group("Primary", listOf(e(web), e("org.example.apk.only")), listOf(Folder("F", listOf(e("org.example.apk.folder")), "", "", "", emptyList()))),
            Group("My adds", listOf(e("org.example.user.added")), emptyList()),
        )
        val out = PhonePageFleet.webOnly(groups, webPkgs)
        val rendered = PhonePageFleet.renderedPackages(out)
        assertEquals(listOf(web), rendered)
        assertFalse(out.any { it.title == "My adds" })
        assertTrue(rendered.all { it in webPkgs })
    }

    @Test fun pageSourceNarrowsToWebApps() {
        val src = File(dir, "src/main/java/com/diegonmarcos/superapp/apps/SuitePhoneAppsFragment.kt").readText()
        assertTrue("web mode must narrow the groups to the dataset", src.contains("PhonePageFleet.webOnly(fleetGroups, webUrls.keys)"))
        assertTrue(File(dir, "src/main/java/com/diegonmarcos/superapp/apps/PhonePageFleet.kt").readText().contains("fun webOnly("))
    }
}
