package com.diegonmarcos.clouddrive.workspace

import com.diegonmarcos.clouddrive.Declarations.RepoSotEntry
import com.diegonmarcos.clouddrive.workspace.DoorKeys.Way
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.HeldRepo
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.KeysHandOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2091 P3 the keys door: what a hand-over may carry, which repositories Drive holds, when a clone may start, how it authenticates, and that no value ever shows. */
class DoorKeysTest {
    private fun e(name: String, github: String = name, pending: Boolean = false) = RepoSotEntry(name, github, true, pending)
    private val pem = "-----" + "BEG" + "IN OPENSSH PRIV" + "ATE KEY-----\nabc\n-----" + "END OPENSSH PRIV" + "ATE KEY-----"

    @Test fun `Drive holds the cloud-me family, not archived, not pending`() {
        val l = listOf(e("cloud-me-pvt-vault"), e("cloud-me-pvt-configs"), e("cloud-me-pvt-data", pending = true), e("z-archived_cloud-me-old", "z-archived_cloud-me-old"), e("cloudy-u-android"))
        assertEquals(listOf("cloud-me-pvt-configs", "cloud-me-pvt-vault"), DoorKeys.held(l))
    }

    @Test fun `a hand-over needs at least one kind and an ssh kind must be a private key`() {
        assertNull(KeysHandOver.parse("""{"v":1}"""))
        assertNull(KeysHandOver.parse("not json"))
        assertEquals(listOf("token"), KeysHandOver.parse("""{"v":1,"token":"t"}""")!!.kinds)
        assertEquals(listOf("token", "deploy", "ssh"), KeysHandOver(token = "t", user = "", deploy = pem, ssh = pem).kinds)
        assertTrue(RepoWorkspace.keysRefusal("""{"v":1,"ssh":"just text"}""").isNotEmpty())
        assertTrue(RepoWorkspace.keysRefusal("""{"v":1,"token":"t"}""").isEmpty())
        assertTrue(RepoWorkspace.keysRefusal("").isNotEmpty())
        assertTrue(RepoWorkspace.keysRefusal("""{"v":1,"token":"${"x".repeat(RepoWorkspace.KEYS_MAX_BYTES)}"}""").isNotEmpty())
    }

    @Test fun `a clone starts only for a held, absent repository with keys`() {
        val held = listOf("cloud-me-pvt-vault")
        assertEquals("", DoorKeys.cloneRefusal("cloud-me-pvt-vault", held, emptySet(), listOf("token")))
        assertTrue(DoorKeys.cloneRefusal("cloud-me-pvt-vault", held, emptySet(), emptyList()).contains("no keys"))
        assertTrue(DoorKeys.cloneRefusal("other", held, emptySet(), listOf("token")).contains("not a repository Cloud Drive holds"))
        assertTrue(DoorKeys.cloneRefusal("cloud-me-pvt-vault", held, setOf("cloud-me-pvt-vault"), listOf("token")).contains("already cloned"))
        assertTrue(DoorKeys.cloneRefusal("../x", held, emptySet(), listOf("token")).isNotEmpty())
        assertTrue(DoorKeys.cloneRefusal(null, held, emptySet(), listOf("token")).isNotEmpty())
    }

    @Test fun `the forge token goes first, then the deploy key, then the owner's ssh key`() {
        assertEquals(Way.HTTPS_TOKEN, DoorKeys.wayOf(listOf("token", "deploy", "ssh")))
        assertEquals(Way.SSH_DEPLOY, DoorKeys.wayOf(listOf("deploy", "ssh")))
        assertEquals(Way.SSH_OWNER, DoorKeys.wayOf(listOf("ssh")))
        assertEquals(Way.NONE, DoorKeys.wayOf(emptyList()))
    }

    @Test fun `no reply names a key value`() {
        val k = KeysHandOver(token = "ghp_SECRETVALUE", user = "u", deploy = pem, ssh = "")
        val r = DoorKeys.handReply(k.kinds)
        assertFalse(r.text.contains("ghp_SECRETVALUE")); assertFalse(r.text.contains("PRIVATE KEY"))
        assertEquals("stored: token, deploy", r.text)
        for (reason in listOf(RepoWorkspace.keysRefusal(k.json().replace("PRIVATE KEY", "x")), DoorKeys.cloneRefusal("cloud-me-pvt-vault", listOf("cloud-me-pvt-vault"), emptySet(), emptyList())))
            assertFalse(reason.contains("ghp_SECRETVALUE"))
    }

    @Test fun `a held-repo row survives the binder`() {
        val h = HeldRepo("cloud-me-pvt-vault", cloned = false, keys = true)
        assertEquals(h, HeldRepo.decode(h.encode()))
        assertNull(HeldRepo.decode("a\tb"))
        assertNull(HeldRepo.decode("../x\t1\t1"))
    }
}
