package com.diegonmarcos.cloudme

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature

/**
 * #2172 the private Cloud Me sections READ the cloned repo: a pack read from a fixture repo tree through the door gives the SAME datasets (so the same fields on every page) as the
 * signed online pack of the same files; when the repo is not on the phone the online copy shows with a note that says so and where to clone it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BuroRepoSource2172Test {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val signer: KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private fun decl() = CloudMeRepos.parse(JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONObject("cloud_me_repos").toString())
    @Before fun setUp() { File(ctx.filesDir, "buro-packs").deleteRecursively(); CloudMeRepos.install(decl()) }

    private val vaultwarden = """{"folders":[{"id":"f1","name":"Web"}],"items":[{"id":"i1","type":1,"name":"Example","login":{"username":"me","password":"x"}}]}"""
    private val cards = """[{"label":"Visa","last4":"4242"}]"""
    private val ids = """{"passport":{"number":"X1"}}"""
    private val configs = """{"version":3,"hosts":[{"id":"a","name":"alpha"}]}"""

    /** The fixture trees: the repo as Cloud Drive holds it, packs.json of the repo (the bake tool's input) and its source files. */
    private fun buroTree() = mapOf(
        "Buro/Packs/packs.json" to """{"schemaVersion":1,"packs":[{"id":"me-secrets","encrypt":true,"sources":[{"name":"vaultwarden","file":"Identity/Bitwarden/export.json"}]},
            {"id":"me-iddd","encrypt":true,"sources":[{"name":"cards","file":"Identity/Payment/cards.json"},{"name":"ids","file":"Identity/IDs/ids.json"}]}]}""")
    private fun vaultTree() = mapOf(
        "Identity/Bitwarden/export.json" to vaultwarden, "Identity/Payment/cards.json" to cards, "Identity/IDs/ids.json" to ids)
    private fun configsTree() = mapOf("buro-pack/packs.json" to """{"schemaVersion":1,"packs":[{"id":"me-configs","encrypt":false,"sources":[{"name":"configs","file":"configs.json"}]}]}""", "configs.json" to configs)

    private class Door(val repos: Map<String, Map<String, String>>, val problem: String = "") : RepoDoorSource {
        override fun locate(names: List<String>): Pair<String?, String> = names.firstOrNull { it in repos }?.let { "/fx/$it" to "" } ?: (null to problem.ifBlank { "${names.first()} is not on this phone" })
        override fun read(path: String, rel: String): RepoWorkspace.DoorReply = repos[path.removePrefix("/fx/")]?.get(rel)?.let { RepoWorkspace.DoorReply.ok(it) } ?: RepoWorkspace.DoorReply.no("no such file")
    }
    private fun role(r: String) = CloudMeRepos.role(decl(), r)!!
    private fun doorWith(role: String, tree: Map<String, String>) =
        Door(mapOf(role(role).repo to tree) + if (role == "vault") mapOf(role("buro").repo to buroTree()) else emptyMap())

    private fun sqlite(datasets: Map<String, String>): ByteArray {
        val f = File.createTempFile("pk-", ".sqlite", ctx.cacheDir); f.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(f, null)
        db.execSQL("CREATE TABLE dataset(name TEXT PRIMARY KEY, json TEXT, sha256 TEXT)"); db.execSQL("CREATE TABLE _meta(k TEXT PRIMARY KEY, v TEXT)")
        datasets.forEach { (n, j) -> db.execSQL("INSERT INTO dataset VALUES(?,?,?)", arrayOf(n, j, BuroPacks.sha256B64(j.toByteArray()))) }
        db.execSQL("INSERT INTO _meta VALUES('schemaVersion', '1')"); db.close()
        return f.readBytes().also { f.delete() }
    }
    private fun bundle(id: String, datasets: Map<String, String>): BuroBundle {
        val served = sqlite(datasets)
        val sig = Signature.getInstance("Ed25519").run { initSign(signer.private); update(served); Base64.encodeToString(sign(), Base64.NO_WRAP) }
        return BuroBundle(served, sig, JSONObject().put("id", id).put("schemaVersion", 1).put("encrypted", false).put("sha256", BuroPacks.sha256B64(served)).put("sigAlg", "ed25519").toString().toByteArray())
    }
    private fun online(pack: String, datasets: Map<String, String>) =
        BuroPackLoader(Base64.encodeToString(signer.public.encoded, Base64.NO_WRAP), { "tok" }, { _, _, _ -> bundle(pack, datasets) }, { null })

    private fun fromRepo(pack: String, roleName: String, tree: Map<String, String>): BuroState.Ready =
        (BuroRepoSource { doorWith(roleName, tree) }.attempt(ctx, pack) as BuroRepoSource.Attempt.Ok).state

    @Test fun `Vault Secrets and ID read the same datasets from the repo tree as from the signed pack`() {
        for ((pack, ds) in listOf("me-secrets" to mapOf("vaultwarden" to vaultwarden), "me-iddd" to mapOf("cards" to cards, "ids" to ids))) {
            val repo = fromRepo(pack, "vault", vaultTree())
            val pk = online(pack, ds).load(ctx, pack) as BuroState.Ready
            assertEquals("$pack datasets", pk.datasets, repo.datasets)
            assertEquals("$pack json", pk.json, repo.json)
            assertTrue(repo.fromRepo); assertFalse(pk.fromRepo)
            assertTrue(repo.note, repo.note.contains(role("vault").repo))
        }
        // the Secrets table is drawn from `json`: same input, same rows
        assertEquals(VaultwardenMapping.folders(vaultwarden), VaultwardenMapping.folders(fromRepo("me-secrets", "vault", vaultTree()).json))
    }

    @Test fun `Configs and Buro's sources (configs and data) read the same datasets from the repo tree as from the pack`() {
        val c = fromRepo("me-configs", "configs", configsTree())
        assertEquals((online("me-configs", mapOf("configs" to configs)).load(ctx, "me-configs") as BuroState.Ready).datasets, c.datasets)
        val dataTree = mapOf("buro-pack/packs.json" to """{"packs":[{"id":"me-financial","sources":[{"name":"accounts","file":"fin/accounts.json"},{"name":"flows","file":"fin/flows.json"}]}]}""", "fin/accounts.json" to "[1]", "fin/flows.json" to """{"a":2}""")
        val d = fromRepo("me-financial", "data", dataTree)
        assertEquals((online("me-financial", mapOf("accounts" to "[1]", "flows" to """{"a":2}""")).load(ctx, "me-financial") as BuroState.Ready).json, d.json)
    }

    @Test fun `a repo that is not on the phone falls back to the online copy and says so, with where to clone it`() {
        val src = BuroRepoFirst(BuroRepoSource { Door(emptyMap()) }, online("me-configs", mapOf("configs" to configs)))
        val s = src.load(ctx, "me-configs") as BuroState.Ready
        assertEquals(configs, s.json); assertFalse(s.fromRepo)
        assertTrue(s.note, s.note.startsWith("Repo not on this phone") && s.note.contains("showing the online copy") && s.note.contains("Clone it in Profile > Repos > Cloud Me"))
    }

    @Test fun `with no repo and no sign-in the page says to clone, an unreadable file never half-shows`() {
        val signedOut = BuroRepoFirst(BuroRepoSource { Door(emptyMap(), "Cloud Drive is not installed") }, BuroSource { _, _ -> BuroState.SignedOut }).load(ctx, "me-secrets")
        assertTrue(signedOut.toString(), signedOut is BuroState.NoAccess && signedOut.reason.contains("Cloud Drive is not installed") && signedOut.reason.contains("Clone it in Profile > Repos"))
        val broken = vaultTree() - "Identity/Payment/cards.json"
        assertTrue(BuroRepoSource { doorWith("vault", broken) }.attempt(ctx, "me-iddd") is BuroRepoSource.Attempt.Missing)
        assertTrue(BuroRepoSource { doorWith("vault", vaultTree() + ("Identity/IDs/ids.json" to "not json {")) }.attempt(ctx, "me-iddd") is BuroRepoSource.Attempt.Missing)
        assertTrue(BuroRepoSource { doorWith("vault", emptyMap()) }.attempt(ctx, "me-secrets") is BuroRepoSource.Attempt.Missing)
    }

    @Test fun `the repo name comes from the declaration, so a rename is its one-line change, and the target name is found too`() {
        val ui = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONObject("cloud_me_repos")
        for (i in 0 until ui.getJSONArray("roles").length()) ui.getJSONArray("roles").getJSONObject(i).let { if (it.getString("role") == "vault") it.put("repo", it.getString("target")) }
        CloudMeRepos.install(CloudMeRepos.parse(ui.toString()))
        assertEquals("cloud-me_vault", BuroPacks.repoOf("me-secrets"))
        assertEquals(vaultwarden, (BuroRepoSource { Door(mapOf("cloud-me_vault" to vaultTree(), "cloud-me_buro" to buroTree())) }.attempt(ctx, "me-secrets") as BuroRepoSource.Attempt.Ok).state.json)
    }

    @Test fun `the Vault packs are declared in the Buro repo, without it the Vault clone alone is not read`() {
        assertEquals("cloud-me_buro", role("buro").repo)
        val alone = BuroRepoSource { Door(mapOf(role("vault").repo to vaultTree())) }.attempt(ctx, "me-secrets") as BuroRepoSource.Attempt.Missing
        assertTrue(alone.reason, alone.reason.contains("cloud-me_buro"))
    }

    @Test fun `an unknown pack is not read`() {
        assertTrue(BuroRepoSource { Door(emptyMap()) }.attempt(ctx, "nope") is BuroRepoSource.Attempt.Missing)
    }
}
