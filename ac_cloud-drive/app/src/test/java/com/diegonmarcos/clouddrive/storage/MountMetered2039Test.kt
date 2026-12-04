package com.diegonmarcos.clouddrive.storage

import com.diegonmarcos.superapp.core.BackgroundNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2039 item 2: a Drive mount (rclone mount in the Termux guest, or the WebDAV serve) does no read-ahead and no read-cache fill
 * on a metered network. The choice is BackgroundNet job mount-read-ahead (never on metered), asked at each mount / serve start.
 */
class MountMetered2039Test {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "build.json").isFile && File(it, "app").isDirectory }
    private val dir = "app/src/main/java/com/diegonmarcos/clouddrive/storage"
    private val rc = FuseWire.Spec("gd", FuseWire.Kind.RCLONE, "gdrive:Docs", "/root/mnt/gd", "full")

    @Test fun unmeteredMountsKeepTheirFlags() {
        assertEquals(listOf("--vfs-cache-mode", "full"), FuseWire.vfsFlags("full", metered = false))
        val s = FuseWire.mountScript(rc)
        assertTrue(s, "--vfs-cache-mode full --daemon" in s && "--vfs-read-ahead" !in s && "--buffer-size" !in s)
    }

    @Test fun meteredMountsReadOnlyWhatIsAskedFor() {
        for (mode in FuseWire.CACHE_MODES) {
            val f = FuseWire.vfsFlags(mode, metered = true)
            assertEquals(mode, if (mode == "full") "writes" else mode, f[1])
            assertTrue(mode, f.containsAll(listOf("--vfs-read-ahead", "0", "--buffer-size", "0")))
        }
        val m = FuseWire.mountScript(rc, metered = true)
        assertTrue(m, "--vfs-cache-mode writes --vfs-read-ahead 0 --buffer-size 0 --daemon" in m)
        val w = FuseWire.serveScript("gd", "gdrive:", 8181, "full", metered = true)
        assertTrue(w, "--vfs-cache-mode writes --vfs-read-ahead 0 --buffer-size 0 --log-file" in w)
    }

    @Test fun theJobIsDeclaredNeverOnMetered() {
        val job = BackgroundNet.job(StorageCoordinator.JOB_MOUNT_READ_AHEAD)
        assertNotNull("mount-read-ahead missing from BG_NET_JOBS", job)
        assertEquals(BackgroundNet.Metered.NEVER, job!!.metered)
        assertFalse(BackgroundNet.decide(job, job.id, BackgroundNet.Net.METERED, false, 0, 0).allowed)
        assertTrue(BackgroundNet.decide(job, job.id, BackgroundNet.Net.UNMETERED, false, 0, 0).allowed)
    }

    /** The three start paths ask BackgroundNet; checked over the source, and each planted defect must break the check. */
    private fun wiring(sc: String, ops: String): List<String> {
        val bad = mutableListOf<String>()
        if ("!BackgroundNet.admit(ctx, JOB_MOUNT_READ_AHEAD, userInitiated = false).allowed" !in sc) bad += "the metered question is not BackgroundNet's"
        if ("FuseWire.mountScript(spec, withKey = withKey, metered = meteredNoFill())" !in sc) bad += "the FUSE mount ignores the network"
        if ("spec.cacheMode, metered = meteredNoFill())" !in sc) bad += "the guest serve ignores the network"
        if ("metered = meteredNoFill())" !in sc.substringAfter("fun serve(name: String")) bad += "the engine serve ignores the network"
        if ("+ FuseWire.vfsFlags(cacheMode, metered)" !in ops) bad += "the engine serve builds its own flags"
        return bad
    }

    @Test fun everyStartPathAsksTheNetworkAndThePlantedDefectsAreCaught() {
        val sc = File(root, "$dir/StorageCoordinator.kt").readText()
        val ops = File(root, "$dir/RcloneConfigOps.kt").readText()
        assertEquals(emptyList<String>(), wiring(sc, ops))
        val mutants = listOf(
            "!BackgroundNet.admit(ctx, JOB_MOUNT_READ_AHEAD, userInitiated = false).allowed" to "false",
            "FuseWire.mountScript(spec, withKey = withKey, metered = meteredNoFill())" to "FuseWire.mountScript(spec, withKey = withKey)",
            "spec.cacheMode, metered = meteredNoFill())" to "spec.cacheMode)",
        )
        for ((from, to) in mutants) {
            assertTrue(from, from in sc)
            assertTrue("planted defect survived: $from", wiring(sc.replaceFirst(from, to), ops).isNotEmpty())
        }
        assertTrue("planted defect survived: engine flags", wiring(sc, ops.replaceFirst("+ FuseWire.vfsFlags(cacheMode, metered)", "+ listOf(\"--vfs-cache-mode\", cacheMode)")).isNotEmpty())
        // the pure rule's own mutants
        assertFalse("read-ahead left on", FuseWire.vfsFlags("full", true).let { "--vfs-read-ahead" !in it })
    }
}
