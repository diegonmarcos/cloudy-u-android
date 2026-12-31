package com.diegonmarcos.cloudbrowser.sites

import com.diegonmarcos.cloudbrowser.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2368 the Cloudy tabs, over the declaration app/build.gradle really baked, each with a mutant. */
class CloudyTabsTest {
    private val cloudy = JSONObject(String(java.util.Base64.getDecoder().decode(BuildConfig.SITES_DECL_B64), Charsets.UTF_8)).getJSONObject("cloudy")
    private val me = java.io.File("../../ac_cloud-me")
    private val meBuild = JSONObject(java.io.File(me, "build.json").readText())

    private fun arr(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }

    /** "section/id" of every page without sub-pages, straight from Cloud Me's own declaration. */
    private fun leaves(): List<String> {
        fun walk(sid: String, p: JSONObject): List<String> =
            arr(p.optJSONArray("pages")).let { s -> if (s.isEmpty()) listOf("$sid/${p.getString("id")}") else s.flatMap { walk(sid, it) } }
        return arr(meBuild.getJSONObject("ui").getJSONArray("sections")).filter { it.getString("id") in listOf("lnktree", "prof", "pers") }
            .flatMap { s -> arr(s.getJSONArray("pages")).flatMap { walk(s.getString("id"), it) } }
    }

    private fun shown(folders: List<WebyFolder>) = folders.flatMap { it.tiles }.map { it.id.split('/').take(2).joinToString("/") }.toSet()

    @Test fun `Lnktree shows every Cloud Me Lnktree, Prof and Pers page, with its address, by category`() {
        val decl = cloudy.getJSONObject("lnktree")
        val folders = CloudyLnktree.derive(decl)
        assertTrue(leaves().size > 60)
        assertEquals(leaves().toSet(), shown(folders))
        assertEquals("Lnktree, then Prof, then Pers", listOf("Lnktree", "Prof", "Pers"), folders.map { it.title.substringBefore(" › ") }.distinct())
        val tiles = folders.flatMap { it.tiles }.associateBy { it.id }
        assertEquals("tile ids are unique", folders.sumOf { it.tiles.size }, tiles.size)
        val page = JSONArray(java.io.File(me, "data/ui/prof/prof-linkedin.json").readText()).getJSONObject(0)
        assertEquals(page.getString("link"), tiles.getValue("prof/prof-linkedin").url)
        assertEquals("a page with no web address opens in Cloud Me", "cloudme:page:pers/by30", tiles.getValue("pers/by30").url)
        // #2514 removed Prof > Websites, the last QR-list page of these sections: one tile per item stays pinned over the baked declaration
        val item = JSONObject().put("link", "site").put("label", "Site")
        val qr = JSONObject(decl.toString()).also { it.getJSONObject("pages").put("prof/prof-linkedin", JSONObject().put("items", JSONArray().put(item))) }
        assertTrue(CloudyLnktree.derive(qr).flatMap { it.tiles }.any { it.id == "prof/prof-linkedin/site" })
        // mutant: a section left out of the declaration is missed
        val cut = JSONObject(decl.toString()).also { it.put("sections", JSONArray().put(it.getJSONArray("sections").getJSONObject(0))) }
        assertNotEquals(leaves().toSet(), shown(CloudyLnktree.derive(cut)))
    }

    /** A page as SvelteKit ships it: every value an index into one table. */
    private fun flat(value: Any): String {
        val table = ArrayList<Any>()
        fun put(v: Any): Int {
            val at = table.size; table.add(JSONObject.NULL)
            table[at] = when (v) {
                is JSONObject -> JSONObject().also { o -> v.keys().forEach { k -> o.put(k, put(v.get(k))) } }
                is JSONArray -> JSONArray().also { a -> for (i in 0 until v.length()) a.put(put(v.get(i))) }
                else -> v
            }
            return at
        }
        put(value)
        return JSONObject().put("nodes", JSONArray().put(JSONObject.NULL).put(JSONObject().put("data", JSONArray(table)))).toString()
    }

    private val site = """{"view":{"body":{"groups":[{"title":"Primary","tiles":[
        {"id":"mail","label":"Mail","icon":"ic_mail","href":"https://o.github.io/cloud-web/apps/cloud-mail/"},
        {"id":"off","label":"Off","icon":"ic_x","href":"https://o.github.io/cloud-web/apps/cloud-off/","grey":true}]}]}}}"""
    private val webDecl = JSONObject("""{"site_data_url":"https://o.github.io/w/__data.json","categories":[{"label":"Primary","members":[
        {"id":"cloud-mail","label":"Mail","link_id":"cloud-mail","icon":""},{"id":"cloud-dialer","label":"Dialer","link_id":"cloud-dialer","icon":""}]}]}""")

