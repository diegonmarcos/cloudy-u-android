package com.diegonmarcos.cloudme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * #1951 the background gate's free storage (FreeSpace): a store directory that does not exist yet (a fresh install) is measured on its nearest existing
 * ancestor, never as 0 bytes. `File.usableSpace` of the missing directory was 0, the gate closed as low-storage and the start-up job skipped
 * (walks 48999539495 / 49207229473). Pure JVM.
 */
class FreeSpace1951Test {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `a store directory that does not exist yet is measured on its parent volume, not as 0`() {
        val parent = tmp.newFolder("cache")
        val store = java.io.File(parent, "lnktree-cache")
        assertTrue(!store.exists())
        assertEquals(0L, store.usableSpace)   // the cause: java.io.File answers 0 for a missing path
        assertTrue(FreeSpace.of(store) > 0L)
        assertEquals(parent.usableSpace.toDouble(), FreeSpace.of(store).toDouble(), 64.0 * 1024 * 1024)
    }

    @Test fun `a deeper missing path and an existing store are both measured`() {
        val root = tmp.newFolder("c")
        assertTrue(FreeSpace.of(java.io.File(root, "a/b/lnktree-cache")) > 0L)
        val store = java.io.File(root, "lnktree-cache").apply { mkdirs() }
        assertEquals(store.usableSpace.toDouble(), FreeSpace.of(store).toDouble(), 64.0 * 1024 * 1024)
    }

    @Test fun `the gate reads the parent volume, so a fresh install with space is not low-storage`() {
        val store = java.io.File(tmp.newFolder("cache"), "lnktree-cache")
        val min = 1024L * 1024 * 1024   // build.json background.min_free_mb 1024
        // the old reading closed the gate on every fresh install; the new one only when the volume really has less than min_free_mb
        assertTrue(store.usableSpace < min)
        assertEquals(store.parentFile!!.usableSpace >= min, FreeSpace.of(store) >= min)
    }
}
