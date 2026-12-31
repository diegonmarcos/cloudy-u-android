package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.DeployBins
import com.diegonmarcos.cloudc3.pages.StoresBoard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2496 the two binary pages over the real asset names the releases held (src/test/resources/deploys2496): every APK of the rolling `latest` release is
 * listed, and every Linux binary of the repos whose release workflows declare one.
 */
class DeployBins2496Test {
    private fun res(name: String) = javaClass.getResourceAsStream("/deploys2496/$name")!!.bufferedReader().readLines().filter { it.isNotBlank() }

    private fun release(tag: String, published: String, names: List<String>) =
        """{"tag_name":"$tag","published_at":"$published","assets":[${names.joinToString(",") { """{"name":"$it","size":1,"browser_download_url":"https://example.invalid/$it"}""" }}]}"""

    private fun apk(names: List<String>) = DeployBins.items(
        DeployBins.Kind.APK,
        mapOf(DeployBins.Kind.APK.releasesKey("cloudy-u-android") to StoresBoard.Read(release("latest", "2026-12-30T00:00:00Z", names), 1L)),
        1L,
    )

    private fun listed(items: List<com.diegonmarcos.cloudc3.pages.DeploysModel.Item>) =
        items.flatMap { i -> i.detail.sections.first { it.title == "Assets" }.lines.map { it.url.substringAfterLast('/') } }.sorted()

    @Test
    fun `Bin-Apk reads the latest release alone, not a walk over every release`() {
        assertEquals("gh:/repos/diegonmarcos/cloudy-u-android/releases/tags/latest", DeployBins.Kind.APK.releasesKey("cloudy-u-android"))
    }

    @Test
    fun `every APK of the latest release is listed, one row per app, both ABIs`() {
        val names = res("latest-assets.txt")
        val apks = names.filter { it.endsWith(".apk") }.sorted()
        val items = apk(names)
        assertEquals(108, apks.size)
        assertEquals(71, items.size)
        assertEquals(apks, listed(items))
        // mutant: an asset gone from the release is gone from the page
        assertEquals(70, apk(names - "Cloud-C3.apk").size)
        assertEquals(apks - "Cloud-Calc-x86_64.apk", listed(apk(names - "Cloud-Calc-x86_64.apk")))
    }

    private fun linux(drop: String = ""): List<com.diegonmarcos.cloudc3.pages.DeploysModel.Item> {
        val reads = res("linux-releases.tsv").map { it.split('\t') }.groupBy { it[0] }.map { (repo, rels) ->
            DeployBins.Kind.DEB.releasesKey(repo) to StoresBoard.Read("[" + rels.joinToString(",") { release(it[1], it[2], it.drop(3) - drop) } + "]", 1L)
        }.toMap()
        return DeployBins.items(DeployBins.Kind.DEB, reads, 1L)
    }

    @Test
    fun `the Linux repos come from their release workflows`() {
        assertEquals(listOf("cloud-me-pub-stack", "cloudy-t-infra", "cloudy-u-linux"), DeployBins.Kind.DEB.repos.sorted())
    }

    @Test
    fun `Bin-Deb lists debs, AppImages, archives, images and plain binaries`() {
        val items = linux()
        assertEquals(41, items.size)
        val assets = listed(items)
        for (a in listOf("c3-store_0.1.0_amd64.deb", "c3-store_0.1.0_amd64.AppImage", "my-konsole.iso.part00", "my-konsole.iso.part01", "vm-pilotd-linux-arm64",
            "c3-stored-linux-amd64", "my-watchdog-x86_64", "my-browser-rust-chromium-linux-x86_64.tar.gz", "cloud-terminal.tar.zst"))
            assertTrue(a, a in assets)
        assertTrue(assets.none { it.endsWith(".sha256") || it.endsWith(".html") || it.endsWith(".version") || it.endsWith(".apk") })
        assertEquals("AppImage, deb", items.single { it.name == "c3-store" }.text("format"))
        // mutant: the only AppImage gone leaves the deb alone
        assertEquals("deb", linux("c3-store_0.1.0_amd64.AppImage").single { it.name == "c3-store" }.text("format"))
        for (i in items) for (c in DeployBins.columns(DeployBins.Kind.DEB)) assertTrue("${i.name} ${c.id}", i.text(c.id).isNotBlank())
    }
}
