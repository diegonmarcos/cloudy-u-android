package com.diegonmarcos.superapp.apps

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.updater.Fleet
import com.diegonmarcos.superapp.updater.source.DownloadFailure
import com.diegonmarcos.superapp.updater.source.MeshMirror
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/**
 * #837 the third download leg: the fleet's git-proxy-api mirrors the release
 * asset on the mesh-private name, so the Store can install while github.com /
 * ghcr.io do not resolve. URL mapping, the REQUIRED sha256 sidecar, digest
 * verification and the #831 DNS classification are pinned here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StoreMeshMirrorTest {

    @After fun reset() { MeshMirror.bases = listOf(MeshMirror.BASE, MeshMirror.BASE_WG) }

    private val apk: ByteArray = ByteArrayOutputStream().also { bo ->
        ZipOutputStream(bo).use { z ->
            z.putNextEntry(ZipEntry("AndroidManifest.xml")); z.write(ByteArray(64) { it.toByte() }); z.closeEntry()
        }
    }.toByteArray()
    private val apkSha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }

    /** A stub mirror: path -> (status, body); records each request path. */
    private fun mirror(routes: Map<String, Pair<Int, ByteArray>>, seen: MutableList<String>): ServerSocket {
        val ss = ServerSocket(0)
        thread(isDaemon = true) {
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                s.use {
                    val r = it.getInputStream().bufferedReader()
                    val path = r.readLine()?.split(' ')?.getOrNull(1) ?: ""
                    while (r.readLine()?.isNotEmpty() == true) {}
                    seen += path
                    val (code, body) = routes[path] ?: (404 to """{"error":"x","code":"not_found"}""".toByteArray())
                    it.getOutputStream().apply {
                        write("HTTP/1.1 $code X\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body); flush()
                    }
                }
            }
        }
        return ss
    }

    private fun app(id: String, asset: String) = Fleet.App(
        id = id, label = id, pkg = "com.example.$id", altId = null,
        registry = "ghcr.io", namespace = "diegonmarcos", image = id, tag = "latest",
        asset = asset, assets = emptyMap(),
        releaseUrl = "https://github.com/diegonmarcos/cloudy-u-android/releases/download/latest/$asset",
        repoUrl = "", ghcrPage = "", blocked = false, kind = "lib",
    )

    @Test fun `the public release leg is first (#2504), the mesh mirror is its fallback, ghcr last`() {
        assertEquals(listOf("release", "mesh", "ghcr"), Fleet.sourceOrder)
    }

    /** #2504 the release leg of [a], as the download engine plans it. */
    private fun releaseFailure(a: Fleet.App): Throwable? = runCatching {
        com.diegonmarcos.superapp.updater.source.EngineLegs.legs(ApplicationProvider.getApplicationContext(), a)
            .first { it.name == "release" }.plan()
    }.exceptionOrNull()

    @Test fun `an unreachable release says DNS, not that the sidecar is missing (#2504)`() {
        val t = releaseFailure(app("nav", "Cloud-Nav.apk").copy(releaseUrl = "https://no-such-host.invalid/Cloud-Nav.apk"))!!
        assertEquals(DownloadFailure.Kind.DNS, DownloadFailure.kind(t))
    }

    @Test fun `a sidecar that cannot be read is not a missing one, even with a known length`() {
        // HEAD answers the length, the sidecar GET is cut: the leg must fail, never fall back to a size-only download
        val ss = ServerSocket(0)
        thread(isDaemon = true) {
            while (!ss.isClosed) runCatching {
                ss.accept().use {
                    val r = it.getInputStream().bufferedReader()
                    val first = r.readLine().orEmpty()
                    while (r.readLine()?.isNotEmpty() == true) {}
                    if (first.startsWith("HEAD")) it.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: 10\r\nConnection: close\r\n\r\n".toByteArray()); flush()
                    }
                }
            }
        }
        ss.use {
            val t = releaseFailure(app("nav", "Cloud-Nav.apk").copy(releaseUrl = "http://127.0.0.1:${it.localPort}/Cloud-Nav.apk"))
            assertTrue("$t", t is java.io.IOException)
        }
    }

    @Test fun `a download failure written by an older build does not stay on the row`() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val cache = com.diegonmarcos.superapp.updater.cache.ApkCache
        cache.note(ctx, "com.example.old", cache.STAGE_DOWNLOAD, "release: no sha256 sidecar")
        cache.note(ctx, "com.example.inst", cache.STAGE_INSTALL, "cancelled")
        assertNotNull(cache.noteOf(ctx, "com.example.old"))
        org.robolectric.Shadows.shadowOf(ctx.packageManager).getInternalMutablePackageInfo(ctx.packageName).lastUpdateTime =
            System.currentTimeMillis() + 60_000
        assertNull(cache.noteOf(ctx, "com.example.old"))
        assertNotNull("only download notes are superseded", cache.noteOf(ctx, "com.example.inst"))
    }

    @Test fun `a release without the asset says not published (#2504)`() {
        mirror(emptyMap(), mutableListOf()).use { ss ->
            val t = releaseFailure(app("nav", "Cloud-Nav.apk").copy(releaseUrl = "http://127.0.0.1:${ss.localPort}/Cloud-Nav.apk"))!!
            assertEquals(DownloadFailure.Kind.NOT_PUBLISHED, DownloadFailure.kind(t))
        }
    }

    @Test fun `a GitHub release-download URL maps onto git-proxy-api's mesh name and port`() {
        assertEquals(
            "http://git-proxy-api.mesh.diegonmarcos.com:8123/releases/diegonmarcos/cloudy-u-android/latest/assets/Cloud-Lib-Wallet.apk",
            MeshMirror.urlFor("https://github.com/diegonmarcos/cloudy-u-android/releases/download/latest/Cloud-Lib-Wallet.apk"))
        assertNull(MeshMirror.urlFor("https://example.com/a.apk"))
        assertNull(MeshMirror.urlFor(""))
    }

    @Test fun `the sidecar parses bare and sha256sum forms, and nothing else`() {
        val h = "a".repeat(64)
        assertEquals(h, MeshMirror.parseSha256(h))
        assertEquals(h, MeshMirror.parseSha256("${h.uppercase()}  Cloud-Lib-Wallet.apk\n"))
        assertNull(MeshMirror.parseSha256("not a digest"))
        assertNull(MeshMirror.parseSha256(null))
    }

    @Test fun `fetch downloads from the mirror and verifies against the mirror's sidecar`() {
        val seen = CopyOnWriteArrayList<String>()
        val p = "/releases/diegonmarcos/cloudy-u-android/latest/assets/Cloud-Lib-Mesh.apk"
        mirror(mapOf(p to (200 to apk), "$p.sha256" to (200 to "$apkSha  Cloud-Lib-Mesh.apk\n".toByteArray())), seen).use { ss ->
            MeshMirror.bases = listOf("http://127.0.0.1:${ss.localPort}")
            val got = MeshMirror.fetch(ApplicationProvider.getApplicationContext(), app("lib-mesh", "Cloud-Lib-Mesh.apk"))
            assertNotNull(got)
            assertTrue(got!!.file.readBytes().contentEquals(apk))
            assertEquals("the sidecar is read BEFORE the bytes", listOf("$p.sha256", p), seen.toList())
        }
    }

    @Test fun `origins are the declared mesh name, then oci-analytics' wg0 address`() {
        assertEquals(listOf("http://git-proxy-api.mesh.diegonmarcos.com:8123", "http://10.0.0.4:8123"), MeshMirror.bases)
    }

    @Test fun `a dead first origin falls through to the next one`() {
        val seen = CopyOnWriteArrayList<String>()
        val p = "/releases/diegonmarcos/cloudy-u-android/latest/assets/Cloud-Lib-Two.apk"
        val dead = ServerSocket(0).let { val port = it.localPort; it.close(); port }
        mirror(mapOf(p to (200 to apk), "$p.sha256" to (200 to apkSha.toByteArray())), seen).use { ss ->
            MeshMirror.bases = listOf("http://127.0.0.1:$dead", "http://127.0.0.1:${ss.localPort}")
            val got = MeshMirror.fetch(ApplicationProvider.getApplicationContext(), app("lib-two", "Cloud-Lib-Two.apk"))
            assertNotNull(got)
            assertEquals(listOf("$p.sha256", p), seen.toList())
        }
    }

    @Test fun `bytes that do not match the sidecar are refused and dropped`() {
        val p = "/releases/diegonmarcos/cloudy-u-android/latest/assets/Cloud-Lib-Bad.apk"
        mirror(mapOf(p to (200 to apk), "$p.sha256" to (200 to "b".repeat(64).toByteArray())), CopyOnWriteArrayList()).use { ss ->
            MeshMirror.bases = listOf("http://127.0.0.1:${ss.localPort}")
            val ctx = ApplicationProvider.getApplicationContext<Application>()
            try {
                MeshMirror.fetch(ctx, app("lib-bad", "Cloud-Lib-Bad.apk")); fail("must refuse")
            } catch (e: IllegalStateException) {
                assertTrue(e.message, e.message!!.contains("failed verification"))
            }
        }
    }

    @Test fun `no sidecar on the mirror means no download - never a size-only fallback`() {
        val seen = CopyOnWriteArrayList<String>()
        val p = "/releases/diegonmarcos/cloudy-u-android/latest/assets/Cloud-Lib-NoSha.apk"
        mirror(mapOf(p to (200 to apk)), seen).use { ss ->
            MeshMirror.bases = listOf("http://127.0.0.1:${ss.localPort}")
            val t = runCatching { MeshMirror.fetch(ApplicationProvider.getApplicationContext(), app("lib-nosha", "Cloud-Lib-NoSha.apk")) }
                .exceptionOrNull()
            assertNotNull(t)
            assertEquals(DownloadFailure.Kind.NOT_PUBLISHED, DownloadFailure.kind(t!!))
            assertEquals("the APK itself was never fetched", listOf("$p.sha256"), seen.toList())
        }
    }

    @Test fun `an unresolvable mesh name is reported as DNS, naming that host`() {
        MeshMirror.bases = listOf("http://git-proxy-api.invalid:8123")
        val t = runCatching { MeshMirror.fetch(ApplicationProvider.getApplicationContext(), app("lib-dns", "Cloud-Lib-Dns.apk")) }
            .exceptionOrNull()
        assertNotNull(t)
        assertEquals(DownloadFailure.Kind.DNS, DownloadFailure.kind(t!!))
        assertTrue(DownloadFailure.describe(t, "10.9.0.1"), DownloadFailure.describe(t, "10.9.0.1")
            .startsWith("DNS: cannot resolve git-proxy-api.invalid"))
    }

    @Test fun `guard - cleartext is allowed for the mesh mirror's exact name, not the whole app TLD`() {
        val f = File("src/main/res/xml/network_security_config.xml").takeIf { it.isFile } ?: return
        val s = f.readText()
        // #1093 the generated cleartext entry carries includeSubdomains="false" (exact name, never the whole .app TLD).
        assertTrue(Regex("<domain[^>]*>git-proxy-api\\.mesh\\.diegonmarcos\\.com</domain>").containsMatchIn(s))
        assertTrue(!s.contains(">app</domain>"))
    }
}
