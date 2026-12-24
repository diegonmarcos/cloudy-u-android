package com.diegonmarcos.cloudc3.pages

import android.os.Bundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import com.diegonmarcos.cloudc3.BuildConfig
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.cloudc3.cloud.C3StackFragment
import com.diegonmarcos.cloudc3.cloud.Services
import com.diegonmarcos.cloudlib.projhome.ProjBanners
import com.diegonmarcos.cloudlib.projhome.ProjHome
import com.diegonmarcos.cloudlib.projhome.ProjHomeGroup
import com.diegonmarcos.cloudlib.projhome.ProjHomeLeaf
import com.diegonmarcos.cloudlib.projhome.ProjHomeScreen
import com.diegonmarcos.cloudlib.projhome.ProjTileIcons
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * #2047 the declaration of every Projects page as written in build.json (the generated tree of data/gen_projects_nav.py): NavPage keeps
 * id, label and icon; the rest (`kind`, `project`, `nav_view`, `names`, `link`, `readme`, `stack`, `group`) is read here, by page id.
 * Pure over a sections JSON so the JVM suite runs it on the repository's own build.json.
 */
object ProjectsNav {
    private var cache: Map<String, JsonObject>? = null

    /** Every page object of [sections] (a JSON array of sections), by id, depth first. */
    fun index(sections: JsonArray): Map<String, JsonObject> {
        val out = LinkedHashMap<String, JsonObject>()
        fun walk(pages: JsonArray?) { pages.orEmpty().mapNotNull { it as? JsonObject }.forEach { p -> str(p, "id").takeIf { it.isNotBlank() }?.let { out.putIfAbsent(it, p) }; walk(p["pages"] as? JsonArray) } }
        sections.mapNotNull { it as? JsonObject }.forEach { walk(it["pages"] as? JsonArray) }
        return out
    }

    private fun live(): Map<String, JsonObject> = cache ?: runCatching {
        val text = String(android.util.Base64.decode(BuildConfig.UI_SECTIONS_B64.joinToString(""), android.util.Base64.DEFAULT))
        index(Json.parseToJsonElement(text) as JsonArray)
    }.getOrDefault(emptyMap()).also { cache = it }

    fun attrs(id: String): JsonObject? = live()[id]

    fun str(o: JsonObject?, k: String): String = (o?.get(k) as? JsonPrimitive)?.contentOrNull.orEmpty()
    fun strs(o: JsonObject?, k: String): List<String> = (o?.get(k) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    fun obj(o: JsonObject?, k: String): JsonObject? = o?.get(k) as? JsonObject

    /** The body a page's `kind` names; the same table the JVM suite holds against every generated page. */
    // a space-separated list, not a setOf of literals: "home" and "topology" are page kinds here AND tab ids (test-c3-shell T3 reads a literal list of tab ids as a second tab order)
    val KINDS: Set<String> = ("home repos projects_table readme decl topology project_table svc_docs svc_table svc_graphic link " +
        "mail_tables mail_inbound mail_outbound no_services").split(" ").toSet()

    /** The container names a service page selects: its data/ops_maps.json nav_views entry, else its declared names. */
    fun names(o: JsonObject?, navNames: (String) -> Set<String>): Set<String> =
        str(o, "nav_view").takeIf { it.isNotBlank() }?.let(navNames) ?: strs(o, "names").toSet()
}

/** The containers a nav_views entry names (the rows of the former Services pages), on this phone's data. */
internal fun navViewNames(id: String): Set<String> =
    NavViews.names(Declarations.opsMaps, id, Services.publicServices().map { it.name to it.auth }, Declarations.routes.map { it.container })

/**
 * PROJECTS (#2047; was Services, #2012) - the Cloud Me > Proj top rows over the fleet: every page of the generated tree resolves by its
 * declared `kind` (ProjectsNav). The former Services pages are Unix > Cloudy > Services, same ids, each Containers > Table the same
 * Containers Table over the same nav_views rows ([navViewTable]); the former Ops > Mail is Mail-Topo under its Mail service.
 * #2219 Apps by Proj and Apps by Host are no rows of this tab any more: they are [AppsFragment], hosted by Obsv > Health.
 */
class ProjectsFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.projectsPages
    /** #2171 the rows are declared in build.json as nav_mode + groups, drawn by the shared NavBarTopSecondRows; #2219 Home and one row per area (the Apps rows moved to Obsv > Health, [AppsFragment]). */
    override fun section() = Declarations.nav.section("projects")
    override fun pageFragment(pageId: String): Fragment? = projectsBody(pageId)
    override fun leafFragment(parentId: String, leafId: String): Fragment? = projectsBody(leafId)
}

