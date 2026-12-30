package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.FleetDown
import com.diegonmarcos.cloudc3.pages.StoresBoard.Fact
import com.diegonmarcos.cloudc3.pages.StoresBoard.Line
import com.diegonmarcos.cloudc3.pages.StoresBoard.Section
import com.diegonmarcos.cloudc3.pages.StoresBoard.Tone
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport as PR
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * #2459 Cloud C3 > Stores > Deploys, the pure half: the pages Declared and Deployed. Both list the same [Item]s in the same order: every declared
 * container per host, each VM's OS ("Terraform") and home-manager ("Flakes"), the phones and their apps, and (Deployed) whatever runs undeclared.
 *
 * They replace the former Deploys and Drift pages: every item's detail carries the facts and sections of the row those pages showed for it
 * ([StoresBoard.deploysBoard]), and Declared lists every deploy event, so nothing those pages showed is lost (DeploysModelTest holds it).
 * A value no source gave reads "not available: <why>"; nothing is estimated.
 */
object DeploysModel {
    enum class Page(val id: String, val title: String) { DECLARED("declared", "Declared"), DEPLOYED("deployed", "Deployed") }
    enum class Kind { CONTAINER, UNDECLARED, TERRAFORM, FLAKES, PHONE, APP, EVENT, WEB }

    val VIEWS = listOf("category" to "Per Category", "host" to "Per Host", "repo" to "Per Repo")

    data class Cell(val text: String, val tone: Tone = Tone.NONE)
    data class Col(val id: String, val label: String, val width: Int)

    val DECLARED_COLS = listOf(
        Col("class", "Class", 78), Col("host", "Host", 84), Col("ram", "RAM limit", 62), Col("image", "Image", 62), Col("data", "Data", 62),
        Col("idle", "Idle after", 62), Col("deploy", "Last deploy", 100), Col("deployed", "Deployed?", 110),
    )
    val DEPLOYED_COLS = listOf(
        Col("class", "Class", 78), Col("state", "State \u00B7 health", 120), Col("host", "Host", 84), Col("ram", "RAM", 56), Col("cpu", "CPU", 46),
        Col("up", "Up / idle", 84), Col("uptodate", "Up to date", 150), Col("drift", "Drift", 180),
    )
    /** #2464 the columns every kind (containers, webapps) carries on both pages; a page adds those its own list above lacks, then url1..urlN. */
    val SHARED_COLS = listOf(
        Col("dstate", "Declared state", 100), Col("live", "Live state", 84), Col("drift", "Drift", 180), Col("kind", "Kind", 92), Col("framework", "Framework", 130),
        Col("repo", "Repo / path", 190), Col("mesh", "IP:Port mesh", 150), Col("public", "IP:Port public", 150), Col("ram", "RAM", 56), Col("data", "Data", 62),
        Col("image", "Size", 62), Col("writable", "Writable", 70), Col("role", "Role", 70), Col("disk", "Disk total", 70), Col("cpulim", "CPU limit", 62), Col("deploy", "Last deploy", 100),
    )
    fun columns(page: Page, urls: Int = 1): List<Col> {
        val base = if (page == Page.DECLARED) DECLARED_COLS else DEPLOYED_COLS
        return base + SHARED_COLS.filter { c -> base.none { it.id == c.id } } + (1..urls.coerceAtLeast(1)).map { Col("url$it", "url$it", 170) }
    }
    fun urlCount(items: List<Item>) = (items.maxOfOrNull { it.urls.size } ?: 0).coerceAtLeast(1)
    fun na2(why: String) = "n/a: $why"

    /** Every column filled: a kind that has no such value says why, it never drops the column. */
    fun complete(page: Page, items: List<Item>): List<Item> {
        val cols = columns(page, urlCount(items))
        return items.map { item ->
            val why = when (item.kind) { Kind.TERRAFORM, Kind.FLAKES -> "a VM"; Kind.PHONE, Kind.APP -> "a phone app"; Kind.EVENT -> "a deploy event"; Kind.WEB -> "not applicable to a web build"; else -> "not declared" }
            val cells = LinkedHashMap(item.cells)
            val added = mutableListOf<String>()
            cols.forEach { c ->
                if (c.id !in cells) {
                    val text = if (c.id.startsWith("url")) item.urls.getOrNull(c.id.drop(3).toInt() - 1) ?: na2(if (item.urls.isEmpty()) "no route" else "no further route") else na2(why)
                    cells[c.id] = Cell(text); added += text
                }
            }
            item.copy(cells = cells, search = (item.search + " " + added.filterNot { it.startsWith("n/a") }.joinToString(" ")).lowercase())
        }
    }

    const val UNASSIGNED = "(unassigned)"
    const val NOT_DECLARED_OS = "not declared"
    const val NOT_DEPLOYED = "NOT DEPLOYED"
    const val NOT_DECLARED = "DRIFT: not declared"
    const val MATCHES = "matches"
    private fun na(why: String) = "not available: $why"
    private const val NO_CLASS = "no run_class declared (#2460)"
    private const val NO_REQUESTS = "no last-request time from the waker (#2460)"

    /** run_class (#2460) -> the Class column. */
    fun classLabel(runClass: String): String = when (runClass) { "always" -> "ALWAYS"; "idle_disk" -> "IDLE\u00B7DISK"; "idle_pull" -> "IDLE\u00B7PULL"; else -> "" }
    private val CLASS_GROUPS = listOf("ALWAYS" to "Always on", "IDLE\u00B7DISK" to "Idle on disk", "IDLE\u00B7PULL" to "Idle to download", "" to "Class not declared")

    /** What the waker (#2460) says of one container, when the API answer carries it: state and the last request (epoch seconds). */
    data class Waker(val state: String, val lastRequestAt: Long?)

