package com.diegonmarcos.superapp.updater

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2101 (phone: "cloud-terminal-nix failed at refresh · not published (HTTP 403): no release asset, and its registry package is either
 * private or was never pushed", while cloud-nixdroid.apk and its sha256 sidecar WERE on the release). The app has no registry package by
 * design (build.json release.ghcr.enabled false), so any miss of the release probe surfaced the registry's 403 as "not published".
 *   R1 the failure text leads with what the RELEASE answered, never "no release asset" when the release answered 2xx
 *   R2 a published asset served without a Content-Length is still published: its digest decides (no fall-through to the registry)
 *   R3 a 401/403 from the registry for an app with a release asks the release again before failing
 */
class FleetReleaseFirstTest {
    private fun asset(status: Int, bytes: Long = 10L) = Fleet.ReleaseAsset("https://x/cloud-nixdroid.apk", bytes, 0L, status)

    @Test fun `R1 the release's own answer leads the failure text`() {
        val published = Fleet.releaseThenRegistry(asset(200, -1L), 403)
        assertFalse(published, published.contains("no release asset"))
        assertTrue(published, published.contains("release asset published"))
        assertTrue(Fleet.releaseThenRegistry(asset(404), 403).contains("HTTP 404"))
        assertTrue(Fleet.releaseThenRegistry(asset(429), 403).contains("HTTP 429"))
        assertTrue(Fleet.releaseThenRegistry(null, 403).contains("did not answer"))
    }

    private val src by lazy {
        listOf("src/main/java/com/diegonmarcos/superapp/updater/Fleet.kt", "libs/updater/src/main/java/com/diegonmarcos/superapp/updater/Fleet.kt")
            .map(::File).first { it.exists() }.readText()
    }

    @Test fun `R2 an asset without a size is decided by its digest, only neither falls through`() {
        val body = src.substringAfter("private fun releaseStatus(").substringBefore("\n    }\n")
        assertTrue(body.contains("if (declared < 0 && digest == null) return null"))
        assertFalse("the old size-only gate", body.contains("if (size < 0) return null"))
    }

    @Test fun `R3 a registry refusal re-asks the release before failing`() {
        assertTrue(src.contains("else if (app.releaseUrl.isNotBlank()) releaseStatus(app, it) ?: State.Error(releaseThenRegistry(releaseAsset(app), e.code))"))
    }
}
