package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.C3Bearer
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** #2210 the public c3-pvt route needs the fleet bearer: the Dagu sign-in first, else the fleet.bearer secret behind the grant (requested through libs:perms), declared in the app's perms. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class C3BearerTest {
    private val original = C3Bearer.reader
    @After fun restore() { C3Bearer.reader = original }

    @Test fun `without a Dagu sign-in the bearer is the fleet bearer from the door`() {
        C3Bearer.reader = { "fleet-token" }
        assertEquals("fleet-token", C3Bearer.token(RuntimeEnvironment.getApplication()))
    }

    @Test fun `no sign-in anywhere is an empty bearer, never a made-up one`() {
        C3Bearer.reader = { "" }
        assertEquals("", C3Bearer.token(RuntimeEnvironment.getApplication()))
    }

    @Test fun `the app declares the fleet bearer grant and asks for it through GrantRetry`() {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        assertTrue("perms.grants names fleet.bearer, and fleet.endpoints for the transport of the log upload", File(dir, "build.json").readText().contains("\"grants\": [\"cred.*\", \"fleet.bearer\", \"fleet.endpoints\"]"))
        val src = File(dir, "app/src/main/java/com/diegonmarcos/cloudc3/cloud/C3Bearer.kt").src().readText()
        assertTrue(src.contains("GrantRetry.ensureBundle(ctx, GRANT)") && src.contains("const val GRANT = \"fleet.bearer\""))
    }
}