/**
 * APPS (#2219) - Apps by Proj and Apps by Host, the two last rows of the Projects tab, MOVED to Obsv > Health: the former Containers tab's body, unchanged (All, one page per
 * category and project with Topology | Table, one page per VM; the project, category and host choices filter together). The pages are the hidden `containers` section's
 * (build.json), drawn by the shared rows; [rows] "proj" or "host" shows one of the two rows (the two Health pages), blank shows both (a deep link to the section).
 */
class AppsFragment : PagedFragment() {
    private val rowsArg: String get() = arguments?.getString(ARG_ROWS).orEmpty()
    override fun pages(): List<NavPage> = Declarations.appsPages
    override fun section() = Declarations.nav.section("containers")?.let { s -> s.copy(groups = s.groups.filter { g -> rowsArg.isBlank() || g.id == "apps_$rowsArg" }) }
    /** #2182 the Apps rows draw each project's Docs chip (ProjectIcons), the one icon source. */
    override fun rowsSection(section: com.diegonmarcos.superapp.bottomnav.NavSection) = section.copy(
        pages = section.pages.map { ProjectIcons.chip(it) },
        groups = section.groups.map { g -> g.copy(pages = g.pages.map { ProjectIcons.chip(it) }) },
    )
    override fun pageFragment(pageId: String): Fragment? = projectsBody(pageId)
    override fun leafFragment(parentId: String, leafId: String): Fragment? = projectsBody(leafId)

    // ── #2171 the Apps rows: the former Containers tab, same filters and bodies ─────────────────────────────────────────────
    /** The category label chosen on Apps by Proj ("" = All), the project page (pj-*, "" = none), the host page (vm-*, "" = All) and the view; the host row filters together with the other two (AND). */
    private var catSel by androidx.compose.runtime.mutableStateOf("")
    private var projSel by androidx.compose.runtime.mutableStateOf("")
    private var vmSel by androidx.compose.runtime.mutableStateOf("")
    private var viewSel by androidx.compose.runtime.mutableStateOf("topology")

    override fun ownBody(): Boolean = true

    override fun onSelected(id: String?) {
        val st = ProjectsApps.decode(Declarations.containerProjects, Declarations.appsAllId, Declarations.appsCategoryLabels, id.orEmpty()) ?: return
        catSel = st.category; projSel = st.project
        st.vm?.let { vmSel = it }
        st.view?.let { viewSel = it }
    }

    /** A pick on the Apps by Host row keeps the project and category choice (AND); from a Docs page it opens Apps on All first. */
    override fun onGroupPick(page: NavPage): Boolean {
        val decl = Declarations.containerProjects
        if (!decl.isVmPage(page.id)) return false
        vmSel = if (page.id == decl.vm.prefix + decl.vm.all) "" else page.id
        return true
    }

    override fun groupSelectedIds(): Set<String> {
        if (!ownBody()) return emptySet()
        val decl = Declarations.containerProjects
        val cat = ProjectsApps.categoryNow(decl, catSel, projSel, Declarations.appsAllLabel)
        val catPage = Declarations.appsCategoryLabels.entries.firstOrNull { it.value == cat }?.key ?: Declarations.appsAllId
        return setOf(catPage, vmSel.ifBlank { decl.vm.prefix + decl.vm.all })
    }

