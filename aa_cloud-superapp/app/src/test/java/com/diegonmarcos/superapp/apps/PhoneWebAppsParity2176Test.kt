package com.diegonmarcos.superapp.apps

import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.AppInfo
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.Folder
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.Group
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2176 Phone > WebApps is Phone > Apps over the web versions of the same apps.
 *
 *   P  parity with Phone > Apps: same apps, same folders, same folder icons, same order (the page narrows the SAME groups through
 *      PhonePageFleet.webOnly, so a taxonomy app the dataset lacks would vanish)
 *   I  every tile has a real icon: its own asset, or the installed app's own launcher icon for a declared system app; never a globe
 *   U  every web address is the app's company or service site: https, never a store or package-install link
 *   G  an app with no web service stays on the page, greyed and inert, and says so; a live tile shows its address
 *   F  field parity against the page before #2176 (test/data/phone-webapps-before-2176.json): no app, group, order, label or address lost
 */
class PhoneWebAppsParity2176Test {
    private val dir = System.getProperty("user.dir")
    private fun json(path: String) = JSONObject(File(dir, path).readText())
    private val seed = json("src/main/assets/seed/phone-webapps.json")
    private val source = json("../data/phone-webapps.json").toString()
    private val build = json("../build.json")
    private val icons = json("../data/phone-webapp-icons.json")
    private val before = json("../test/data/phone-webapps-before-2176.json")

    private fun apps(d: JSONObject): List<JSONObject> = (0 until d.getJSONArray("groups").length()).flatMap { g ->
        val a = d.getJSONArray("groups").getJSONObject(g).getJSONArray("apps"); (0 until a.length()).map { a.getJSONObject(it) } }
    private val all by lazy { apps(seed) }
    private fun urlOf(a: JSONObject): String? = if (a.isNull("url")) null else a.getString("url")