    fun wakers(installedBody: String?): Map<String, Waker> = StoresBoard.obj(installedBody)?.let { o ->
        (o["items"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { i ->
            val name = (i["name"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val st = (i["waker_state"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            val at = (i["last_request_at"] as? JsonPrimitive)?.content?.toLongOrNull()
            if (st.isBlank() && at == null) null else name to Waker(st, at)
        }.toMap()
    }.orEmpty()

    data class Input(
        val catalog: ContainersModel.Catalog,
        val hosts: List<StoresPipeline.Host>,
        /** The declared VMs of the fleet slice, what the Terraform rows declare. */
        val vms: List<FleetModel.Vm>,
        val installed: Map<String, StoresHostApi.Installed>,
        /** VM id -> why its /installed read failed. */
        val errors: Map<String, String>,
        val wakers: Map<String, Waker>,
        /** The board the former Deploys page drew, built from the same reads. */
        val old: StoresBoard.Board,
        val feed: ShipProgress.Feed?,
        val phones: Map<String, PR.Report>,
        val lifecycle: Map<String, FleetDown.Lifecycle>,
        val projectOf: (ContainersModel.Entry) -> String,
        /** The project the VM rows sit under. */
        val infraProject: String,
        val now: Long,
        /** The group the Projects page draws a container in (Cat1). */
        val groupOf: (ContainersModel.Entry) -> String = { it.group },
        /** #2482 the category tree the Per Category path follows below the group; empty = the category text split at its dash. */
        val tree: CategoryTree = CategoryTree.EMPTY,
    )

    data class Item(
        val key: String, val name: String, val kind: Kind, val host: String, val runClass: String,
        /** Project, group, then every level of the category tree (#2482): the Per Category path. */
        val path: List<String>,
        val cells: Map<String, Cell>, val flags: Set<String>, val tone: Tone, val detail: StoresBoard.Row, val search: String,
        val urls: List<String> = emptyList(),
        /** #2466 the map's numbers: "disk" bytes, "ram" bytes, "cpu" cores (Declared) or percent (Deployed); absent = no source. */
        val metrics: Map<String, Double> = emptyMap(),
        val repo: String = "",
        /** #2481 the deploys of this item (epoch seconds to tone), what the sparkline and the age filter read. */
        val history: List<Pair<Long, Tone>> = emptyList(),
        /** #2483 "host|image" of a container whose image size is known: rows with the same value share one image on disk. */
        val imageRef: String = "",
    ) {
        fun text(col: String): String = cells[col]?.text.orEmpty()
    }

    // ── text ─────────────────────────────────────────────────────────────────

    /** 7K, 223M, 1.05G. */
    fun bytes(b: Long?): String = when {
        b == null -> "-"
        b <= 0 -> "0"
        b < 1_000_000 -> "${(b + 500) / 1000}K"
        b < 1_000_000_000 -> "${(b + 500_000) / 1_000_000}M"
        else -> { val h = (b + 5_000_000) / 10_000_000; "${h / 100}.${(h % 100).toString().padStart(2, '0')}G" }
    }

    /** "512M", "2G" -> bytes; null when it is not a size. */
    fun limitBytes(s: String): Long? {
        val m = Regex("^\\s*([0-9.]+)\\s*([kKmMgG])i?[bB]?\\s*$").find(s) ?: return null
        val v = m.groupValues[1].toDoubleOrNull() ?: return null
        return (v * when (m.groupValues[2].lowercase()) { "k" -> 1e3; "m" -> 1e6; else -> 1e9 }).toLong()
    }

    fun age(nowS: Long, atS: Long?): String {
        if (atS == null || atS <= 0) return ""
        val d = (nowS - atS).coerceAtLeast(0)
        return when { d < 3600 -> "${d / 60} m"; d < 48 * 3600 -> "${d / 3600} h"; else -> "${d / 86_400} d" }
    }

    /** Seconds in a docker status ("Up 3 days (healthy)", "Exited (0) 42 minutes ago"); null when it names no span. */
    fun statusSpan(status: String): Long? {
        val m = Regex("(\\d+|About an?|Less than a) (second|minute|hour|day|week|month|year)").find(status) ?: return null
        val n = m.groupValues[1].toLongOrNull() ?: 1
        return n * when (m.groupValues[2]) { "second" -> 1L; "minute" -> 60L; "hour" -> 3600L; "day" -> 86_400L; "week" -> 604_800L; "month" -> 2_592_000L; else -> 31_536_000L }
    }

    private fun span(s: Long?): String = when { s == null -> "-"; s < 3600 -> "${s / 60} m"; s < 48 * 3600 -> "${s / 3600} h"; else -> "${s / 86_400} d" }

    private fun short(sha: String) = sha.take(7)

    /** Category "Ops-Observability" -> Cat2 "Ops", Cat3 "Observability". */
    private fun cats(tree: CategoryTree, name: String, project: String, group: String, category: String): List<String> {
        // #2482 the tree's own levels below its root and group; project and group stay the two top levels
        tree.path(name, category).drop(2).takeIf { it.isNotEmpty() }?.let { return listOf(project, group).map { l -> l.ifBlank { UNASSIGNED } } + it }
        val at = if (category.startsWith("Net-Routing")) -1 else category.indexOf('-')
        return listOf(project, group, if (at > 0) category.take(at) else category, if (at > 0) category.substring(at + 1) else "").map { it.ifBlank { UNASSIGNED } }
    }

    private fun path(vararg p: String) = p.filter { it.isNotBlank() }

    // ── items ────────────────────────────────────────────────────────────────

    fun items(page: Page, i: Input): List<Item> {
        val nowS = i.now / 1000
        val oldRows = i.old.rows.associateBy { it.id }
        val events = i.old.rows.filter { it.state.startsWith("event") }
        val vmHosts = i.hosts.filter { it.kind == StoresPipeline.HostKind.VM }
        val containers = i.catalog.entries.filter { it.role != "repo" }
        val imageUsers = containers.filter { it.image.isNotBlank() }.groupingBy { it.image }.eachCount()
        val consumers = containers.flatMap { e -> fact(e, "depends_on").split(", ").filter { it.isNotBlank() }.map { d -> (e.service to d) to e.name } }.groupBy({ it.first }, { it.second })
        val used = mutableSetOf<String>()
        val out = mutableListOf<Item>()

        fun item(
            key: String, name: String, kind: Kind, host: String, runClass: String, path: List<String>, cells: Map<String, Cell>, flags: Set<String>,
            facts: List<Fact>, sections: List<Section> = emptyList(), url: String = "", meta: Map<String, String> = emptyMap(), extraSearch: String = "",
            urls: List<String> = emptyList(), metrics: Map<String, Double> = emptyMap(), repo: String = "", history: List<Pair<Long, Tone>> = emptyList(), imageRef: String = "",
        ) {
            val old = oldRows[key]?.also { used.add(key) }
            val tone = cells.values.map { it.tone }.let { t -> if (Tone.BAD in t) Tone.BAD else if (Tone.WARN in t) Tone.WARN else if (Tone.OK in t) Tone.OK else Tone.NONE }
            // the former Deploys / Drift row's facts stay, after this page's own; a key both carry keeps both values
            val detail = StoresBoard.Row(
                key, host, cells[if (page == Page.DECLARED) "deployed" else "drift"]?.text.orEmpty(), tone, name, old?.reason ?: facts.firstOrNull()?.value.orEmpty(), old?.metric.orEmpty(),
                facts = (facts + old?.facts.orEmpty()).distinct(), sections = sections + old?.sections.orEmpty(), url = url.ifBlank { old?.url.orEmpty() }, meta = old?.meta.orEmpty() + meta,
            )
            out += Item(key, name, kind, host, runClass, path, cells, flags, tone, detail, (listOf(name, host, extraSearch) + path + cells.values.map { it.text } + urls).joinToString(" ").lowercase(), urls, metrics, repo, (history + listOfNotNull(old?.atS?.takeIf { it > 0 }?.let { it to tone })).distinctBy { it.first }, imageRef)
        }

        fun eventRows(host: String, names: Set<String>?) = events.filter { it.meta["host"].let { h -> h == host || h == "deploy log" } && (names == null || it.title.substringBefore("  ").trim() in names) }
            .take(if (names == null) 100 else 10)
        fun historyOf(host: String, names: Set<String>?) = eventRows(host, names).filter { it.atS > 0 }.map { it.atS to it.tone }

        fun eventsOf(host: String, names: Set<String>?) = eventRows(host, names).map { Line(it.tone, "${StoresBoard.dateTime(it.atS)}  ${it.title}  ${it.reason.take(90)}") }

        // ── containers, per targeted host
        for (e in containers) {
            val targets = vmHosts.filter { StoresPipeline.targets(StoresPipeline.Decl(e.name, e.image, e.host, e.role), it) }.map { it to it.label }.ifEmpty { listOf(null to e.host.ifBlank { "no host" }) }
            for ((h, label) in targets) {
                val hid = h?.id ?: label
                val inst = h?.let { i.installed[it.id] }
                val read = inst?.read == true
                val why = if (h == null) "$label is not a probed VM" else i.errors[h.id] ?: inst?.error?.takeIf { it.isNotBlank() } ?: "host not read"
                val box = inst?.items?.firstOrNull { it.name == e.name }
                val present = read && box != null && !box.state.contains("not present")
                val runClass = fact(e, "run_class")
                val cls = classLabel(runClass)
                val idleMin = fact(e, "idle_after_min").toLongOrNull() ?: 30L
                val running = box?.state == "running"
                val lc = i.lifecycle[e.name]
                val svc = e.service.ifBlank { e.name }
                val deploy = lastDeploy(i, h, svc, e.name, oldRows["svc:$hid:${e.name}"])
                val cells = linkedMapOf<String, Cell>()
                cells["class"] = if (cls.isNotEmpty()) Cell(cls + if (e.category == "Dev-Builders") " \u00B7 CI" else "") else Cell(na(NO_CLASS))
                cells["host"] = Cell(label)
                val flags = mutableSetOf<String>()
                when (cls) { "ALWAYS" -> flags += "always"; "IDLE\u00B7DISK" -> flags += "idle_disk"; "IDLE\u00B7PULL" -> flags += "idle_pull"; else -> flags += "noclass" }
                if (e.category == "Dev-Builders") flags += "ci"
                val w = i.wakers[e.name]
                val unhealthy = box != null && (box.status.contains("unhealthy", true) || box.status.startsWith("Restarting", true))
                // a class only _shared/run-classes.json names is not rolled out: nothing stops that container, so a stopped one is not "idle ok"
                val rolledOut = fact(e, "run_class_source") != "run-classes.json"
                val idleClass = rolledOut && cls.startsWith("IDLE")
                val imageThere = e.image.isNotBlank() && inst?.images.orEmpty().any { it == e.image || it == "${e.image}:latest" }
                cells["dstate"] = Cell(when (cls) { "ALWAYS" -> "always on"; "IDLE\u00B7DISK" -> "idle on disk"; "IDLE\u00B7PULL" -> "idle to download"; else -> "no class declared" })
                cells["live"] = when {
                    !read -> Cell(na(why))
                    !present -> Cell("absent", if (idleClass || lc != null) Tone.NONE else Tone.BAD)
                    unhealthy -> Cell("unhealthy", Tone.BAD)
                    running -> Cell("running", Tone.OK)
                    else -> Cell("stopped", if (idleClass || lc != null) Tone.NONE else Tone.BAD)
                }
                val drift: Pair<String, Tone> = when {
                    !read -> na(why) to Tone.NONE
                    running && unhealthy -> "DRIFT: unhealthy" to Tone.BAD
                    running && idleClass && w?.lastRequestAt == null -> na(NO_REQUESTS) to Tone.NONE
                    running && idleClass && nowS - w!!.lastRequestAt!! > idleMin * 60 -> "DRIFT: idle class running" to Tone.BAD
                    running -> MATCHES to Tone.OK
                    idleClass && cls == "IDLE\u00B7PULL" && imageThere -> "DRIFT: image present, should be absent" to Tone.BAD
                    idleClass -> MATCHES to Tone.OK
                    lc != null -> "$MATCHES (held: ${lc.kind.replace('_', ' ')})" to Tone.NONE
                    cls == "ALWAYS" -> "DRIFT: always-on stopped" to Tone.BAD
                    present -> "DRIFT: declared, not running" to Tone.BAD
                    else -> "DRIFT: declared, no container" to Tone.BAD
                }
                if (drift.first.startsWith("DRIFT")) flags += "drift"
                cells["drift"] = Cell(drift.first, drift.second)
                val img = box?.imageBytes ?: i.installed.values.firstNotNullOfOrNull { n -> n.items.firstOrNull { it.image == e.image && it.imageBytes != null }?.imageBytes }
                val size = Cell(if (img != null) bytes(img) + (if ((imageUsers[e.image] ?: 0) > 1) "*" else "") else na(if (read) "image not on the host" else why))
                val data = Cell(if (box?.volumeBytes != null) bytes(box.volumeBytes) else na(if (present) "docker gave no volume size" else if (read) "no container on the host" else why))
                if (page == Page.DECLARED) {
                    cells["ram"] = Cell(fact(e, "mem_limit").ifBlank { na("no mem_limit declared") })
                    cells["image"] = size
                    cells["data"] = data
                    cells["idle"] = Cell(if (cls == "ALWAYS") "\u2014" else if (cls.isEmpty()) na(NO_CLASS) else "$idleMin min")
                    cells["deploy"] = Cell(deploy)
                    cells["deployed"] = when { present -> Cell("deployed", Tone.OK); read -> { flags += "not_deployed"; Cell(NOT_DEPLOYED, Tone.WARN) }; else -> Cell(na(why)) }
                } else {
                    cells["state"] = when {
                        !read -> Cell(na(why))
                        !present -> { flags += "absent"; Cell(if (idleClass) "absent (idle)" else "absent", if (idleClass || lc != null) Tone.NONE else Tone.BAD) }
                        unhealthy -> { flags += "unhealthy"; Cell(box!!.status.lowercase(), Tone.BAD) }
                        running -> { flags += "running"; Cell(if (box!!.status.contains("(healthy)")) "healthy" else if (box.status.contains("starting")) "starting" else "running", Tone.OK) }
                        else -> { flags += "idle"; Cell(if (idleClass) "idle ok" else if (lc != null) "held" else "stopped", if (idleClass || lc != null) Tone.NONE else Tone.BAD) }
                    }
                    cells["ram"] = Cell(if (!read) "-" else if (running) bytes(box?.memBytes) else "0")
                    cells["cpu"] = Cell(box?.cpuPct?.let { "$it%" } ?: "\u2014")
                    val since = box?.let { statusSpan(it.status) }
                    cells["up"] = Cell(when {
                        running && w?.lastRequestAt != null && idleClass -> "req ${age(nowS, w.lastRequestAt)} ago"
                        running -> span(since)
                        present -> "idle ${span(since)}"
                        else -> "\u2014"
                    })
                    cells["image"] = size
                    cells["data"] = data
                    cells["deploy"] = Cell(deploy)
                    cells["uptodate"] = upToDate(i, e, box, svc, why, read, oldRows["svc:$hid:${e.name}"], nowS)
                    if (cells["uptodate"]!!.text.startsWith("OUTDATED")) flags += "outdated"
                }
                val disk = if (img == null && box?.volumeBytes == null) null else (img ?: 0L) + (box?.writableBytes ?: 0L) + (box?.volumeBytes ?: 0L)
                cells["writable"] = Cell(box?.writableBytes?.let { bytes(it) } ?: na2(if (read) "docker gave no writable size" else why))
                cells["role"] = Cell(role(e.image, e.name, e.dbEngine))
                val cpus = fact(e, "cpus").toDoubleOrNull()
                cells["disk"] = Cell(disk?.let { bytes(it) } ?: na2(if (read) "not on the host" else why))
                cells["cpulim"] = Cell(cpus?.toString() ?: na2("no cpus declared"))
                cells["kind"] = Cell("Container")
                cells["framework"] = Cell(fact(e, "framework").ifBlank { e.dbEngine }.ifBlank { na2("no framework declared") })
                cells["repo"] = Cell(if (e.folder.isBlank()) na2("no folder declared") else "cloudy-u-containers / ${e.folder}")
                val meshRoute = if (e.dns.isBlank()) "" else e.dns + (e.port?.let { ":$it" } ?: "")
                cells["mesh"] = Cell(meshRoute.ifBlank { na2("no mesh route declared") })
                cells["public"] = Cell(if (e.publicUrl.isBlank()) na2("no public route") else e.publicUrl.substringBefore('/') + ":443")
                val routes = listOf(e.publicUrl, meshRoute).filter { it.isNotBlank() }
                val metrics = buildMap<String, Double> {
                    disk?.let { put("disk", it.toDouble()) }
                    img?.let { put("image", it.toDouble()) }
                    (if (page == Page.DECLARED) limitBytes(fact(e, "mem_limit")) else if (running) box?.memBytes else 0L.takeIf { read })?.let { put("ram", it.toDouble()) }
                    (if (page == Page.DECLARED) cpus else box?.cpuPct)?.let { put("cpu", it) }
                }
                val facts = listOfNotNull(
                    Fact("Service", svc), Fact("VM", label),
                    cls.takeIf { it.isNotEmpty() }?.let { Fact("Run class", it + if (fact(e, "run_class_source") == "run-classes.json") " (declared in run-classes.json, not rolled out)" else "") }, Fact("Image", e.image.ifBlank { na("no image declared") }),
                    Fact("Volumes", fact(e, "volumes").ifBlank { "none declared" }),
                    Fact("Mesh route", if (e.dns.isBlank()) "none declared" else e.dns + (e.port?.let { ":$it" } ?: "")),
                    Fact("Public route", e.publicUrl.ifBlank { "none declared" }),
                    Fact("Backup", fact(e, "backup").ifBlank { "none declared" }),
                    Fact("Depends on", fact(e, "depends_on").ifBlank { "none declared" }),
                    Fact("Used by", (consumers[svc to e.name].orEmpty() + consumers[svc to e.role].orEmpty()).distinct().joinToString(", ").ifBlank { "no declared consumer" }),
                    lc?.let { Fact("Lifecycle", "${it.kind.replace('_', ' ')}: ${it.reason}") },
                    Fact("Waker", i.wakers[e.name]?.let { w -> "${w.state.ifBlank { "-" }}, last request ${w.lastRequestAt?.let { StoresBoard.dateTime(it) } ?: "-"}" } ?: na("the waker (#2460) reports no state")),
                    Fact("Last deploy", deploy),
                    box?.let { Fact("Docker", "${it.state} ${it.status}".trim()) },
                    box?.runningDigest?.takeIf { it.isNotBlank() }?.let { Fact("Running digest", it) },
                    box?.latestDigest?.takeIf { it.isNotBlank() }?.let { Fact("Registry digest", it) },
                    box?.latestNote?.takeIf { it.isNotBlank() }?.let { Fact("Registry note", it) },
                )
                val history = eventsOf(label, setOf(svc, e.name))
                item(
                    "svc:$hid:${e.name}", e.name, Kind.CONTAINER, label, cls, cats(i.tree, e.name, i.projectOf(e), i.groupOf(e), e.category), cells, flags, facts,
                    listOf(Section("Deploy history", history.ifEmpty { listOf(Line(Tone.NONE, na("no deploy of this service in the deploy log or the host history"))) })),
                    url = if (e.folder.isBlank()) "" else "https://github.com/${StoresBoard.OWNER}/cloudy-u-containers/blob/main/${e.folder}/build.json",
                    meta = mapOf("hostId" to hid, "hostLabel" to label, "hostKind" to StoresPipeline.HostKind.VM.name, "item" to svc, "kind" to "container", "container" to e.name),
                    extraSearch = "${e.image} ${fact(e, "volumes")} ${e.category}", urls = routes, metrics = metrics, repo = "cloudy-u-containers", history = historyOf(label, setOf(svc, e.name)),
                    imageRef = if (img == null) "" else "$hid|${e.image}",
                )
            }
        }

        // ── running and not declared (Deployed only; Declared keeps their former rows in the detail of the Flakes row)
        for (h in vmHosts) {
            val inst = i.installed[h.id] ?: continue
            val declaredHere = containers.filter { StoresPipeline.targets(StoresPipeline.Decl(it.name, it.image, it.host, it.role), h) }.map { it.name }.toSet()
            for (b in inst.items.filter { it.name !in declaredHere && !it.state.contains("not present") }) {
                if (page == Page.DECLARED) continue
                val running = b.state == "running"
                // #2482 named by the tree (kept outside every build.json, or a throwaway job): placed, not flagged
                val known = i.tree.undeclared(b.name, h.ids, b.image)
                val knownAs = if (known?.name == b.name) "declared external" else "declared job"
                item(
                    "svc:${h.id}:${b.name}", b.name, Kind.UNDECLARED, h.label, if (known == null) "NONE" else "", if (known == null) path("Not declared") else listOf(i.infraProject) + i.tree.labels(known.node).drop(1),
                    linkedMapOf(
                        "class" to if (known == null) Cell("NONE", Tone.BAD) else Cell(na(NO_CLASS)), "state" to Cell(b.state, if (known == null) Tone.BAD else Tone.NONE), "host" to Cell(h.label), "ram" to Cell(bytes(b.memBytes)),
                        "cpu" to Cell(b.cpuPct?.let { "$it%" } ?: "\u2014"), "up" to Cell(span(statusSpan(b.status))),
                        "uptodate" to Cell(na("not declared: nothing to compare with")), "drift" to if (known == null) Cell(NOT_DECLARED, Tone.BAD) else Cell(knownAs),
                        "dstate" to if (known == null) Cell("not declared", Tone.BAD) else Cell(knownAs), "live" to Cell(if (running) "running" else "stopped"), "kind" to Cell("Container"),
                        "repo" to Cell(na2(if (known == null) "not declared in any repo" else "$knownAs, no repo folder")), "framework" to Cell(na2("not declared")),
                        "disk" to Cell(if (b.imageBytes == null && b.volumeBytes == null) na2("docker gave no size") else bytes((b.imageBytes ?: 0L) + (b.writableBytes ?: 0L) + (b.volumeBytes ?: 0L))),
                        "image" to Cell(b.imageBytes?.let { bytes(it) } ?: na2("docker gave no size")), "writable" to Cell(b.writableBytes?.let { bytes(it) } ?: na2("docker gave no writable size")),
                        "role" to Cell(role(b.image, b.name)),
                    ),
                    setOfNotNull("drift".takeIf { known == null }, "not_declared".takeIf { known == null }, if (running) "running" else "idle"),
                    listOf(Fact("Image", b.image), Fact("Docker", "${b.state} ${b.status}".trim())),
                    meta = mapOf("hostId" to h.id, "hostLabel" to h.label, "hostKind" to h.kind.name, "item" to b.name, "kind" to "container", "container" to b.name),
                    extraSearch = b.image,
                    metrics = buildMap<String, Double> {
                        if (b.imageBytes != null || b.volumeBytes != null) put("disk", ((b.imageBytes ?: 0L) + (b.writableBytes ?: 0L) + (b.volumeBytes ?: 0L)).toDouble())
                        b.imageBytes?.let { put("image", it.toDouble()) }
                        b.memBytes?.let { put("ram", it.toDouble()) }
                        b.cpuPct?.let { put("cpu", it) }
                    },
                    imageRef = if (b.imageBytes == null) "" else "${h.id}|${b.image}",
                )
            }
        }

        // ── each VM's OS (Terraform) and home-manager (Flakes)
        for (h in vmHosts) {
            val inst = i.installed[h.id]
            val read = inst?.read == true
            val why = i.errors[h.id] ?: inst?.error?.takeIf { it.isNotBlank() } ?: "host not read"
            val vm = i.vms.firstOrNull { it.alias in h.ids || it.id in h.ids }
            val os = inst?.os
            val tfd = inst?.tf
            val hm = inst?.hm
            val vmPath = path(i.infraProject, "Infra Apps", "VM")
            val meta = mapOf("hostId" to h.id, "hostLabel" to h.label)
            val noOs = na(if (read) "the API did not report it" else why)

            // the image family / name, not its whole resource path
            val declaredOs = tfd?.let { it.image.substringAfterLast('/').ifBlank { NOT_DECLARED_OS } } ?: noOs
            val applied = tfd?.appliedAt?.let { "${age(nowS, it)} \u00B7 apply" } ?: tfd?.let { it.note.takeIf { n -> n.startsWith("last apply not read") }?.let(::na) ?: NOT_DECLARED_OS } ?: noOs
            val tf = linkedMapOf("class" to Cell("VM"), "host" to Cell(h.label))
            val tfFlags = mutableSetOf("vm")
            val archDrift = vm?.arch != null && os != null && os.uname.isNotBlank() && !os.uname.endsWith(vm.arch) && !(vm.arch == "arm64" && os.uname.endsWith("aarch64"))
            if (page == Page.DECLARED) {
                tf["ram"] = Cell(vm?.ramGb?.let { "${it}G" } ?: na("no VM declaration"))
                tf["image"] = Cell(declaredOs + (vm?.size?.let { " \u00B7 $it" } ?: ""))
                tf["data"] = Cell(vm?.diskGb?.takeIf { it > 0 }?.let { "${it}G" } ?: na("no disk size declared"))
                tf["idle"] = Cell("\u2014")
                tf["deploy"] = Cell(applied)
                tf["deployed"] = if (read) Cell("deployed", Tone.OK) else Cell(na(why))
            } else {
                tf["state"] = if (os != null && os.release.isNotBlank()) Cell("${os.release} \u00B7 ${os.uname}", Tone.OK) else Cell(noOs)
                tf["ram"] = Cell(bytes(inst?.hostMemUsed))
                tf["cpu"] = Cell("\u2014")
                tf["up"] = Cell(span(os?.uptimeS))
                tf["uptodate"] = Cell(na("a VM has no built artifact"))
                tf["drift"] = when { !read -> Cell(na(why)); archDrift -> { tfFlags += "drift"; Cell("DRIFT: arch is not ${vm?.arch}", Tone.BAD) }; os == null || vm?.arch == null -> Cell(noOs); else -> Cell(MATCHES, Tone.OK) }
                if (read) tfFlags += "running"
            }
            item(
                "tf:${h.id}", "Terraform \u00B7 ${h.label}", Kind.TERRAFORM, h.label, "VM", vmPath, tf, tfFlags,
                listOf(
                    Fact("Provider", vm?.provider ?: na("no VM declaration")), Fact("Region", vm?.region ?: "-"), Fact("Shape", vm?.size ?: "-"),
                    Fact("vCPU", vm?.cpu?.toString() ?: "-"), Fact("RAM", vm?.ramGb?.let { "$it GB" } ?: "-"), Fact("Disk", vm?.diskGb?.takeIf { it > 0 }?.let { "$it GB" } ?: "-"), Fact("Arch", vm?.arch ?: "-"),
                    Fact("Declared OS image", tfd?.image?.ifBlank { NOT_DECLARED_OS } ?: noOs), Fact("Last Terraform apply", tfd?.appliedAt?.let { StoresBoard.dateTime(it) } ?: applied),
                    Fact("OS release", os?.release?.ifBlank { null } ?: noOs), Fact("Kernel", os?.uname?.ifBlank { null } ?: noOs),
                ),
                url = tfd?.url.orEmpty(), meta = meta, extraSearch = vm?.desc.orEmpty(),
            )

            val fl = linkedMapOf("class" to Cell("VM"), "host" to Cell(h.label))
            val flFlags = mutableSetOf("vm")
            val noHm = na(hm?.note?.takeIf { it.isNotBlank() } ?: if (read) "the API did not report it" else why)
            val sha = hm?.deployedSha.orEmpty()
            val gen = os?.hmGeneration
            if (page == Page.DECLARED) {
                fl["ram"] = Cell("\u2014")
                fl["image"] = Cell(hm?.flake?.ifBlank { null } ?: "b_infra/nixhm-sudo-${h.label}")
                fl["data"] = Cell("\u2014")
                fl["idle"] = Cell("\u2014")
                fl["deploy"] = Cell(hm?.runNumber?.let { "${age(nowS, hm?.runAt)} \u00B7 $it" } ?: noHm)
                fl["deployed"] = when { !read -> Cell(na(why)); gen != null -> Cell("deployed", Tone.OK); else -> { flFlags += "not_deployed"; Cell(NOT_DEPLOYED, Tone.WARN) } }
            } else {
                fl["state"] = Cell(if (gen != null) "gen $gen" + (if (sha.isNotBlank()) " \u00B7 ${short(sha)}" else "") else if (read) "no active generation" else na(why), if (gen != null) Tone.OK else Tone.NONE)
                fl["ram"] = Cell("\u2014")
                fl["cpu"] = Cell("\u2014")
                fl["up"] = Cell(os?.hmActivatedAt?.let { age(nowS, it) } ?: "-")
                fl["uptodate"] = when {
                    hm?.behindCommits == null -> Cell(noHm)
                    hm?.behindCommits == 0L -> Cell("up to date \u00B7 ${short(sha)}", Tone.OK)
                    else -> { flFlags += "outdated"; Cell("OUTDATED \u00B7 ${age(nowS, hm?.behindSince)} \u00B7 ${short(hm?.latestSha.orEmpty())}", Tone.WARN) }
                }
                fl["drift"] = when { !read -> Cell(na(why)); gen == null -> { flFlags += "drift"; Cell("DRIFT: no active generation", Tone.BAD) }; else -> Cell(MATCHES, Tone.OK) }
                if (gen != null) flFlags += "running"
            }
            val hostRow = oldRows["host:${h.id}"]?.also { used.add("host:${h.id}") }
            // former rows of this host that no item above carries (a container running undeclared, on Declared)
            val rest = if (page == Page.DECLARED) i.old.rows.filter { it.id.startsWith("svc:${h.id}:") && it.id.removePrefix("svc:${h.id}:").let { n -> containers.none { c -> c.name == n } } } else emptyList()
            item(
                "hm:${h.id}", "Flakes \u00B7 ${h.label}", Kind.FLAKES, h.label, "VM", vmPath, fl, flFlags,
                listOf(
                    Fact("Flake", hm?.flake?.ifBlank { null } ?: "b_infra/nixhm-sudo-${h.label}"), Fact("Image", hm?.image?.ifBlank { null } ?: "-"),
                    Fact("Generation", gen?.let { "$it, activated ${StoresBoard.dateTime(os?.hmActivatedAt)}" } ?: noOs),
                    Fact("Deployed commit", sha.ifBlank { noHm }), Fact("Latest commit", hm?.latestSha?.ifBlank { null } ?: noHm),
                    Fact("Commits behind", hm?.behindCommits?.toString() ?: noHm),
                ) + hostRow?.facts.orEmpty(),
                hostRow?.sections.orEmpty() + listOfNotNull(
                    Section("Deploy events of the host", eventsOf(h.label, null)).takeIf { it.lines.isNotEmpty() },
                    Section("Former rows with no container declared", rest.map { r -> Line(r.tone, "${r.title}  ${r.state}  " + r.facts.joinToString("; ") { "${it.key}: ${it.value}" }) }).takeIf { it.lines.isNotEmpty() },
                ),
                url = hm?.url.orEmpty().ifBlank { hostRow?.url.orEmpty() }, meta = meta,
            )
        }

        // ── phones and their apps
        for (h in i.hosts.filter { it.kind == StoresPipeline.HostKind.PHONE }) {
            val rep = i.phones.entries.firstOrNull { it.key in h.ids }?.value
            val rows = i.old.rows.filter { it.id == "host:${h.id}" || it.id.startsWith("svc:${h.id}:") }
            for (r in rows) {
                val isHost = r.id.startsWith("host:")
                val name = if (isHost) h.label else r.title
                val app = rep?.apps?.firstOrNull { it.id == name }
                val missing = app != null && app.installedVersionCode == null
                val cells = linkedMapOf("class" to Cell(if (isHost) "PHONE" else "APP"), "host" to Cell(h.label))
                val flags = mutableSetOf("phone")
                if (page == Page.DECLARED) {
                    cells["ram"] = Cell("\u2014"); cells["image"] = Cell(app?.builtSizeBytes?.let { bytes(it) } ?: "\u2014"); cells["data"] = Cell("\u2014"); cells["idle"] = Cell("\u2014")
                    cells["deploy"] = Cell(app?.install?.at?.let { age(nowS, it) } ?: na("the phone reported no install time"))
                    cells["deployed"] = when { rep == null -> Cell(na("Cloud Store has not reported")); isHost -> Cell("reported", Tone.OK); missing -> { flags += "not_deployed"; Cell(NOT_DEPLOYED, Tone.WARN) }; else -> Cell("deployed", Tone.OK) }
                } else {
                    val version = app?.installedVersionName ?: app?.installedVersionCode?.toString()
                    cells["state"] = Cell(if (isHost) r.reason else version?.let { "installed $it" } ?: "not installed", r.tone)
                    cells["ram"] = Cell("\u2014"); cells["cpu"] = Cell("\u2014"); cells["up"] = Cell(app?.install?.at?.let { age(nowS, it) } ?: "-")
                    cells["uptodate"] = when (r.state) { "up to date" -> Cell("up to date", Tone.OK); "outdated" -> { flags += "outdated"; Cell("OUTDATED \u00B7 built ${app?.builtVersionName ?: app?.builtSha12 ?: "-"}", Tone.WARN) }; else -> Cell(na(if (isHost) "see its apps" else r.state)) }
                    val bad = r.state in setOf("failed", "missing")
                    if (bad) flags += "drift"
                    cells["drift"] = if (bad) Cell("DRIFT: ${r.state}", Tone.BAD) else if (rep == null) Cell(na("Cloud Store has not reported")) else Cell(MATCHES, Tone.OK)
                }
                item(r.id, name, if (isHost) Kind.PHONE else Kind.APP, h.label, if (isHost) "PHONE" else "APP", path("Phone apps", h.label), cells, flags, emptyList(), extraSearch = app?.pkg.orEmpty())
            }
        }

        // ── every deploy event (the former Deploys page listed them all)
        if (page == Page.DECLARED) events.forEach { r ->
            val host = r.meta["host"].orEmpty()
            item(
                r.id, r.title, Kind.EVENT, host, "EVENT", path("Deploy events"),
                linkedMapOf(
                    "class" to Cell("EVENT"), "host" to Cell(host), "ram" to Cell("\u2014"), "image" to Cell("\u2014"), "data" to Cell("\u2014"), "idle" to Cell("\u2014"),
                    "deploy" to Cell("${age(nowS, r.atS)} \u00B7 ${r.metric}".trimEnd(' ', '\u00B7'), r.tone), "deployed" to Cell(if (r.state == "event failed") "event failed" else "event", r.tone),
                ),
                setOf("event"), emptyList(), url = r.url, history = listOfNotNull(r.atS.takeIf { it > 0 }?.let { it to r.tone }),
            )
            used.add(r.id)
        }
        return complete(page, out)
    }

    private fun fact(e: ContainersModel.Entry, k: String) = e.extra.firstOrNull { it.first == k }?.second.orEmpty()

    /** "14 h · 51898": the newest Ship run whose deploy job names the service, else the host history's newest row for it. */
    private fun lastDeploy(i: Input, h: StoresPipeline.Host?, service: String, name: String, old: StoresBoard.Row?): String {
        val nowS = i.now / 1000
        if (h == null) return na("not deployed by Ship to a VM")
        val fromFeed = i.feed?.runs.orEmpty().sortedByDescending { it.number }.firstNotNullOfOrNull { r ->
            r.jobs.filter { it.kind == "deploy" && it.vm in h.ids }.firstNotNullOfOrNull { j -> j.log?.services?.firstOrNull { it.name == service }?.let { s -> r.number to (s.endedAt ?: j.completedAt) } }
        }
        if (fromFeed != null) return "${age(nowS, fromFeed.second).ifBlank { "-" }} \u00B7 ${fromFeed.first}"
        val at = old?.atS?.takeIf { it > 0 } ?: return na("no deploy of $name in the recent Ship runs or the deploy log")
        return age(nowS, at)
    }

    /** ghcr images: the running digest against the registry's; a third-party image: the running reference against the declared one; else what the former drift row knew. */
    private fun upToDate(i: Input, e: ContainersModel.Entry, box: StoresHostApi.Item?, service: String, why: String, read: Boolean, old: StoresBoard.Row?, nowS: Long): Cell {
        if (!read) return Cell(na(why))
        if (box == null || box.state.contains("not present")) return Cell("\u2014")
        val built = i.feed?.lastBuilds?.get(service)
        val lag = listOfNotNull(built?.at?.takeIf { it > 0 }?.let { age(nowS, it) }, built?.sha?.takeIf { it.isNotBlank() }?.let { short(it) }).joinToString(" \u00B7 ")
        fun outdated() = Cell("OUTDATED" + if (lag.isBlank()) "" else " \u00B7 $lag", Tone.WARN)
        if (box.runningDigest.isNotBlank() && box.latestDigest.isNotBlank()) return if (box.runningDigest == box.latestDigest) Cell("up to date", Tone.OK) else outdated()
        if (e.image.isNotBlank() && !e.image.startsWith("ghcr.io/${StoresBoard.OWNER}/") && box.image.isNotBlank()) {
            return if (box.image == e.image || box.image == "${e.image}:latest") Cell("up to date", Tone.OK) else Cell("OUTDATED \u00B7 declared ${e.image.substringAfterLast('/')}", Tone.WARN)
        }
        return when (old?.state) { "outdated" -> outdated(); "up to date" -> Cell("up to date", Tone.OK); else -> Cell(na(box.latestNote.ifBlank { "no registry digest and no deployed-sha comparison" })) }
    }

    // ── filters ──────────────────────────────────────────────────────────────

    /** The state chips of a page: flag id to word; "" = All. Only Not deployed / Drift / Not declared read as warnings. */
    fun chips(page: Page): List<Pair<String, String>> = if (page == Page.DECLARED) listOf(
        "" to "All", "always" to "Always on", "idle_disk" to "Idle on disk", "idle_pull" to "Idle to download", "noclass" to "Class not declared", "ci" to "CI",
        "not_deployed" to "Not deployed", "vm" to "VM", "phone" to "Phone", "event" to "Events",
    ) else listOf(
        "" to "All", "running" to "Running", "idle" to "Idle", "absent" to "Image absent", "drift" to "Drift", "not_declared" to "Not declared",
        "unhealthy" to "Unhealthy", "outdated" to "Outdated", "ci" to "CI", "vm" to "VM", "phone" to "Phone",
    )

    fun filter(items: List<Item>, chip: String, host: String, query: String): List<Item> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        return items.filter { (chip.isEmpty() || chip in it.flags) && (host.isEmpty() || it.host == host) && words.all { w -> w in it.search } }
    }

    // ── the two views ────────────────────────────────────────────────────────

    sealed class Line2 {
        data class Head(val level: Int, val id: String, val label: String, val note: String) : Line2()
        data class Of(val item: Item) : Line2()
    }

    private fun counts(items: List<Item>): String {
        val always = items.count { it.runClass == "ALWAYS" }
        val idle = items.count { it.runClass.startsWith("IDLE") }
        return "${items.size}" + (if (always + idle > 0) " \u00B7 $always always \u00B7 $idle idle" else "")
    }

    /** Per Category: Project > Cat1 > Cat2 > Cat3. */
    private fun byCategory(items: List<Item>, level: Int, prefix: String): List<Line2> {
        val (here, below) = items.partition { it.path.size <= level }
        return here.sortedBy { it.name.lowercase() }.map { Line2.Of(it) } + below.groupBy { it.path[level] }.entries
            .sortedWith(compareBy({ rank(it.key) }, { it.key }))
            .flatMap { (label, of) -> listOf(Line2.Head(level, "$prefix/$label", label, counts(of))) + byCategory(of, level + 1, "$prefix/$label") }
    }

    private fun rank(label: String) = when (label) { "Not declared" -> 0; UNASSIGNED -> 2; "Phone apps" -> 3; "Deploy events" -> 4; else -> 1 }

    /** Per Host: VM (free disk, RAM) > class. */
    private fun byHost(items: List<Item>, note: (String) -> String): List<Line2> = items.groupBy { it.host }.flatMap { (host, of) ->
        val head = Line2.Head(0, host, host, listOf("${of.size}", note(host)).filter { it.isNotBlank() }.joinToString(" \u00B7 "))
        val groups = listOf("NONE" to "Not declared", "VM" to "VM") + CLASS_GROUPS + listOf("PHONE" to "Phone", "APP" to "Apps", "BIN" to "Binaries", "STATIC" to "Static pages", "EVENT" to "Deploy events")
        listOf<Line2>(head) + groups.flatMap { (cls, label) ->
            val rows = of.filter { it.runClass == cls }
            if (rows.isEmpty()) emptyList() else listOf<Line2>(Line2.Head(1, "$host/$label", label, "${rows.size}")) + rows.map { Line2.Of(it) }
        }
    }

    fun hostNote(installed: Map<String, StoresHostApi.Installed>, hosts: List<StoresPipeline.Host>, label: String): String {
        val h = hosts.firstOrNull { it.label == label } ?: return ""
        if (h.kind == StoresPipeline.HostKind.PHONE) return ""
        val n = installed[h.id] ?: return "not read"
        val free = if (n.diskTotal != null && n.diskUsed != null) "${bytes(n.diskTotal - n.diskUsed)} free" else "disk not read"
        val ram = if (n.hostMemUsed != null && n.hostMemTotal != null) "RAM ${bytes(n.hostMemUsed)}/${bytes(n.hostMemTotal)}" else "RAM not read"
        return "$free \u00B7 $ram"
    }

    private fun byRepo(items: List<Item>): List<Line2> = items.groupBy { it.repo.ifBlank { "(no repo)" } }.entries.sortedBy { it.key }.flatMap { (repo, of) ->
        listOf<Line2>(Line2.Head(0, "repo/$repo", repo, counts(of))) + of.sortedBy { it.name.lowercase() }.map { Line2.Of(it) }
    }

    fun lines(items: List<Item>, view: String, note: (String) -> String): List<Line2> = when (view) { "host" -> byHost(items, note); "repo" -> byRepo(items); else -> byCategory(items, 0, "") }

    // ── #2481 Declared vs Deployed ────────────────────────────────────────────

    /** The declared RAM limit keeps its own column beside the RAM in use: same id, two meanings. */
    const val RAM_DECLARED = "ram_d"

    fun compareColumns(urls: Int = 1): List<Col> {
        val deployed = columns(Page.DEPLOYED, urls)
        val declared = columns(Page.DECLARED, urls).filter { c -> deployed.none { it.id == c.id } }
        return deployed + Col(RAM_DECLARED, "RAM limit", 62) + declared
    }

    fun compareChips(): List<Pair<String, String>> = (chips(Page.DEPLOYED) + chips(Page.DECLARED)).distinctBy { it.first }

    /** One row per key of either page: the live cells win where both say something, the declared facts and sections stay. */
    fun compare(declared: List<Item>, deployed: List<Item>): List<Item> {
        val live = deployed.associateBy { it.key }
        val rows = declared.map { d ->
            val l = live[d.key]
            val cells = LinkedHashMap(d.cells)
            l?.cells?.let { cells.putAll(it) }
            d.cells["ram"]?.let { cells[RAM_DECLARED] = it }
            if (l == null) d.copy(cells = cells) else d.copy(
                cells = cells, flags = d.flags + l.flags, tone = if (DeployConsole.severity(l.tone) <= DeployConsole.severity(d.tone)) l.tone else d.tone,
                detail = l.detail.copy(facts = (l.detail.facts + d.detail.facts).distinct(), sections = (l.detail.sections + d.detail.sections).distinct()),
                search = d.search + " " + l.search, urls = (l.urls + d.urls).distinct(), metrics = d.metrics + l.metrics, history = (l.history + d.history).distinct(),
            )
        } + deployed.filter { l -> declared.none { it.key == l.key } }
        val cols = compareColumns(urlCount(rows))
        return rows.map { item ->
            val missing = cols.filter { it.id !in item.cells }
            if (missing.isEmpty()) item else item.copy(cells = item.cells + missing.map { it.id to Cell(na2("not on this side")) })
        }
    }

    // ── summary cards ────────────────────────────────────────────────────────

    fun summary(page: Page, items: List<Item>, i: Input): List<Pair<String, String>> {
        val containers = items.filter { it.kind == Kind.CONTAINER }
        val byName = i.catalog.entries.associateBy { it.name }
        val boxes = i.installed.values.flatMap { it.items }
        fun sum(l: List<Long>) = if (l.isEmpty()) "not available" else bytes(l.sum())
        if (page == Page.DECLARED) {
            val limits = containers.mapNotNull { c -> byName[c.name]?.let { limitBytes(fact(it, "mem_limit")) } }
            val idle = containers.filter { it.runClass.startsWith("IDLE") }
            val idleRam = idle.mapNotNull { c -> byName[c.name]?.let { limitBytes(fact(it, "mem_limit")) } }
            val pull = idle.filter { it.runClass == "IDLE\u00B7PULL" }.mapNotNull { byName[it.name]?.image }.distinct()
            val pullBytes = pull.mapNotNull { img -> boxes.firstOrNull { it.image == img && it.imageBytes != null }?.imageBytes }
            return listOf(
                "RAM declared" to sum(limits),
                "Images" to sum(boxes.filter { it.imageBytes != null }.distinctBy { it.image }.map { it.imageBytes!! }),
                "Data" to sum(boxes.mapNotNull { it.volumeBytes }),
                "Disk total" to diskTotal(containers),
                "Freed if idle" to if (idle.isEmpty()) "not available" else "${bytes(idleRam.sum())} RAM \u00B7 ${bytes(pullBytes.sum())} disk",
            )
        }
        val free = i.installed.values.mapNotNull { n -> if (n.diskTotal != null && n.diskUsed != null) n.diskTotal - n.diskUsed else null }
        val last = boxes.filter { it.state == "running" }.mapNotNull { statusSpan(it.status) }.minOrNull()
        return listOf(
            "RAM in use" to sum(boxes.mapNotNull { it.memBytes }),
            "Disk free" to sum(free),
            "Disk total" to diskTotal(containers),
            "Images on disk" to if (i.installed.values.none { it.read }) "not available" else i.installed.values.sumOf { it.images.size }.toString(),
            "Last change" to (last?.let { span(it) + " ago" } ?: "not available"),
        )
    }

    /** The sum the Disk map's blocks add up to: the containers' own "disk" numbers, a shared image counted once (#2483). */
    fun diskTotal(containers: List<Item>): String = containers.mapNotNull { it.metrics["disk"] }.let { all ->
        if (all.isEmpty()) "not available" else bytes((all.sum() - DeployMapModel.sharedImages(containers).sumOf { g -> g.drop(1).sumOf { it.metrics["image"] ?: 0.0 } }).toLong())
    }

    private val DATABASE_IMAGE = Regex("postgres|mariadb|mysql|redis|valkey|mongo|surreal|clickhouse")

    /** #2483 what a container row is: a self-hosted CI runner, a database, or an app. */
    fun role(image: String, name: String, dbEngine: String = ""): String = when {
        "runner" in image.substringAfterLast('/') || "runner" in name -> "runner"
        dbEngine.isNotBlank() || DATABASE_IMAGE.containsMatchIn(image.substringAfterLast('/')) -> "database"
        else -> "app"
    }

    // ── export ───────────────────────────────────────────────────────────────

    /** Header then one row per item: the path levels, the name, then the page's columns, exactly the table's cells. */
    fun grid(page: Page, items: List<Item>, cols: List<Col> = columns(page, urlCount(items))): List<List<String>> {
        return listOf(listOf("Project", "Cat1", "Cat2", "Cat3", "Container") + cols.map { it.label }) +
            items.map { it -> (0..3).map { n -> it.path.getOrElse(n) { "" } } + it.name + cols.map { c -> it.text(c.id) } }
    }

    /** The rows of [lines] in the order the screen draws them. */
    fun ordered(lines: List<Line2>): List<Item> = lines.filterIsInstance<Line2.Of>().map { it.item }

    fun markdown(page: Page, items: List<Item>, asOf: String, commit: String, cols: List<Col> = columns(page, urlCount(items)), title: String = page.title): String =
        "# $title\n\nas of $asOf \u00B7 source commit ${commit.ifBlank { "not available" }}\n\n" + RoutesExport.markdown(grid(page, items, cols)) + "\n"

    fun csv(page: Page, items: List<Item>, asOf: String, commit: String, cols: List<Col> = columns(page, urlCount(items))): String =
        RoutesExport.csv(listOf(listOf("As of", asOf), listOf("Source commit", commit.ifBlank { "not available" })) + grid(page, items, cols))

    fun json(page: Page, items: List<Item>, asOf: String, commit: String, cols: List<Col> = columns(page, urlCount(items))): String {
        val g = grid(page, items, cols)
        return JsonObject(mapOf(
            "page" to JsonPrimitive(page.id), "as_of" to JsonPrimitive(asOf), "source_commit" to JsonPrimitive(commit),
            "rows" to kotlinx.serialization.json.JsonArray(g.drop(1).map { r -> JsonObject(g.first().zip(r).associate { (k, v) -> k to JsonPrimitive(v) }) }),
        )).toString()
    }
}