    @Composable
    override fun OwnBody(modifier: Modifier) {
        val decl = Declarations.containerProjects
        val apps = remember { Declarations.containersPages }
        val declared = remember { apps.filterNot { decl.isVmPage(it.id) } }
        val allPage = remember { ContainersNav.allPageOf(decl, declared) }
        val projPage = projSel.ifBlank { allPage.id }
        val category = ProjectsApps.categoryNow(decl, catSel, projSel, allPage.label)
        val scope = ContainersNav.scope(decl, projPage, catSel, vmSel).ifBlank { projPage }
        val topology = viewSel == "topology"
        val version = ContainersSource.version
        androidx.compose.runtime.LaunchedEffect(projPage, viewSel) {
            val tab = arguments?.getString(ARG_TAB)
            if (tab != null) (activity as? PageListener)?.onPageShown(tab, projPage + "_" + viewSel)
        }
        ContainersChrome(
            categories = emptyList(), selectedCategory = "", onCategory = {},
            projects = ContainersNav.subProjects(decl, declared, category).map { ProjectIcons.chip(it) }, selectedProject = projPage.takeIf { decl.project(it) != null },
            onProject = { openPage(it.id + "_" + viewSel) },
            views = allPage.pages, selectedView = allPage.id + "_" + viewSel, onView = { viewSel = it.id.substringAfterLast('_') },
            filters = {
                if (topology) {
                    val scoped = remember(version, scope) { ContainerProjects.scope(decl, ContainersSource.current(), scope.takeIf { decl.scopeKnown(it) }) }
                    TopologyFilters(
                        vms = remember(scoped) { RoutesTableModel.vmOptions(scoped.entries.map { RoutesTableModel.Row("", "", "", "", "", it.host, "") }) },
                        types = remember(scoped) { RoutesTableModel.typeOptions(scoped.entries.map { RoutesTableModel.Row("", "", "", "", "", "", "", type = decl.typeOf(it)) }, decl.types) },
                    )
                }
            },
        ) { m ->
            C3FragmentHost(fm = childFragmentManager, containerId = R.id.page_container, key = "$scope|$viewSel", modifier = m) {
                (if (topology) C3StackFragment.newInstance(C3StackFragment.STACK_TOPOLOGY, scope) else RoutesTableFragment.newInstance(scope))
            }
        }
    }

    companion object {
        private const val ARG_ROWS = "apps_rows"
        /** [rows] "proj" or "host" shows that row alone (Obsv > Health), blank both. */
        fun newInstance(rows: String = "") = AppsFragment().apply { arguments = Bundle().apply { putString(ARG_ROWS, rows) } }
    }
}

/** The body of a Projects page by its declared `kind` (ProjectsFragment, and the Topology tab for the Cloudy service graphs, which draws the same fragment). */
internal fun projectsBody(id: String): Fragment? {
    val a = ProjectsNav.attrs(id) ?: return null
    val project = ProjectsNav.str(a, "project")
    return when (ProjectsNav.str(a, "kind")) {
        "home" -> ProjectsHomeFragment()
        "projects_table" -> InfraSectionFragment.newInstance(InfraSections.PROJECTS)   // #2250 the former Infra > Projects table, unchanged
        "repos" -> RoutesTableFragment.newInstance(only = ContainersSource.current().entries.filter { it.role == "repo" }.map { it.name }.toSet())
        "readme" -> ReadmeFragment.newInstance(id)
        "decl" -> ProjectDocsFragment.newInstance(id)
        "topology" -> C3StackFragment.newInstance(C3StackFragment.STACK_TOPOLOGY, project)
        "project_table" -> RoutesTableFragment.newInstance(project)
        "svc_docs", "no_services" -> ProjectDocsFragment.newInstance(id)
        // the former Services page, unchanged: the Containers Table over exactly the nav_views rows
        "svc_table" -> ProjectsNav.str(a, "nav_view").takeIf { it.isNotBlank() }?.let { navViewTable(it) }
            ?: RoutesTableFragment.newInstance(only = ProjectsNav.strs(a, "names").toSet())
        "svc_graphic" -> C3StackFragment.newInstance(C3StackFragment.STACK_TOPOLOGY, null, ProjectsNav.names(a, ::navViewNames))
        "link" -> LinkPageFragment.newInstance(ProjectsNav.str(a, "link"))
        "mail_tables" -> MailStackFragment.newInstance("tables")
        "mail_inbound" -> MailStackFragment.newInstance("inbound")
        "mail_outbound" -> MailStackFragment.newInstance("outbound")
        else -> null
    }
}

/** #2171 pure helpers of the Apps rows (the JVM suite runs them). */
object ProjectsApps {
    /** What an opened page id says about the Apps state: the category label ("" = All), the project page ("" = none), the host page ("" = All, null = unchanged) and the view (null = unchanged). */
    data class State(val category: String, val project: String, val vm: String?, val view: String?)

