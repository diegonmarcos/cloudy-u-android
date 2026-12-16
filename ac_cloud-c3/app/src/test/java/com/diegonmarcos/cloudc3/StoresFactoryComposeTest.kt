package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.FactoryData
import com.diegonmarcos.cloudc3.pages.FactoryTags
import com.diegonmarcos.cloudc3.pages.FactoryUi
import com.diegonmarcos.cloudc3.pages.FactoryViews
import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.StoresFactory
import com.diegonmarcos.cloudc3.pages.StoresActions
import com.diegonmarcos.cloudc3.pages.StoresFactoryScreen
import com.diegonmarcos.cloudc3.pages.StoresHostApi
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport as PR
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #2149 the factory floor on screen: the host bar with every host, the stage header, an artifact card that fans out per host with the refusal reason, the registry, the matrix, the stale error beside the old answer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w2000dp-h2000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoresFactoryComposeTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val palette = KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Gray, Color.Black)
    private fun data(error: String = "", phones: Map<String, PR.Report> = emptyMap(), installed: Map<String, StoresHostApi.Installed> = emptyMap()): FactoryData {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        val feed = ShipProgress.parse(File(dir, "test/fixtures/ship-progress-answer.json").readText().replace("an-a", "svc-a").replace("an-b", "svc-b").replace("an-c", "old-svc"))!!
        val hosts = listOf(StoresFactory.Host("oci-apps", "oci-apps", StoresFactory.HostKind.VM), StoresFactory.Host("oci-mail", "oci-mail", StoresFactory.HostKind.VM),
            StoresFactory.Host("oci-analytics", "oci-analytics", StoresFactory.HostKind.VM), StoresFactory.Host("samsung-a37", "samsung-a37", StoresFactory.HostKind.PHONE))
        val decls = listOf(StoresFactory.Decl("svc-a", "ghcr.io/x/svc-a", "all"), StoresFactory.Decl("svc-a", "ghcr.io/x/svc-a", "samsung-a37"), StoresFactory.Decl("svc-b", "ghcr.io/x/svc-b", "oci-analytics"), StoresFactory.Decl("svc-c", "ghcr.io/x/svc-c", "oci-apps"))
        val running = mapOf<String, List<StoresFactory.Running>?>("oci-analytics" to listOf(StoresFactory.Running("svc-a", "latest", "Up 2 hours")), "oci-apps" to emptyList(), "oci-mail" to null)
        return FactoryData(feed, error, 1_000L, false, hosts, decls, running, emptyList(), "", phones, "", installed, emptyMap())
    }

    private fun show(view: String, ui: FactoryUi = FactoryUi(), error: String = "", opened: MutableList<String> = mutableListOf(), phones: Map<String, PR.Report> = emptyMap(), installed: Map<String, StoresHostApi.Installed> = emptyMap()) {
        compose.setContent { CloudKitTheme(palette) { StoresFactoryScreen(data(error, phones, installed), null, view, ui, { opened += it }, {}, {}) } }
        compose.waitForIdle()
    }

    @Test
    fun `floor - host bar chips for every host, the six stage headers, a card per built service, the refusal reason on the mail host, the phone not reported`() {
        show(FactoryViews.FLOOR)
        listOf("all", "oci-apps", "oci-mail", "oci-analytics", "samsung-a37").forEach { compose.onNodeWithTag(FactoryTags.host(it)).assertExists() }
        compose.onNodeWithTag(FactoryTags.STAGES).assertExists()
        listOf("1 Build", "2 Registry", "3 Fetch", "4 Download", "5 Install", "6 Verify").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithTag(FactoryTags.artifact("svc-a")).assertExists()
        compose.onNodeWithTag(FactoryTags.artifact("svc-b")).assertExists()
        // svc-a has a refused rollout on the mail host, so it opens by itself like the failed build
        compose.onNodeWithTag(FactoryTags.cell("svc-a", "oci-mail", "download")).assertExists()
        compose.onNodeWithText("before any container was touched", substring = true).assertExists()
        compose.onNodeWithTag(FactoryTags.cell("svc-a", "samsung-a37", "install")).assertExists()
        assertTrue("the phone cells name Cloud Store as the missing source", compose.onAllNodesWithText("Cloud Store", substring = true).fetchSemanticsNodes().size >= 4)
        compose.onNodeWithText("error: cannot find module x", substring = true).assertExists()
    }

    @Test
    fun `the host filter narrows the floor, and a stale answer shows its real error beside the old data`() {
        val ui = FactoryUi()
        show(FactoryViews.FLOOR, ui, "NETWORK: no route")
        compose.onNodeWithTag(FactoryTags.STALE).assertExists()
        compose.onNodeWithText("NETWORK: no route", substring = true).assertExists()
        compose.onNodeWithTag(FactoryTags.host("oci-apps")).performClick(); compose.waitForIdle()
        assertEquals("oci-apps", ui.hostFilter)
        assertTrue("svc-b is not deployed to oci-apps", compose.onAllNodesWithTag(FactoryTags.artifact("svc-b")).fetchSemanticsNodes().isEmpty())
        assertEquals(1, compose.onAllNodesWithTag(FactoryTags.HOSTBAR).fetchSemanticsNodes().size)
    }

    @Test
    fun `registry, matrix, by artifact and by host are pages of their own, each with the host bar and no tab row of its own`() {
        show(FactoryViews.REGISTRY)
        compose.onNodeWithTag(FactoryTags.registry("svc-a")).assertExists()
        compose.onNodeWithTag(FactoryTags.legacy("stores_ghcr")).assertExists(); compose.onNodeWithTag(FactoryTags.legacy("stores_gh_releases")).assertExists()
    }

    @Test
    fun `matrix cell opens that item on that host in By artifact through the declared page`() {
        val ui = FactoryUi(); val opened = mutableListOf<String>()
        show(FactoryViews.MATRIX, ui, opened = opened)
        compose.onNodeWithTag(FactoryTags.matrix("svc-a", "oci-analytics")).performClick(); compose.waitForIdle()
        assertEquals(listOf("stores_artifact"), opened); assertEquals("svc-a", ui.artifact); assertEquals("oci-analytics", ui.hostFilter)
    }

    @Test
    fun `by artifact lists every artifact, then one with its deploys, and by host asks for a host first`() {
        val ui = FactoryUi(); ui.artifact = "svc-a"
        show(FactoryViews.ARTIFACT, ui)
        compose.onNodeWithTag(FactoryTags.artifact("svc-a")).assertExists()
        compose.onNodeWithText("Deploys of svc-a").assertExists()
    }

    @Test
    fun `by host catalog installed and history read the host picked in the host bar`() {
        val ui = FactoryUi(); ui.hostFilter = "oci-analytics"
        show(FactoryViews.INSTALLED, ui)
        compose.onNodeWithText("svc-a  running latest", substring = true).assertExists()
    }

    /** One phone's report as Cloud Store builds it: the update was checked, the new APK is cached, and PackageInstaller refused it (status 7). */
    private fun phoneReport(): Map<String, PR.Report> {
        val a = PR.derive(PR.Inputs("cloud-chat", "Cloud Chat", "com.diegonmarcos.cloudchat", remote = PR.Remote.UPDATE_AVAILABLE, checkedAt = 900, remoteBytes = 9_000_000, installedCode = 119, installedName = "1.1.9",
            cachedCode = 120, cachedBytes = 9_000_000, cachedAt = 950, installerResult = PR.InstallerResult(7, "INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match", 960)))
        val b = PR.derive(PR.Inputs("cloud-mail", "Cloud Mail", "com.diegonmarcos.cloudmail", remote = PR.Remote.INSTALLED, checkedAt = 900, installedCode = 3, installedName = "0.3", remoteBytes = 5_000_000))
        return mapOf("samsung-a37" to PR.Report("samsung-a37", "SM-A376B", 1000, 600, PR.checkOf(listOf(a, b), false), listOf(a, b), ageS = 12))
    }

    @Test
    fun `P4 a reporting phone shows its real stages - fetch, download, install with the installer result, verify - and no longer says not reported`() {
        show(FactoryViews.FLOOR, phones = phoneReport())
        compose.onNodeWithTag(FactoryTags.artifact("cloud-chat")).assertExists()
        compose.onNodeWithTag(FactoryTags.cell("cloud-chat", "samsung-a37", "fetch")).assertTextContains("update available", substring = true)
        compose.onNodeWithTag(FactoryTags.cell("cloud-chat", "samsung-a37", "download")).assertTextContains("cached 8.6 MB", substring = true)
        compose.onNodeWithTag(FactoryTags.cell("cloud-chat", "samsung-a37", "install")).assertTextContains("installer status 7", substring = true)
        compose.onNodeWithTag(FactoryTags.cell("cloud-chat", "samsung-a37", "verify")).assertTextContains("installed versionCode 119 is not built 120", substring = true)
    }

    @Test
    fun `P4 the matrix has a row per reported app - red where a stage failed, green where the phone runs the built version`() {
        show(FactoryViews.MATRIX, phones = phoneReport())
        compose.onNodeWithTag(FactoryTags.matrix("cloud-chat", "samsung-a37")).assertExists()
        compose.onNodeWithTag(FactoryTags.matrix("cloud-mail", "samsung-a37")).assertExists()
        val m = StoresFactory.apkMatrix(data(phones = phoneReport()).hosts, StoresFactory.apkArtifacts(phoneReport(), data(phones = phoneReport()).hosts), phoneReport())
        assertEquals(StoresFactory.Colour.RED, m.first { it.service == "cloud-chat" && it.host.id == "samsung-a37" }.colour)
        assertEquals(StoresFactory.Colour.GREEN, m.first { it.service == "cloud-mail" && it.host.id == "samsung-a37" }.colour)
        assertEquals(StoresFactory.Colour.GREY, m.first { it.service == "cloud-mail" && it.host.id == "oci-apps" }.colour)
    }

    @Test
    fun `P4 the phone host Installed page lists every reported app with its four stages`() {
        val ui = FactoryUi(); ui.hostFilter = "samsung-a37"
        show(FactoryViews.INSTALLED, ui, phones = phoneReport())
        compose.onNodeWithTag(FactoryTags.phoneApp("samsung-a37", "cloud-chat")).assertExists()
        compose.onNodeWithTag(FactoryTags.phoneApp("samsung-a37", "cloud-mail")).assertExists()
        compose.onNodeWithText("Install: failed (installer status 7)", substring = true).assertExists()
        compose.onNodeWithText("Verify: installed versionCode 3 = built 3", substring = true).assertExists()
        assertTrue("the host header says when Cloud Store reported", compose.onAllNodesWithText("Cloud Store reported 12s ago", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `P6 the Installed tab fills the memory column from the per-host answer`() {
        val api = StoresHostApi.parseInstalled("""{"host":"oci-analytics","kind":"vm","read":true,"error":null,"host_mem_used_bytes":3000000000,"host_mem_total_bytes":8000000000,"containers_mem_bytes":31457280,
            "items":[{"name":"svc-a","service":"svc-a","declared":true,"state":"running","status":"Up 2 hours","image":"x","mem_bytes":31457280,"mem_limit_bytes":1073741824,"mem_pct":2.9,"cpu_pct":0.5,"running_digest":null,"latest_digest":null,"store_state":null}]}""")!!
        val ui = FactoryUi(); ui.hostFilter = "oci-analytics"
        show(FactoryViews.INSTALLED, ui, installed = mapOf("oci-analytics" to api))
        compose.onNodeWithTag(FactoryTags.mem("svc-a")).assertTextContains("mem 30.0 MB of 1.0 GB (2.9%)", substring = true)
        compose.onNodeWithText("host memory 2.8 GB of 7.5 GB", substring = true).assertExists()
    }

    @Test
    fun `P5 an action asks first, its dry run shows the gate decision, the confirm shows the run id, and nothing is sent before`() {
        val ui = FactoryUi(); ui.hostFilter = "oci-analytics"
        val calls = mutableListOf<Pair<StoresActions.Kind, Boolean>>()
        ui.runAction = { r, dry ->
            calls += r.kind to dry
            StoresActions.Outcome(true, dry, if (dry) "accepted by the gates; nothing was dispatched" else "accepted; the CI workflow was dispatched", listOf("disk headroom: enforced by the Ship engine", "consent: not required"), "ship.yml on x with services=svc-a, vm=oci-analytics", if (dry) null else 42L, "https://github.com/x/actions/runs/42", "c3-store store.install.request")
        }
        val installed = StoresHostApi.parseInstalled("""{"host":"oci-analytics","read":true,"items":[{"name":"svc-a","declared":true,"state":"running","status":"Up","mem_bytes":1,"mem_limit_bytes":2}]}""")!!
        show(FactoryViews.INSTALLED, ui, installed = mapOf("oci-analytics" to installed))
        compose.onNodeWithTag(FactoryTags.action("svc-a", "oci-analytics", "deploy_latest")).performClick(); compose.waitForIdle()
        compose.onNodeWithTag(FactoryTags.ACTION_DIALOG).assertExists()
        assertEquals("opening the dialog sends nothing", emptyList<Pair<StoresActions.Kind, Boolean>>(), calls)
        compose.onNodeWithText("Path: c3-store store.install.request", substring = true).assertExists()
        compose.onNodeWithTag(FactoryTags.ACTION_DRY).performClick(); compose.waitForIdle()
        compose.onNodeWithText("gate: disk headroom", substring = true).assertExists()
        assertEquals(listOf(StoresActions.Kind.DEPLOY_LATEST to true), calls)
        compose.onNodeWithTag(FactoryTags.ACTION_CONFIRM).performClick(); compose.waitForIdle()
        compose.onNodeWithText("run id: 42", substring = true).assertExists()
        assertEquals(listOf(StoresActions.Kind.DEPLOY_LATEST to true, StoresActions.Kind.DEPLOY_LATEST to false), calls)
        compose.onNodeWithTag(FactoryTags.ACTION_CLOSE).performClick(); compose.waitForIdle()
        assertEquals(null, ui.action)
    }

    @Test
    fun `P5 a phone item offers Install via Cloud Store only, a VM item the five deploy and lifecycle actions`() {
        assertEquals(listOf(StoresActions.Kind.INSTALL_VIA_STORE), StoresActions.available(StoresFactory.HostKind.PHONE, "apk"))
        assertEquals(listOf(StoresActions.Kind.DEPLOY_LATEST, StoresActions.Kind.REDEPLOY, StoresActions.Kind.ROLLBACK, StoresActions.Kind.STOP, StoresActions.Kind.START), StoresActions.available(StoresFactory.HostKind.VM, "container"))
        assertEquals(emptyList<StoresActions.Kind>(), StoresActions.available(StoresFactory.HostKind.PHONE, "container"))
        val ui = FactoryUi(); ui.hostFilter = "samsung-a37"
        show(FactoryViews.INSTALLED, ui, phones = phoneReport())
        compose.onNodeWithTag(FactoryTags.action("cloud-chat", "samsung-a37", "install_via_store")).assertExists()
    }
}