    /** Phone > Apps' groups, parsed from build.json by the page's own entry parser. */
    private fun phoneAppsGroups(): List<Group> {
        val arr = build.getJSONObject("ui").getJSONArray("sections").let { s -> (0 until s.length()).map { s.getJSONObject(it) }.first { it.getString("id") == "phone" } }
            .getJSONArray("phone_app_groups")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val fo = o.optJSONArray("folders") ?: JSONArray()
            Group(o.getString("title"), SuitePhoneAppsFragment.parseEntries(o.optJSONArray("packages")),
                (0 until fo.length()).map { fo.getJSONObject(it) }.filter { SuitePhoneAppsFragment.parseEntries(it.optJSONArray("packages")).isNotEmpty() }.map { f ->
                    Folder(f.getString("label"), SuitePhoneAppsFragment.parseEntries(f.optJSONArray("packages")), f.optString("icon_pkg"), f.optString("icon_res"),
                        f.optString("opens_folder"), emptyList(), f.optString("icon_obj")) })
        }.filter { it.entries.isNotEmpty() || it.folders.isNotEmpty() }
    }

    // ── P ──

    @Test fun `P1 WebApps lists the same apps in the same folders and order as Phone Apps`() {
        val web = all.map { it.getString("pkg") }.toSet()
        val apps = phoneAppsGroups()
        val onPage = PhonePageFleet.webOnly(apps, web)
        assertEquals("same groups, in order", apps.map { it.title }, onPage.map { it.title })
        for ((a, w) in apps.zip(onPage)) {
            assertEquals("${a.title}: same loose apps in order", a.entries.map { it.pkg }, w.entries.map { it.pkg })
            assertEquals("${a.title}: same folders in order", a.folders.map { it.label }, w.folders.map { it.label })
            for ((fa, fw) in a.folders.zip(w.folders)) {
                assertEquals("${a.title}/${fa.label}: same apps in order", fa.entries.map { it.pkg }, fw.entries.map { it.pkg })
                // folder icons ride along unchanged (the shared components draw them)
                assertEquals(listOf(fa.iconPkg, fa.iconRes, fa.iconObj, fa.opensFolder), listOf(fw.iconPkg, fw.iconRes, fw.iconObj, fw.opensFolder))
            }
        }
        assertEquals("every app of Phone > Apps is on WebApps", PhonePageFleet.renderedPackages(apps), PhonePageFleet.renderedPackages(onPage))
    }

    @Test fun `P2 the page draws through the Phone Apps components in web mode, no page of its own`() {
        val src = File(dir, "src/main/java/com/diegonmarcos/superapp/apps/SuitePhoneAppsFragment.kt").readText()
        assertTrue(src.contains("SuitePhoneAppsBody(web = arguments?.getBoolean(ARG_WEB) == true)"))
        assertTrue(File(dir, "src/main/java/com/diegonmarcos/superapp/launcher/SectionPages.kt").readText().contains("SuitePhoneAppsFragment.newInstance(web = true)"))
        assertTrue("one dataset, the seed is a byte copy", File(dir, "../data/phone-webapps.json").readText() == File(dir, "src/main/assets/seed/phone-webapps.json").readText())
    }

    // ── I ──

    @Test fun `I1 every tile has a real icon, never a shared image`() {
        val onlyInstalled = icons.getJSONObject("installed_only").keys().asSequence().toSet()
        val manifest = icons.getJSONObject("icons")
        val missing = all.map { it.getString("pkg") }.filter { pkg ->
            pkg !in onlyInstalled && !(File(dir, "src/main/assets/webapp-icons/$pkg.png").let { it.exists() && it.length() > 200 } && manifest.has(pkg)) }
        assertTrue("no icon for $missing", missing.isEmpty())
        // the exceptions are Android / OEM system apps, whose own launcher icon is the installed one
        assertTrue(onlyInstalled.all { it.startsWith("com.android.") || it.startsWith("com.samsung.android.") })
        val hashes = all.map { it.getString("pkg") }.filter { it !in onlyInstalled }
            .map { java.security.MessageDigest.getInstance("MD5").digest(File(dir, "src/main/assets/webapp-icons/$it.png").readBytes()).joinToString("") { b -> "%02x".format(b) } }
        assertEquals("two apps share one image", hashes.size, hashes.toSet().size)
    }

    // ── U ──

    @Test fun `U1 no address is a store or package-install link, every live one is https`() {
        val forbidden = listOf("play.google.com", "f-droid", ".apk", "market://", "apkmirror", "apkpure", "aptoide", "galaxystore", "apps.apple.com", "amazon.com/gp/mas")
        for (a in all) {
            val u = urlOf(a) ?: continue
            assertTrue("${a.getString("pkg")}: $u is not https", u.startsWith("https://"))
            for (f in forbidden) assertFalse("${a.getString("pkg")}: $u is a store / install link ($f)", u.lowercase().contains(f))
        }
        // the store apps themselves have no web service of their own: grey
        for (pkg in listOf("com.android.vending", "org.fdroid.fdroid")) assertEquals(null, urlOf(all.first { it.getString("pkg") == pkg }))
    }

    @Test fun `U2 the named examples carry their company site`() {
        fun host(pkg: String) = java.net.URI.create(urlOf(all.first { it.getString("pkg") == pkg })!!).host
        assertEquals("web.whatsapp.com", host("com.whatsapp.w4b"))
        assertEquals("open.spotify.com", host("com.spotify.music"))
        assertEquals("mail.google.com", host("com.google.android.gm"))
        assertTrue("most phone apps with a web service carry it now", all.count { urlOf(it) != null } >= 70)
    }

    // ── G ──

    @Test fun `G1 an app with no web service stays on the page, grey and inert, and says so`() {
        val grey = all.filter { urlOf(it) == null }
        assertTrue("the grey tiles are present", grey.size >= 20)
        val web = all.map { it.getString("pkg") }.toSet()
        val onPage = PhonePageFleet.renderedPackages(PhonePageFleet.webOnly(phoneAppsGroups(), web))
        for (g in grey) assertTrue("${g.getString("pkg")} is hidden", g.getString("pkg") in onPage)
        val tile = AppInfo(pkg = "x.y", label = "Camera", icon = null, installed = false, web = true, url = null)
        assertEquals("Camera: no web version", WebAppIcons.detail(tile))
        assertEquals("", WebAppIcons.host(tile.url))
        val src = File(dir, "src/main/java/com/diegonmarcos/superapp/apps/SuitePhoneAppsFragment.kt").readText()
        assertTrue("dimmed", src.contains("if (app.web && app.url == null) Modifier.alpha(0.45f)"))
        assertTrue("inert: no launch without an address", src.contains("if (url == null) { view.snack(\"\${app.label}: no web version\"); return }"))
    }

    @Test fun `G2 a live tile shows the address its tap opens`() {
        val live = AppInfo(pkg = "com.whatsapp.w4b", label = "WhatsApp Business", icon = null, installed = false, web = true, url = "https://web.whatsapp.com")
        assertEquals("WhatsApp Business: https://web.whatsapp.com", WebAppIcons.detail(live))
        assertEquals("web.whatsapp.com", WebAppIcons.host(live.url))
        val src = File(dir, "src/main/java/com/diegonmarcos/superapp/apps/SuitePhoneAppsFragment.kt").readText()
        assertTrue("the detail row and the long-press detail", src.contains("WebAppIcons.host(app.url)") && src.contains("view.snack(WebAppIcons.detail(app))"))
        assertNotNull(src)
    }

    // ── F ──

    @Test fun `F1 nothing of the page before #2176 is lost`() {
        val removed = (0 until before.getJSONArray("store_links_removed").length()).map { before.getJSONArray("store_links_removed").getString(it) }.toSet()
        val now = seed.getJSONArray("groups")
        val was = before.getJSONArray("groups")
        assertEquals("same groups in order", (0 until was.length()).map { was.getJSONObject(it).getString("title") }, (0 until now.length()).map { now.getJSONObject(it).getString("title") })
        for (g in 0 until was.length()) {
            val wa = was.getJSONObject(g).getJSONArray("apps"); val na = now.getJSONObject(g).getJSONArray("apps")
            assertEquals("group ${g} keeps its apps in order", (0 until wa.length()).map { wa.getJSONObject(it).getString("pkg") }, (0 until na.length()).map { na.getJSONObject(it).getString("pkg") })
            for (k in 0 until wa.length()) {
                val o = wa.getJSONObject(k); val n = na.getJSONObject(k)
                assertEquals(o.getString("label"), n.getString("label"))
                val ou = if (o.isNull("url")) null else o.getString("url")
                // an address that was there stays; only the store links went
                if (ou != null && o.getString("pkg") !in removed) assertEquals(o.getString("pkg"), ou, urlOf(n))
            }
        }
        assertTrue(source.isNotEmpty())
    }
}