    /** [id] (a page, or `<page>_topology` / `<page>_table`) as the Apps state it opens; null when it is no Apps page. [allId] the All project page, [catLabels] = category page id -> label. */
    fun decode(decl: ContainerProjects.Decl, allId: String, catLabels: Map<String, String>, id: String): State? {
        val view = if (id.endsWith("_topology")) "topology" else if (id.endsWith("_table")) "table" else null
        val base = (view?.let { id.removeSuffix("_$it") } ?: id).removeSuffix("_all")
        return when {
            base == allId -> State("", "", null, view)
            catLabels.containsKey(base) -> State(catLabels.getValue(base), "", null, view)
            decl.project(base) != null -> State("", base, null, view)
            decl.isVmPage(base) -> State("", "", if (base == decl.vm.prefix + decl.vm.all) "" else base, view)
            else -> null
        }
    }

    /** The category the Apps by Proj row shows as chosen: the project's own, else the chosen category, else All. */
    fun categoryNow(decl: ContainerProjects.Decl, catSel: String, projSel: String, allLabel: String): String =
        decl.project(projSel)?.category ?: catSel.ifBlank { allLabel }
}

private fun mono(size: Float, c: androidx.compose.ui.graphics.Color, w: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = FontFamily.Monospace, fontSize = size.sp, color = c, fontWeight = w)

/**
 * #2182 Projects > Docs > Home IS Cloud Me's Lnktree > Projects > Home: libs:proj-home's [ProjHomeScreen] (group headings, Linktree banners, one project icon
 * tile each), fed by this tab's generated Docs pages (data/gen_projects_nav.py copies Cloud Me's pj-* pages, `tile_icon` included). Nothing of the page is drawn here.
 */
object ProjectsHome {
    /** The Docs pages as the page's groups; the banner of a group is Cloud Me's entry for its pj-* id. */
    fun groups(docs: List<NavPage>, short: (String) -> String = { "" }): List<ProjHomeGroup> = docs.map { g ->
        ProjHomeGroup(g.id, g.label, g.pages.map { ProjHomeLeaf(it.id, it.label, services(it, short)) }, bannerKey = "pj-" + g.id.removePrefix("prj-"))
    }

    /** #2219 the services a project lists in its row (its pages after Docs: Cloudy lists Network and AGI): drawn as small icons after the project's tile (#2270). */
    fun services(project: NavPage, short: (String) -> String = { "" }): List<ProjHomeLeaf> = project.pages.filter { !it.id.endsWith("_docs") }.map { ProjHomeLeaf(it.id, short(it.id).ifBlank { it.label }) }

    /** The Linktree banner of each main category: Docs page `banner_url` (copied from Cloud Me's me-proj-emoji.json by the generator), keyed by Cloud Me's pj-* id; fetched at run time, nothing is bundled. */
    fun banners(sectionsJson: String): Map<String, ProjBanners.Entry> {
        val out = LinkedHashMap<String, ProjBanners.Entry>()
        val secs = org.json.JSONArray(sectionsJson)
        // #2219 the banner of an area is declared on its ROW (the generated `groups` of the section), an area is no page any more; Repos keeps its own page banner
        for (key in listOf("groups", "pages")) {
            for (i in 0 until secs.length()) secs.optJSONObject(i)?.takeIf { it.optString("id") == "projects" }?.optJSONArray(key)?.let { ps ->
                for (j in 0 until ps.length()) ps.optJSONObject(j)?.let { o -> o.optString("banner_url").takeIf { it.isNotBlank() }?.let { out["pj-" + o.optString("id").removePrefix("prj-")] = ProjBanners.Entry(it, "") } }
            }
        }
        return out
    }

    /** page id -> declared tile_icon drawable, read from the same ui.sections the pages come from. */
    fun tileIcons(sectionsJson: String): Map<String, String> = ProjTileIcons.parse(org.json.JSONArray(sectionsJson), "projects")
}

/** The banner's fetch on the device: through libs:fleet-endpoints (routed: the fleet's mesh/public plan, no redirect followed), never a plain URLConnection. A render test provides its own. */
val FleetBannerFetch: (String) -> ByteArray? = { u ->
    runCatching { com.diegonmarcos.superapp.fleetendpoints.FleetHttp.routed("GET", u, emptyMap(), null, null, 8000, 15000) }.getOrNull()?.takeIf { it.code in 200..299 }?.body
}