    @Test fun `WebApps is the SuperApp WebApps page, an unbuilt app is listed, the service links stay`() {
        val rows = CloudyWebApps.webApps(webDecl, mapOf("cloud-mail" to "https://webmail.example/"))
        val out = CloudyWebSite.folders(flat(JSONObject(site)), webDecl, rows)
        assertEquals(listOf("Primary", CloudyWebSite.NOT_PUBLISHED, "${CloudyWebSite.SERVICES} › Primary"), out.map { it.title })
        assertEquals(listOf("Mail" to "https://o.github.io/cloud-web/apps/cloud-mail/", "Off" to null), out[0].tiles.map { it.label to it.url })
        assertEquals(listOf("cloud-dialer"), out[1].tiles.map { it.id })
        assertNull(out[1].tiles[0].url)
        assertEquals("https://webmail.example/", out[2].tiles.single().url)
        assertEquals("nothing read yet: the Store rows, as before", rows, CloudyWebSite.folders(null, webDecl, rows))
        assertEquals(rows, CloudyWebSite.folders("garbage", webDecl, rows))
        // the SuperApp's own declared address is the source
        assertTrue(cloudy.getJSONObject("webapps").getString("site_data_url").endsWith("/cloud/webapps/__data.json"))
    }

    private val topology = """{"projects":[{"name":"Linktree","category":"Lnktree","deploy_name":"linktree"},{"name":"Landpage","category":"b_Profiles","deploy_name":"landpage"},{"name":"Solo","category":"b_MyData","deploy_name":"solo"},{"name":"None","category":"x","deploy_name":""}]}"""
    private val repos = """{"repos":[{"name":"cloud-me-pub-profiles-_lnktree","pages_url":null,"overlay_pages":[{"folder":"linktree","url":"https://diegonmarcos.github.io/linktree/"}]},
        {"name":"CG-circus","pages_url":null,"overlay_pages":[{"folder":"games","url":"https://diegonmarcos.github.io/games/"}]}]}"""
    private val listed = listOf(CloudyEntry("lib-chronos", "https://diegonmarcos.github.io/lib-chronos/"), CloudyEntry("diegonmarcos.github.io", "https://diegonmarcos.github.io/"))

    @Test fun `GH Pages lists every published site once, under its repo's project and family`() {
        // #2402 the build bakes the generated catalogue in; this case is the exact merge of the fixture's own sources, so without it
        assertTrue("the catalogue is baked", cloudy.getJSONObject("gh_site").getJSONArray("catalogue").length() > 20)
        val decl = JSONObject(cloudy.getJSONObject("gh_site").toString()).also { it.remove("catalogue") }
        val out = CloudyGhPages.folders(decl, topology, repos, listed)
        val urls = out.flatMap { it.tiles }.map { it.url!!.trimEnd('/').removePrefix("https://diegonmarcos.github.io").trim('/') }
        assertEquals(setOf("", "linktree", "landpage", "solo", "games", "lib-chronos", "cloud-webapps", "cloudy-c3", "cloud-desktop"), urls.toSet())
        assertEquals("one tile per address", urls.size, urls.toSet().size)
        fun of(folder: String) = out.first { f -> f.tiles.any { it.url!!.contains("/$folder") } }.title
        assertEquals("Cloud-Me Profiles", of("linktree"))
        assertEquals("Cloudy WebApps", of("cloud-webapps"))
        assertEquals("a site with no owning repo takes its topology category", "Cloud-Me Data", of("solo"))
        assertEquals("diegonmarcos.github.io/linktree", out.flatMap { it.tiles }.first { it.label == "Linktree" }.detail)
        // mutant: without the baked registry categories the grouping changes
        val bare = JSONObject(decl.toString()).also { it.remove("categories") }
        assertNotEquals(out.map { it.title }, CloudyGhPages.folders(bare, topology, repos, listed).map { it.title })
    }

    @Test fun `C3 Public and Private are exactly the declared addressing, with no address in both`() {
        val routes = cloudy.getJSONArray("routes")
        fun urls(private_: Boolean) = CloudyC3.folders(routes, private_, "http://", "https://").flatMap { it.tiles }.map { it.id to it.url }.toSet()
        fun declared(key: String, scheme: String) = arr(routes).filter { it.optString(key).isNotBlank() }.map { it.getString("container") to scheme + it.getString(key) }.toSet()
        assertEquals(declared("public_url", "https://"), urls(false))
        assertEquals(declared("private_url", "http://"), urls(true))
        assertTrue(urls(false).map { it.second!!.substringAfter("://") }.intersect(urls(true).map { it.second!!.substringAfter("://") }.toSet()).isEmpty())
        // mutant: swapping the sides is caught
        assertNotEquals(urls(false), urls(true))
    }

    @Test fun `cloudy links resolve, the old tab names too`() {
        assertEquals(CloudyTarget("lnktree"), CloudyLink.parse("cloud-browser://cloudy/lnktree"))
        assertEquals(CloudyTarget("c3_urls", "private"), CloudyLink.parse("cloud-browser://cloudy/c3/private"))
        assertEquals(CloudyTarget("c3_urls", "public"), CloudyLink.parse("cloud-browser://cloudy/public_urls"))
        assertEquals(CloudyTarget("gh_pages"), CloudyLink.parse("cloud-browser://cloudy/gh-pages/"))
        assertEquals(CloudyTarget(null), CloudyLink.parse("cloud-browser://cloudy"))
        assertNull(CloudyLink.parse("https://example.org/cloudy"))
        assertNull(CloudyLink.parse(null))
        val ids = arr(JSONObject(java.io.File("../build.json").readText()).getJSONObject("ui").getJSONArray("sections")).first { it.getString("id") == "cloudy" }.getJSONArray("pages")
        arr(ids).forEach { assertEquals(it.getString("id"), CloudyLink.parse("cloud-browser://cloudy/${it.getString("id")}")?.page) }
    }
}
