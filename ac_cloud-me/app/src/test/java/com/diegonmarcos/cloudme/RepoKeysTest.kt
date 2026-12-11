package com.diegonmarcos.cloudme

import android.app.Application
import com.diegonmarcos.cloudme.RepoKeys.Fetched
import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.DoorReply
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.HeldRepo
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2091 P3 Repo keys: what a fetch becomes, what is handed to Cloud Drive, what the page may say, which repositories are still to clone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RepoKeysTest {
    private val pem = "-----" + "BEG" + "IN OPENSSH PRIV" + "ATE KEY-----\nabc\n-----" + "END OPENSSH PRIV" + "ATE KEY-----"
    private val page = JSONObject(BuroLlcTestData.text("data/ui/declarative/me-profile/connect/connect-keys.json").let { org.json.JSONArray(it).getJSONObject(0).toString() })

    @Test fun `the page declares one source per kind and each is a credential Cloud Me may read`() {
        val s = RepoKeys.sources(page)
        assertEquals(RepoWorkspace.KEY_KINDS.toSet(), s.map { it.kind }.toSet())
        for (x in s) {
            val e = AppCredentialsContract.entry(x.credential)
            assertNotNull("${x.credential} is not in the credential catalogue", e)
            assertTrue("${x.credential} is not granted to Cloud Me", AppCredentialsContract.PKG_ME in e!!.packages)
        }
    }

    @Test fun `a source of an unknown kind is dropped`() {
        assertTrue(RepoKeys.sources(JSONObject("""{"fetch":[{"kind":"password","credential":"a.b","label":"x"}]}""")).isEmpty())
    }

    @Test fun `only what was fetched is handed over and nothing fetched hands nothing`() {
        val h = RepoKeys.handOver(listOf(Fetched("token", "t0k", "from Cloud Account"), Fetched("deploy", "", "missing"), Fetched("ssh", pem, "from Cloud Account")), "me")!!
        assertEquals(listOf("token", "ssh"), h.kinds); assertEquals("me", h.user)
        assertNull(RepoKeys.handOver(listOf(Fetched("token", "", "missing"))))
        assertNull(RepoKeys.handOver(emptyList()))
    }

    @Test fun `no row or sentence shows a value`() {
        val f = listOf(Fetched("token", "ghp_TOPSECRET", "from Cloud Account"), Fetched("deploy", "", "Deploy key is not set"))
        val shown = f.flatMap { it.row("L") } + RepoKeys.summary(f, null) + RepoKeys.summary(f, DoorReply.ok("stored: token")) + RepoKeys.summary(f, DoorReply.no("Cloud Drive is too old")) + f.toString()
        assertTrue(shown.none { it.contains("ghp_TOPSECRET") })
        assertEquals(listOf("L", "held", "from Cloud Account"), f[0].row("L")); assertEquals("missing", f[1].row("L")[1])
    }

    @Test fun `the summary says what happened`() {
        val none = listOf(Fetched("token", "", "x"))
        assertTrue(RepoKeys.summary(none, null).contains("No key is filed"))
        val got = listOf(Fetched("token", "t", "x"))
        assertTrue(RepoKeys.summary(got, null).contains("not yet handed"))
        assertTrue(RepoKeys.summary(got, DoorReply.ok("stored: token")).startsWith("Handed to Cloud Drive"))
        assertTrue(RepoKeys.summary(got, DoorReply.no("why")).contains("did not take"))
    }

    @Test fun `the repositories still to clone are the missing ones when Drive holds keys`() {
        val held = listOf(HeldRepo("a", cloned = true, keys = true), HeldRepo("b", cloned = false, keys = true), HeldRepo("c", cloned = false, keys = false))
        assertEquals(listOf("b"), RepoKeys.toClone(held))
        assertFalse(RepoKeys.toClone(emptyList()).isNotEmpty())
    }
}