@Composable
fun ProjectsHomeScreen(onOpen: (String) -> Unit) {
    val sections = remember { Declarations.decodeChunks(BuildConfig.UI_SECTIONS_B64) }
    val banners = remember { runCatching { ProjectsHome.banners(sections) }.getOrDefault(emptyMap()) }
    val groups = remember { ProjHome.visibleGroups(ProjectsHome.groups(Declarations.projectsDocsPages) { ProjectsNav.str(ProjectsNav.attrs(it), "short_label") }, banners) }
    val icons = remember { runCatching { ProjectsHome.tileIcons(sections) }.getOrDefault(emptyMap()) }
    ProjHomeScreen(groups, icons, banners, onOpen)
}

/** Projects > Home: the page Cloud Me's Lnktree > Projects > Home draws (libs:proj-home); a tap opens the project's Docs page. */
class ProjectsHomeFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        androidx.compose.runtime.CompositionLocalProvider(com.diegonmarcos.cloudlib.projhome.LocalBannerFetch provides FleetBannerFetch) {
            ProjectsHomeScreen { id -> (parentFragment as? PagedFragment)?.openPage(id) }
        }
    }
}

/**
 * #2182 ONE icon source for a project: its Docs page (the Cloud Me > Proj chip, label with its emoji, drawn emoji only). The Apps by Proj rows (a category
 * page, a project page) draw THAT chip, never a glyph of their own: [chip] copies the Docs page's label, icon and emoji_only onto the Apps page. Pure.
 */
object ProjectIcons {
    private fun plain(label: String) = Regex("^[^\\p{L}\\p{N}]+").replace(label, "").trim().ifEmpty { label }

    /** The Docs page that stands for [page]: a project page (pj-*) for the Docs leaf whose `project` it is; a category page (cat-*) for the Docs group of that name. */
    fun docsOf(page: NavPage, docs: List<NavPage>, projectOf: (String) -> String): NavPage? = when {
        page.id.startsWith("cat-") -> docs.firstOrNull { it.pages.isNotEmpty() && plain(it.label) == plain(page.label) }
        else -> docs.flatMap { listOf(it) + it.pages }.firstOrNull { projectOf(it.id).isNotBlank() && projectOf(it.id) == page.id }
    }

    /** [page] (and the pages below it) drawn with its Docs page's label, icon and emoji_only; a page with no Docs page is returned as it is. */
    fun chip(page: NavPage, docs: List<NavPage>, projectOf: (String) -> String): NavPage {
        val d = docsOf(page, docs, projectOf)
        val own = if (d == null) page else page.copy(label = d.label, icon = d.icon, emojiOnly = d.emojiOnly)
        return own.copy(pages = page.pages.map { chip(it, docs, projectOf) })
    }

    /** The live declaration's chip (ProjectsFragment). */
    fun chip(page: NavPage): NavPage = chip(page, Declarations.projectsDocsPages) { ProjectsNav.str(ProjectsNav.attrs(it), "project") }
}

/**
 * Docs of a project (Declaration: its declaration in data/container_projects.json, its README entry, its repos, its services and the containers
 * each selects) and of a service (how it selects its containers, its group and link, and EVERY declared field of each of its containers, the
 * fields the former Services page's Table rows open on). Nothing typed: all of it is the declarations' and the generated page's own.
 */
class ProjectDocsFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val p = LocalKitPalette.current
        val id = remember { arguments?.getString(ARG_PAGE).orEmpty() }
        val a = remember(id) { ProjectsNav.attrs(id) }
        val kind = ProjectsNav.str(a, "kind")
        val projectId = ProjectsNav.str(a, "project")
        val decl = Declarations.containerProjects
        val catalog = ContainersSource.current()
        @Composable fun head(t: String) = Text(t, color = p.accent, fontSize = KitStoreRow.meta, modifier = Modifier.padding(start = KitStoreRow.padH, top = KitStoreRow.gap))
        @Composable fun row(k: String, v: String) = Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = 1.dp)) {
            Text(k, style = mono(11f, p.textSecondary), modifier = Modifier.weight(1f)); Text(v.ifBlank { "-" }, style = mono(11f, p.textPrimary), modifier = Modifier.weight(2f))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("c3:projects:docs:$id")) {
            val proj = decl.project(projectId)
            if (kind == "svc_docs") {
                val svc = ProjectsNav.attrs(id.removeSuffix("_docs"))
                head(stringResource(R.string.projects_service_decl, ProjectsNav.str(svc, "label")))
                row("id", ProjectsNav.str(svc, "id")); row("project", proj?.label ?: projectId); row("group", ProjectsNav.str(svc, "group"))
                row("nav_view", ProjectsNav.str(svc, "nav_view")); row("stack", ProjectsNav.str(svc, "stack")); row("link", ProjectsNav.str(svc, "link"))
                ProjectsNav.str(svc, "nav_view").takeIf { it.isNotBlank() }?.let { nv -> row("selects", (Declarations.opsMaps["nav_views"] as? JsonObject)?.get(nv)?.toString().orEmpty()) }
                val names = ProjectsNav.names(svc, ::navViewNames)
                head(stringResource(R.string.projects_service_containers, names.size))
                names.sorted().forEach { n ->
                    val e = catalog.entries.firstOrNull { it.name == n }
                    Text(n, style = mono(12f, p.textPrimary, FontWeight.Bold), modifier = Modifier.padding(start = KitStoreRow.padH, top = 6.dp))
                    if (e == null) row("declared", stringResource(R.string.projects_not_declared)) else e.fields().forEach { (k, v) -> row(k, v) }
                }
            } else {
                head(stringResource(R.string.projects_decl, proj?.label ?: projectId))
                row("id", projectId)
                if (proj != null) {
                    row("label", proj.label); row("category", proj.category); row("code", proj.code)
                    row("folder_prefix", proj.folderPrefix.joinToString(", ")); row("name_prefix", proj.namePrefix.joinToString(", ")); row("repo_group", proj.repoGroup)
                }
                if (kind == "no_services") Text(stringResource(R.string.projects_no_services), style = mono(11f, p.textSecondary), modifier = Modifier.padding(KitStoreRow.padH, 6.dp))
                // #2219 a project page is Docs | its services: its README is a page of its Docs, its Services page too
                fun all(ps: List<NavPage>): List<NavPage> = ps.flatMap { listOf(it) + all(it.pages) }
                val leaf = all(Declarations.projectsPages).firstOrNull { ProjectsNav.str(ProjectsNav.attrs(it.id), "project") == projectId && it.pages.any { d -> d.pages.any { q -> q.id.endsWith("_readme") } } }
                val readme = leaf?.let { ProjectsNav.obj(ProjectsNav.attrs(it.id + "_readme"), "readme") }
                head(stringResource(R.string.projects_readme_entry))
                row("url", ProjectsNav.str(readme, "url")); row("repo", ProjectsNav.str(readme, "repo")); row("views", ProjectsNav.strs(readme, "views").joinToString(" | "))
                val inScope = catalog.entries.filter { decl.scopeKnown(projectId) && decl.scopeMatches(it, projectId) }
                head(stringResource(R.string.projects_repos, inScope.count { it.role == "repo" }))
                inScope.filter { it.role == "repo" }.forEach { row(it.name, it.publicUrl.ifBlank { it.extra.firstOrNull { x -> x.first == "github_url" }?.second.orEmpty() }) }
                val services = leaf?.let { all(it.pages) }?.firstOrNull { it.id.endsWith("_docs_services") }?.pages.orEmpty().filter { !it.id.endsWith("_none") }
                head(stringResource(R.string.projects_services, services.size))
                services.forEach { s -> row(s.label, ProjectsNav.names(ProjectsNav.attrs(s.id), ::navViewNames).sorted().joinToString(", ")) }
                head(stringResource(R.string.projects_containers, inScope.count { it.role != "repo" }))
                inScope.filter { it.role != "repo" }.forEach { row(it.name, listOf(it.host, it.dns, it.category).filter { s -> s.isNotBlank() }.joinToString("  ")) }
            }
        }
    }

    companion object {
        private const val ARG_PAGE = "docs_page"
        fun newInstance(page: String) = ProjectDocsFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, page) } }
    }
}
