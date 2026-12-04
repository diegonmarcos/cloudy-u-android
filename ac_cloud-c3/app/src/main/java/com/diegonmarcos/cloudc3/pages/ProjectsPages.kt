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
import androidx.compose.runtime.remember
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
    val KINDS = setOf("home", "repos", "readme", "decl", "topology", "project_table", "svc_docs", "svc_table", "svc_graphic", "link",
        "mail_tables", "mail_inbound", "mail_outbound", "no_services")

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
 */
class ProjectsFragment : PagedFragment() {
    override fun pages(): List<NavPage> = Declarations.projectsPages
    override fun pageFragment(pageId: String): Fragment? = body(pageId)
    override fun leafFragment(parentId: String, leafId: String): Fragment? = body(leafId)

    private fun body(id: String): Fragment? {
        val a = ProjectsNav.attrs(id) ?: return null
        val project = ProjectsNav.str(a, "project")
        return when (ProjectsNav.str(a, "kind")) {
            "home" -> ProjectsHomeFragment()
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
}

private fun mono(size: Float, c: androidx.compose.ui.graphics.Color, w: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = FontFamily.Monospace, fontSize = size.sp, color = c, fontWeight = w)

/** Projects > Home: every group and its projects (the Cloud Me Proj grid, as rows), each project with its service count; a tap opens it. */
class ProjectsHomeFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val p = LocalKitPalette.current
        val pages = remember { Declarations.projectsPages }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("c3:projects:home")) {
            pages.filter { it.pages.isNotEmpty() }.forEach { g ->
                Text(g.label, color = p.accent, fontSize = KitStoreRow.meta, modifier = Modifier.padding(start = KitStoreRow.padH, top = KitStoreRow.gap))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = 4.dp)) {
                    g.pages.forEach { leaf ->
                        val svc = leaf.pages.firstOrNull { it.id.endsWith("_services") }?.pages.orEmpty().count { !it.id.endsWith("_none") }
                        Text("${leaf.label}  ·  ${stringResource(R.string.projects_services_count, svc)}", style = mono(12f, p.textPrimary),
                            modifier = Modifier.padding(end = 10.dp).clickable { (parentFragment as? PagedFragment)?.openPage(leaf.id) }.padding(6.dp).testTag("c3:projects:tile:${leaf.id}"))
                    }
                }
            }
        }
    }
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
                val leaf = Declarations.projectsPages.flatMap { listOf(it) + it.pages }.firstOrNull { ProjectsNav.str(ProjectsNav.attrs(it.id), "project") == projectId && it.pages.any { q -> q.id.endsWith("_readme") } }
                val readme = leaf?.let { ProjectsNav.obj(ProjectsNav.attrs(it.id + "_readme"), "readme") }
                head(stringResource(R.string.projects_readme_entry))
                row("url", ProjectsNav.str(readme, "url")); row("repo", ProjectsNav.str(readme, "repo")); row("views", ProjectsNav.strs(readme, "views").joinToString(" | "))
                val inScope = catalog.entries.filter { decl.scopeKnown(projectId) && decl.scopeMatches(it, projectId) }
                head(stringResource(R.string.projects_repos, inScope.count { it.role == "repo" }))
                inScope.filter { it.role == "repo" }.forEach { row(it.name, it.publicUrl.ifBlank { it.extra.firstOrNull { x -> x.first == "github_url" }?.second.orEmpty() }) }
                val services = leaf?.pages?.firstOrNull { it.id.endsWith("_services") }?.pages.orEmpty().filter { !it.id.endsWith("_none") }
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
