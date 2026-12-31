package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.FleetDown
import com.diegonmarcos.cloudc3.pages.ContainersModel
import com.diegonmarcos.cloudc3.pages.DeployBins
import com.diegonmarcos.cloudc3.pages.DeploysModel
import com.diegonmarcos.cloudc3.pages.FleetModel
import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresHostApi
import com.diegonmarcos.cloudc3.pages.StoresPipeline

/** #2481 seeded sources of the Deploys tests and screenshots: a VM with three declared containers, two phones' reports, a release of each binary kind. */
object Deploys2481Fixture {
    const val NOW = 1_797_507_000_000L
    private val nowS = NOW / 1000
    private val vm = StoresPipeline.Host("oci-apps", "oci-apps", StoresPipeline.HostKind.VM)

    private fun entry(name: String, vararg extra: Pair<String, String>) = ContainersModel.Entry(name, name, "app", "Infra Apps", "Ops-Observability", "",
        "ghcr.io/diegonmarcos/$name:latest", "oci-apps", "$name.mesh", 80, false, "http", "", "", "dir_$name", "", "", "", extra.toList())

    private val catalog = ContainersModel.Catalog(emptyList(), listOf(entry("alpha", "run_class" to "always", "mem_limit" to "512M"), entry("beta", "run_class" to "always"), entry("gone", "run_class" to "always")), "abc1234")

    private val installed = """{"host":"oci-apps","read":true,"host_disk_used_bytes":10000000000,"host_disk_total_bytes":23200000000,"host_mem_used_bytes":1,"host_mem_total_bytes":2,
        "images":[],"items":[{"name":"alpha","service":"alpha","declared":true,"state":"running","status":"Up 3 hours (healthy)","image":"ghcr.io/diegonmarcos/alpha:latest","mem_bytes":1000000,"volume_bytes":7000,"image_bytes":1050000000},
        {"name":"beta","service":"beta","declared":true,"state":"exited","status":"Exited (0) 2 days ago","image":"ghcr.io/diegonmarcos/beta:latest"},
        {"name":"gone","service":"gone","declared":true,"state":"declared, not present","status":"","image":"ghcr.io/diegonmarcos/gone:latest"}]}"""

    private val history = """{"host":"oci-apps","items":[{"at":${nowS - 3600},"source":"deploy","item":"alpha","what":"pull","ok":true,"detail":""},{"at":${nowS - 7200},"source":"deploy","item":"beta","what":"pull","ok":false,"detail":"pull failed"}]}"""

    fun containerReads() = mapOf(StoresBoard.installed("oci-apps") to StoresBoard.Read(installed, NOW), StoresBoard.DEPLOYS to StoresBoard.Read("[]", NOW),
        StoresBoard.hostHistory("oci-apps") to StoresBoard.Read(history, NOW))

    fun input(): DeploysModel.Input {
        val reads = containerReads()
        val held = emptyMap<String, FleetDown.Lifecycle>()
        val old = StoresBoard.deploysBoard(listOf(vm), catalog.entries.map { StoresPipeline.Decl(it.name, it.image, it.host, it.role) }, null, reads, emptyMap(), "k", NOW, held)
        return DeploysModel.Input(catalog, listOf(vm), listOf(FleetModel.Vm("oci-A1", "oci-apps", "oci", "eu", "A1.Flex", null, 4, 24, 100, "arm64", null, null, null, null, "apps")),
            mapOf("oci-apps" to StoresHostApi.parseInstalled(installed)!!), emptyMap(), emptyMap(), old, null as ShipProgress.Feed?, emptyMap(), held, { "Cloudy-C3" }, "Cloudy-C3", NOW)
    }

    const val SHA = "0123456789abcdef0123456789abcdef01234567"

    private fun asset(name: String, size: Long) = """{"name":"$name","size":$size,"digest":"sha256:${"ab".repeat(32)}","updated_at":"2026-12-14T10:00:00Z","browser_download_url":"https://example.invalid/$name"}"""

    private fun release(tag: String, assets: List<String>) = """[{"tag_name":"$tag","published_at":"2026-12-14T10:00:00Z","html_url":"https://example.invalid/$tag","target_commitish":"main","assets":[${assets.joinToString(",")}]}]"""

    private fun phone(installedCode: Int) = """{"schema":1,"host":"a37","generated_at":${NOW},"heartbeat_s":600,"check":{"state":"ok"},"apps":[{"id":"cloud-c3","name":"Cloud C3","package":"x.c3",
        "built":{"version_code":20,"version_name":"2.0"},"installed":{"version_code":$installedCode,"version_name":"1.9"},"fetch":{"state":"ok"},"download":{"state":"none"},"install":{"state":"installed"},"verify":{"state":"ok","installed_version_code":$installedCode,"built_version_code":20}}]}"""

    fun binReads(installedCode: Int = 19): Map<String, StoresBoard.Read> = mapOf(
        DeployBins.Kind.APK.releasesKey("cloudy-u-android") to StoresBoard.Read(release("latest", listOf(asset("Cloud-C3.apk", 48_000_000), asset("Cloud-C3-x86_64.apk", 52_000_000), asset("Cloud-C3.apk.source", 80))), NOW),
        StoresBoard.releasesAll("cloud-me-pub-stack") to StoresBoard.Read(release("c3-store-app-f9ff1ece9bca", listOf(asset("c3-store_0.1.0_amd64.deb", 9_000_000))), NOW),
        StoresBoard.sidecar("https://example.invalid/Cloud-C3.apk.source") to StoresBoard.Read("https://example.invalid\n$SHA\n", NOW),
        StoresBoard.ghRuns("cloudy-u-android") to StoresBoard.Read("""{"workflow_runs":[{"id":555,"run_number":7,"name":"Ship","status":"completed","conclusion":"success","head_sha":"$SHA","html_url":"https://example.invalid/run/555","path":".github/workflows/ship-cloud-c3.yml","run_started_at":"2026-12-14T09:00:00Z"}]}""", NOW),
        StoresBoard.PHONES to StoresBoard.Read(kotlinx.serialization.json.JsonObject(mapOf("a37" to kotlinx.serialization.json.JsonPrimitive(phone(installedCode)))).toString(), NOW),
    )
}
