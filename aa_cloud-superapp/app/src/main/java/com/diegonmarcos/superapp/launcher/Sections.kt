package com.diegonmarcos.superapp.launcher
import com.diegonmarcos.superapp.BuildConfig
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.App
import com.diegonmarcos.superapp.MainActivity
import com.diegonmarcos.superapp.system.ModePrefs
import com.diegonmarcos.superapp.rss.RssFeedFragment

import android.content.Context
import android.util.Base64
import org.json.JSONArray

/**
 * Runtime view of `build.json::ui.sections` — the single source of truth
 * for the navigation taxonomy. Baked into BuildConfig.UI_SECTIONS_B64
 * at gradle eval time, parsed lazily at first access.
 *
 * Adding / reordering sections, pages, or flipping `bottom_nav` is a
 * build.json edit — never a Kotlin edit.
 */
object Sections {

    data class Section(
        val id: String,
        val label: String,
        val iconName: String,
        /** Optional per-mode icon overrides — when non-null, [iconForMode]
         *  picks them over [iconName]. Lets Infos/Tools (and any other
         *  mode-aware section) swap glyphs between Apps and Admin in the
         *  bottom nav, drawer and Home Apps grid simultaneously.
         *  Source: build.json::sections[*].icon_apps / icon_admin. */
        val iconApps: String? = null,
        val iconAdmin: String? = null,
        val module: String?,
        val bottomNav: Boolean,
        /** Optional parent section id. When set, the toolbar/system Back at
         *  this section's root returns to the parent section instead of Home —
         *  e.g. WireGuard (its own bottom-nav section) declares parent="config"
         *  so Back from it lands on Configs, matching how it's surfaced there.
         *  Source: build.json::sections[*].parent. */
        val parent: String? = null,
        val isMasterIndex: Boolean,
        /** The section's children as shown: grids, tab strips and the radial
         *  menus all list these. Hidden pages are filtered out — route
         *  through [allPages] instead, which keeps every declared page. */
        val pages: List<Page>,
        /** Every declared page, hidden ones included. Routing resolves
         *  `page:<section>/<id>` against this, so hiding a page from the
         *  child list never makes its target dead. */
        val allPages: List<Page> = pages,
        val defaultChildren: List<String>,
        /** When true AND the section has exactly one non-action page, opening
         *  the section lands directly on that page instead of a 1-tile grid —
         *  the section IS its page (e.g. WireGuard). Source:
         *  build.json::sections[*].single_page. */
        val singlePage: Boolean = false,
        /** Icons per row of this section's page grid, from `grid_columns` in build.json (Configs: 8).
         *  0 = follow the Cloud grid count (GridColumns.cloud). */
        val gridColumns: Int = 0,
        /** When true, the section renders its pages behind ONE tab strip
         *  ([SectionTabsFragment]) instead of a grid of page icons — and on a
         *  tablet each page gets its own pane, all on screen at once. Opt-in
         *  because it is a UI choice, not something the page count can tell
         *  you: Health also has a handful of pages but reads better as a grid.
         *  Capped by [SectionTabsFragment.MAX_PANES]. Source:
         *  build.json::sections[*].tabs. */
        val tabs: Boolean = false,
        /** #1848 `row_groups`: the tab strip in several rows, one per group (Notify: Cards | Boards). Empty = one strip. */
        val rowGroups: List<RowGroup> = emptyList(),
        /** Aggregator sections live ONLY in the bottom nav (Communication,
         *  Infos, Cloud, Phone today). Their `tiles*` lists are deep-link
         *  pointers into real content sections, not pages of their own. */
        val isAggregator: Boolean = false,
        val tilesShared: List<AggTile> = emptyList(),
        val tilesApps:   List<AggTile> = emptyList(),
        val tilesAdmin:  List<AggTile> = emptyList(),
        /** EVERY `tiles_<page>` list, keyed by the suffix — so a facet page
         *  carries its own tiles whatever it is called. `apps` and `admin`
         *  were hardcoded here, which quietly capped an aggregator at those
         *  two children: a third facet had nowhere to declare content and
         *  fell through to the `apps` list, rendering a duplicate of its
         *  sibling instead of a page of its own. */
        val tilesByPage: Map<String, List<AggTile>> = emptyMap(),
        /** Optional sub-grouping for sections like Suite / Labs that
         *  organise their tiles by theme. When non-empty:
         *   • [aggregatorTilesFor] flattens them so the bottom-nav grid
         *     still works without code changes.
         *   • [GroupedTilesFragment] renders one titled row per group on
         *     the bottom-nav SECTION page.
         *   • [homeGroups] FLATTENS them into a single HomeGroup card
         *     by default (matches Suite's "all in one horizontal row"
         *     spec). Set `group_explode: true` on the home_groups entry
         *     to EXPAND instead — one HomeGroup per TileGroup (Labs uses
         *     this so each sub-title gets its own card). */
        val tileGroups:  List<TileGroup> = emptyList(),
        /** A page's OWN titled groups (`tile_groups_<page>`, e.g. Cloud ▸ WebApps), keyed by the page id like [tilesByPage]. A page
         *  with an entry here is drawn by [GroupedTilesFragment] over THESE groups, not over the section-wide [tileGroups]. */
        val tileGroupsByPage: Map<String, List<TileGroup>> = emptyMap(),
        /** Per-mode stack panels — vertical scroll of collapsable cards.
         *  When a stack_* list is non-empty for the active mode, the
         *  aggregator renders [AggregatorStackFragment] instead of the
         *  default tile grid. Both can coexist (tiles_<id> + stack_<id>). */
        val stackShared: List<StackPanel> = emptyList(),
        val stackApps:   List<StackPanel> = emptyList(),
        val stackAdmin:  List<StackPanel> = emptyList(),
        /** EVERY `stack_<page>` list, keyed by the suffix. See [tilesByPage]. */
        val stackByPage: Map<String, List<StackPanel>> = emptyMap(),
        /** EVERY `filters_<page>` toggle row, keyed by the suffix. Same
         *  page-id-is-the-data-key contract as [stackByPage]. */
        val filtersByPage: Map<String, List<StackFilter>> = emptyMap(),
        /** #1672 page id -> the page whose filters and per-page state (read marks, archive, layout) it shares
         *  (build.json `state_pages`): the Notify sub-pages are one notification centre, configured on one Configs page. */
        val statePages: Map<String, String> = emptyMap(),
        /** Old ids this section still answers to (build.json::sections[*].aliases): Boards was `infos`, and other apps
         *  deep-link `section:infos` / `page:infos/<p>`. [byId] and [canonicalPage] resolve them; nothing else does. */
        val aliases: List<String> = emptyList(),
        /** Removed page id -> the page that replaced it (build.json::sections[*].page_aliases). */
        val pageAliases: Map<String, String> = emptyMap(),
        // long_press is gone: the fan menu now renders [pages] directly, so a
        // section declares its children ONCE. See LauncherToolbarFx.
    ) {
        /** Pick the right icon for the user's current mode.
         *  Apps vs Admin fall back to [iconName] when no override exists. */
        fun iconForMode(mode: String): String = when (mode) {
            "admin" -> iconAdmin ?: iconName
            else    -> iconApps  ?: iconName
        }
    }

    /** One collapsable card in an [AggregatorStackFragment].
     *  `kind` dispatches to a body builder in that fragment. Unknown
     *  kinds fall through to a placeholder card. */
    data class StackPanel(
        val kind: String,
        val title: String,
        /** Name of the string resource that supplies [title] on screen, when
         *  the panel declares one. The card name is what the owner reads, so a
         *  card whose name is a plain word — Mail, Chat, Messenger, RSS — has to
         *  be translatable; `title` stays as the fallback for a build whose
         *  resource went missing, and as the name this file is searched by. */
        val titleRes: String = "",
        val subtitle: String = "",
        val collapsed: Boolean = false,
        /** Used by kind=link_grid (flat) — single column of links. */
        val links:   List<LinkItem>   = emptyList(),
        /** Used by kind=link_grid (grouped) — multi-column with header. */
        val columns: List<LinkColumn> = emptyList(),
        /** Used by kind=tile_row — nested mini-tiles. */
        val tiles:   List<AggTile>    = emptyList(),
        /** Used by kind=linktree_slide — id of slide in data/linktree.json. */
        val slideId: String = "",
        /** Used by kind=linktree_slide — when true, each column of the
         *  referenced slide becomes its OWN top-level collapsible panel
         *  (header = column name, body = the column's 5-col icon grid)
         *  instead of nesting all columns inside one parent card. */
        val flattenColumns: Boolean = false,
        /** Used by kind=link / openExternal pointers. */
        val url: String = "",
        val iconName: String = "",
        /** Used by kind=feed (source=github_runs/github_commits/gitea_commits)
         *  — list of repos to surface commits / workflow runs from. Each entry
         *  resolves to api.github.com/repos/<owner>/<repo>/... (or, for
         *  gitea_commits, the Gitea mirror at the same owner/repo path) at
         *  render time. */
        val repos: List<RepoRef> = emptyList(),
        /** Used by kind=stats — static label/value rows. A placeholder
         *  dashboard surface: mock numbers declared in build.json today,
         *  swapped for a live fetch once the card's module is plumbed. */
        val rows: List<StatRow> = emptyList(),
        /** Used by kind=cloud_dashboard — which cloud_services.json group(s)
         *  THIS card renders (one card per group → `group`; the Others card
         *  → `groups: [providers, mcpapi]`). */
        val dashGroupIds: List<String> = emptyList(),
        /** Used by kind=rss — which `ui.ntfy.scopes` ids this card shows.
         *  Empty means every scope, so Infra RSS stays the full browser
         *  while Apps RSS declares its personal subset here instead of
         *  carrying a second copy of the channel list (FIRE RULE #6). */
        val scopes: List<String> = emptyList(),
        /** Used by kind=class_inbox — the `ui.inbox_classes` id this card is
         *  the inbox for. The membership itself is NOT here: a package roster
         *  is a classification and belongs beside the other classifications
         *  under ui.*, where every surface and every tester can read it. */
        val classId: String = "",
        /** Used by kind=board_resources — which [com.diegonmarcos.superapp.boards.ResourcesProvider] section this card reads. */
        val resource: String = "",
        /** Which side of a page's Cloud/Phone split this panel's stream sits
         *  on. A property of the SOURCE, not of any single notification:
         *  everything the notification listener captures is from an app on
         *  this device, everything in the ntfy catalog / in-app feed / news
         *  list is from off it. Blank means unclassified, and unclassified
         *  panels are never hidden — the same fail-visible rule [NtfyScopes]
         *  applies to an unknown topic prefix. */
        val origin: String = "",
        /** Used by kind=notification_center — which STREAM this card groups.
         *  `phone` = everything the notification listener captured, grouped by
         *  the posting app; `cloud` = the ntfy channels in [scopes] plus the
         *  in-app feed, grouped by publisher; `channels` = those ntfy channels
         *  alone, one group per channel, which is what C3 Obsv shows. It is deliberately the same split
         *  as [origin] rather than a second classifier: the card renders the
         *  stream the Source toggle would hide, so the two cannot disagree. */
        val stream: String = "",
        /** #1672 notification_center only: "cloudy" | "phone" renders that AppSplit side as a real notification feed
         *  (Cloud Apps / Phone Apps Notifications on Notify), with no ntfy channels; blank keeps the stream as it was. */
        val split: String = "",
        /** #1672 notification_badges only: draw the badges as one-line ongoing items (the All page's summary). */
        val summary: Boolean = false,
        /** Id this panel answers to as an in-page anchor target. A tile
         *  declaring `target: "anchor:<this>"` scrolls here instead of
         *  navigating — see [StackAnchors]. Blank means the panel is not
         *  addressable, which is the default and costs nothing. */
        val anchor: String = "",
        /** The FURTHER anchor targets this panel provides, one per header it
         *  draws inside itself. A section declares the pages it owns; a panel
         *  declares the anchors it owns, and for the same reason — the set is
         *  readable straight out of build.json, and a tile pointing at an id
         *  nobody declares is a static error rather than a dead tap. */
        val anchors: List<PanelAnchor> = emptyList(),
        /** Retired ids of [anchor]: an `anchor:<alias>` link (an old build's deep link) lands on this panel. */
        val aliases: List<String> = emptyList(),
        /** Used by kind=feed — which fetcher builds this card's rows:
         *  github_runs | github_commits | gitea_commits | dagu_runs. Blank
         *  renders a visible "unknown source" hint rather than nothing, same
         *  fail-visible rule as an unrecognized `kind`. */
        val source: String = "",
        /** Used by kind=feed (rows per repo, or total rows for a merged
         *  source) and kind=notification_center stream=channels (messages
         *  per channel group). 0 means "use that renderer's own default",
         *  not "show nothing" — a panel that forgets to declare it must
         *  still render. */
        val limit: Int = 0,
        /** Draw this panel ABOVE the page's filter row instead of below it.
         *  Notify's persistent-badges box is the case (#580): the badges are
         *  the first thing on the page, the Filters that narrow the cards
         *  come after them. Absent means below, which is every other panel. */
        val aboveFilters: Boolean = false,
        /** Draw this panel in the page's collapsed SETTINGS section at the very bottom, below every card, the Archive
         *  and the page actions (#1068: Notify is a page to look at, its controls come last). */
        val bottom: Boolean = false,
        /** Used by kind=entry (Cloud > Lnktree pages) - WHERE the entry leads, exactly one of: [site] (the label of a
         *  data/linktree.json link), [registry] (a code of ui.app_urls.registry_sites) or [repo] (+ optional [path]
         *  under ui.app_urls.repo_base). None resolved, or [planned], and the entry is drawn greyed with its [note]. */
        val site: String = "",
        val registry: String = "",
        val repo: String = "",
        val path: String = "",
        val planned: Boolean = false,
        val note: String = "",
    )

    /** One declared in-panel anchor: the [id] tiles point at, plus the header
     *  it lands on. [group] alone binds to a cloud_services.json group header;
     *  adding [subgroup] binds to a sub-header under that group. The id is
     *  data, never derived from a label — renaming a header cannot silently
     *  rename an anchor, it can only break this binding, which the checker in
     *  test/test-stack-anchors-declared.sh catches. */
    data class PanelAnchor(
        val id: String,
        val group: String = "",
        val subgroup: String = "",
    )

    /** One toggle in a page's `filters_<page id>` row. The filter IDS are the
     *  contract [AggregatorStackFragment] implements (sort|source|show); the
     *  labels, the option set and the default are data, so dropping an option
     *  is a build.json edit. An unknown id parses fine and is simply never
     *  read — a stray filter is inert, not a crash. */
    data class StackFilter(
        val id: String,
        val label: String,
        val default: String,
        val options: List<FilterOption>,
    )

    /** One choice inside a [StackFilter]. */
    data class FilterOption(val id: String, val label: String)

    /** One label/value line in a kind=stats dashboard card. */
    data class StatRow(val label: String, val value: String)

    // ── Cloud dashboard model (data/cloud_services.json) ─────────────────
    data class CloudDash(val groups: List<CloudGroup>)
    data class CloudGroup(
        val id: String, val label: String, val icon: String,
        val subgroups: List<CloudSub>, val providers: List<DashProvider>,
    )
    data class CloudSub(val label: String, val icon: String, val containers: List<CloudContainer>)
    /** A dashboard entry. When [external] the url is a full link opened
     *  directly with no status light (S3 / Google Workspace / consoles);
     *  otherwise url is a {name}.mesh.diegonmarcos.com host pinged on [port] + opened as https. */
    data class CloudContainer(
        val name: String, val label: String, val url: String,
        val port: Int, val external: Boolean,
        /** Optional explicit open-URL (e.g. a VM dashboard http://wg_ip:7680).
         *  When set, tap opens this verbatim while the status light still pings
         *  [url]:[port]. Empty → tap opens https://[url] (or [url] if external). */
        val link: String,
    )
    /** One external provider console in the Cloud dashboard Providers group. */
    data class DashProvider(val label: String, val url: String)

    /** One row in a kind=repos / gha_runs panel. `label` is the short
     *  display name; `owner`/`repo` build the API URL. */
    data class RepoRef(val owner: String, val repo: String, val label: String)

    data class LinkItem(
        val label: String,
        val url:   String,
        val icon:  String = "",
    )

    data class LinkColumn(
        val header:    String,
        val headerUrl: String = "",
        val links:     List<LinkItem>,
    )

    /** One slide from data/linktree.json (mirror of projects.json). */
    data class LinktreeSlide(
        val id:    String,
        val title: String,
        val columns: List<LinkColumn>,
    )

    /** One tile in an aggregator section. `target` follows the existing
     *  onTileClicked grammar — section:X | page:X/Y | action:X. */
    data class AggTile(
        val id: String,
        val label: String,
        val iconName: String,
        val target: String,
        /** A rule drawn BETWEEN two tiles, not a tile. It carries a label and
         *  nothing else — no icon, no target — and every surface that treats
         *  tiles as destinations drops it, so it exists only where tiles are
         *  laid out in a row. Declared as `"separator": true` in build.json.
         *
         *  It has to be its own flag rather than "a tile with a blank target":
         *  target already defaults to blank, so that reading would silently
         *  reclassify any tile whose target was lost in an edit as decoration
         *  instead of failing. */
        val separator: Boolean = false,
        /** #1627 a STRONGER separator: the double '||' group rule. Only read
         *  when [separator] is true; `"double": true` in build.json makes
         *  [TileDivider] draw a bolder rule than the single '|'. A variant of
         *  the separator, never its own tile — every surface that drops a
         *  separator drops this with it. */
        val double: Boolean = false,
        /** The tiles INSIDE this one, when it is a folder rather than a
         *  destination. A non-empty list is what MAKES a tile a folder: the
         *  renderer opens a popup listing these instead of dispatching
         *  [target], so a folder carries no target of its own — one that also
         *  navigated somewhere would make the first tap ambiguous. Declared as
         *  a nested `"tiles"` array in build.json, the same shape as this one,
         *  so a folder is a tile holding tiles rather than a new concept. */
        val children: List<AggTile> = emptyList(),
        /** How the folder popup lays [children] out: `""` is the icon grid
         *  (what a handful of apps wants), `"table"` is one row per entry.
         *  Sixteen task models cannot be told apart by picture, which is why
         *  S-LLM asks for the table. `"children_ui"` in build.json. */
        val childrenUi: String = "",
        /** The small line ABOVE [label] in a table row — the category the row
         *  belongs to. Empty everywhere else. `"caption"` in build.json. */
        val caption: String = "",
        /** The value at the END of a table row — for S-LLM, which model
         *  answers that task. Empty everywhere else. `"note"` in build.json. */
        val note: String = "",
        /** false = draw the glyph in its own colours instead of the white
         *  every tile glyph is tinted. Cloud Search's tile is the case: its
         *  glyph IS the mockup's gradient, and a tint flattens it to a
         *  silhouette. `"tint": false` in build.json (default true). */
        val tint: Boolean = true,
        /** `"coming_soon": true` in build.json (#1476): a declared placeholder for an app that does not exist yet. It is drawn
         *  gray, ignores taps and is no destination (no install, no launch). */
        val comingSoon: Boolean = false,
        /** A drawable already resolved by the page builder (Configs' grid, whose tiles arrive with their icon); 0 = resolve [iconName]. */
        @androidx.annotation.DrawableRes val iconRes: Int = 0,
        /** An app's OWN icon shipped as an asset (Phone ▸ WebApps: assets/webapp-icons/<pkg>.png, fetched by data/fetch-phone-webapp-icons.py);
         *  blank = [iconName]. When the asset is missing the tile draws a letter tile, never a shared glyph. */
        val iconAsset: String = "",
        /** `"fallback"` in build.json: the `intent:` target to open when [target] resolves to no activity on this device (the tile's parent
         *  Settings screen). PhoneConfigIntents picks one at render time; with none resolvable the tile is drawn disabled. */
        val fallback: String = "",
    ) {
        /** What can actually be OPENED from this tile: itself when it is a
         *  destination, and its [children] when it is a folder. A folder
         *  carries no target of its own, so a reader that kept the folder in
         *  its list would hold an entry resolving to nothing while the real
         *  entries sat one level down, unseen — which is exactly how the
         *  edge-menu resolver lost `AI Claude` the day it moved into `B-LLM`.
         *  Recursive because a folder inside a folder is legal in the schema,
         *  not because one exists today. */
        val destinations: List<AggTile> get() =
            if (comingSoon) emptyList()
            else if (children.isEmpty()) listOf(this)
            else children.filterNot { it.separator }.flatMap { it.destinations }
    }

    /** A themed sub-group of an aggregator section's tile list. */
    /** [wrap] = the strip wraps onto further lines instead of scrolling sideways (`"wrap": true`; Phone ▸ Configs). */
    data class TileGroup(val title: String, val tiles: List<AggTile>, val glyph: String = "", val wrap: Boolean = false) {
        /** [tiles] minus the separators — the ones that actually go somewhere.
         *  Only a renderer laying this group out as a ROW wants [tiles]; every
         *  other reader is asking "what can be opened from here", and a rule
         *  drawn between two icons is not an answer to that. */
        // A folder is no more a destination than a separator is: see
        // [AggTile.destinations], which substitutes its children for it.
        val destinations: List<AggTile> get() =
            tiles.filterNot { it.separator }.flatMap { it.destinations }
    }

    /** #1848 one row of a section's tab strip: its label and the ids of the pages it holds, in order. */
    data class RowGroup(val id: String, val label: String, val pageIds: List<String>)

    data class Page(
        val id: String,
        val label: String,
        val iconName: String?,
        /** Second-level children. Two sources in build.json::pages[X]:
         *  `sub_pages` (e.g. mail Settings → 11 FragmentOptions* tabs) or
         *  `menu` (e.g. mail More → 8 overflow items). Both flatten into
         *  this single list — the drawer treats them identically. */
        val subPages: List<Page> = emptyList(),
        /** Optional click target — when set, tapping this page DOES NOT
         *  open a sub-fragment but instead dispatches via the same
         *  grammar [MainActivity.onTileClicked] uses: section: / page: /
         *  action: / http: / intent:// / stub:. Used by the Config
         *  section (Update / Import / Linktree are pages with an
         *  `action` so the section's tile grid behaves like the old
         *  home_actions array). */
        val action: String = "",
        /** True ⇒ this page is a FACET of its aggregator section: it renders
         *  the section's own `tiles_<id>` / `stack_<id>` / `tile_groups` data
         *  ([LauncherNavController.aggregatorPage]) instead of a
         *  [SectionPages] factory. Declared in build.json so no page id is
         *  hardcoded in Kotlin — Cloud's `cloud`/`labs`/`c3` are facets while
         *  its `quant`, `circus`, … siblings are ordinary content pages. */
        val facet: Boolean = false,
        /** True ⇒ this page has NO child pages and NO sub-tab row, whatever the shared nav would add (`no_subtabs` in build.json).
         *  Cloud ▸ WebApps and Phone ▸ WebApps declare it: the parser drops `sub_pages`/`menu`/`tabs`/`hub_sections` for them, so no
         *  second tab row can be drawn under the section's own strip. Guarded by WebAppsNoSubtabsTest. */
        val noSubtabs: Boolean = false,

        /** Apps/Admin mode this page SELECTS when opened, declared in
         *  build.json as `mode`. Used to be inferred from the page id — the
         *  id had to stay literally "apps"/"admin" or nothing ever switched
         *  mode again, which is why Labs' C3 page was still called `admin`
         *  long after its label moved. Declaring it frees the id to say what
         *  the page IS. Blank ⇒ opening the page leaves the mode alone. */
        val mode: String = "",

        /** When set, this page IS the web page at this URL — rendered by
         *  [WebPageFragment], no Kotlin screen needed. Cloud ▸ Linktree is
         *  the case: the linktree is a maintained site, and porting it to
         *  tiles meant keeping two copies of one link list in step forever. */
        val url: String = "",

        /** When set, this page renders THAT section's own page grid (Pages +
         *  Actions) instead of a list of its own — so a tab can BE another
         *  section rather than a second copy of it that drifts. Cloud ▸
         *  Configs is the case. */
        val mirrorSection: String = "",

        /** `<section>/<page>` — this facet IS that ONE page, rendered by that
         *  page's own fragment. The page-level twin of [mirrorSection], and it
         *  exists for the same reason: a tab that IS the other surface cannot
         *  drift from it, a second copy of it always does.
         *
         *  Configs ▸ Home ▸ Notify is the case. [mirrorSection] could not
         *  serve it — Notify is a six-page section, so mirroring the SECTION
         *  puts its own tab strip inside ours, and the ask was for the one
         *  ntfy page. Mirroring the PAGE hands back exactly the fragment
         *  `page:communication/my-rss` opens, cards and filter row and all,
         *  with stack_my-rss still declared by the section that owns it. */
        val mirrorPage: String = "",

        /** #1848 `redirect` ("section/page"): this page is not drawn, a link to it opens THAT page ([canonicalPage]). Configs >
         *  Launcher > Notify redirects to Notify so there is one Notify page, with its full sub-page menu. */
        val redirect: String = "",

        /** When set, this facet appends THAT section's Actions (its
         *  `is_action` pages plus its star extras) under an Actions heading,
         *  below its own tiles. Phone ▸ Configs is the case: Android's
         *  settings screens are its own content, the actions are not. */
        val actionsFromSection: String = "",

        /** true = routable but NOT listed as a child of its section. Cloud's
         *  five subject Labs (quant, circus, …) already render inside the Labs
         *  facet via tiles_labs; listing them again made Cloud eight
         *  top-level children instead of Cloud | Labs | C3. `page:cloud/quant`
         *  still resolves — see [Section.allPages]. */
        val hidden: Boolean = false,
        /** `hidden_on` (#1943): surfaces that do NOT draw this page though it stays listed everywhere else (Home Apps row, Canopus arc,
         *  Sirius tree, hubs). `setup` = the Setup page grid ([LauncherNavController.sectionGrid]). */
        val hiddenOn: List<String> = emptyList(),
        /** A thin `|` between two runs of tiles in the Configs page grid (same element as the
         *  Data Apps `separator`); never a destination, so the Home row skips it. */
        val separator: Boolean = false,
        /** `separator_before` in build.json: the page strip draws a "|" group separator just before this page. */
        val separatorBefore: Boolean = false,

        /** Page ids of THIS section that this page renders behind one tab
         *  strip, in strip order — the page-level twin of
         *  [Section.tabs]. Configs ▸ Launcher is the case: Theme and One-Hand
         *  are one decision, so they are one page with two tabs rather than
         *  two sibling tiles. Empty ⇒ an ordinary page.
         *
         *  A tab is a REAL declared page (normally `hidden`), never an inline
         *  label: that is what keeps `page:<section>/<tab>` a live target
         *  after the tab stops being its own entry — see
         *  [tabOwnerOf] and [LauncherNavController.openSectionPage]. */
        val tabs: List<String> = emptyList(),
        /** true = this entry DOES something and returns (Update All, ...)
         *  rather than opening a page. Declared, not inferred: `import`,
         *  `keyboard` and `constellation` all carry an action: target yet
         *  open real UI, so the target prefix is the wrong signal. Drives
         *  the Pages/Actions split in the Configs grid and the ArcMenu's
         *  outer/inner arcs. */
        val isAction: Boolean = false,

        /** true = this page's tile starts a new row in its section's grid.
         *  The row shape of a grid is a layout decision, so it is declared
         *  beside the order it applies to rather than inferred from a tile
         *  count that changes the moment a page is added. */
        val rowBreak: Boolean = false,

        /** Heading this page's tile sits under in its section's grid, and
         *  [subgroup] the heading below that — the TWO declared levels of the
         *  Configs grid (#649: Launcher; Setup ▸ Apps / Observability).
         *
         *  The WORDS live here, never in Kotlin, exactly as [label] does for a
         *  page name — [LauncherNavController.sectionGrid] passes them through
         *  and [TileGridFragment] prints them verbatim. A run of consecutive
         *  pages carrying the same pair IS the group, so the order of
         *  `pages` in build.json is the order of the headings and there is no
         *  parallel group map to disagree with it.
         *
         *  Blank ⇒ the default Pages heading, which is every other section. */
        val group: String = "",
        val subgroup: String = "",

        /** Names of the settings this page holds, declared as `settings` in build.json: what the Configs search finds
         *  besides the page's own name (#1076). Empty ⇒ the page is found by its name alone. */
        val settings: List<String> = emptyList(),

        /** `<sectionId>/<tile group title>` whose tiles this page opens with,
         *  as an app row. A REFERENCE to the canonical list, never a copy:
         *  Drive ▸ Connections names Cloud ▸ Apps ▸ Data Apps, so the row the
         *  launcher draws and the row this page draws cannot drift apart, and
         *  adding an app to that group adds it to both. Blank ⇒ no app row. */
        val appsFromTileGroup: String = "",

        /** Extra tiles for that app row, each `<sectionId>/<tileId>`, for the
         *  ones that belong on the page but live in another group — PM Boards
         *  sits in Tools Dashboards, not Data Apps. Addressed by id so the
         *  reference survives the group being retitled or reordered. */
        val appsExtraTileIds: List<String> = emptyList(),

        /** `hub_sections` (#1545, #1548): this page IS a hub over those subgroups of its own section — one titled icon-grid
         *  section per entry, in this order, each listing every other visible page declared with that [subgroup]
         *  ([hubSections]). Empty ⇒ an ordinary page. */
        val hubSections: List<String> = emptyList(),

        /** `hub_pages` (#1719): ids of HIDDEN pages of the section that a hub still lists as tiles next to this page (the Agents hub's Network
         *  section keeps listing Apps Access, a hidden page, next to the visible Network tiles; #1737). */
        val hubPages: List<String> = emptyList(),
    )

    /** App-level action tile shown in the Home master TileGrid below the
     *  section tiles. `actionType` is the dispatcher key in MainActivity. */
    data class Action(
        val id: String,
        val label: String,
        val iconName: String,
        val actionType: String,
    )

    data class Sample(val title: String, val subtitle: String)

    /** A grouped Home tile — `id` is "section:<X>" or "page:<sec>/<page>",
     *  same format MainActivity.onTileClicked already understands.
     *  iconApps / iconAdmin are optional per-mode overrides; null falls
     *  back to iconName. Resolve via [HomeTile.iconForMode] at render time. */
    data class HomeTile(
        val id: String,
        val label: String,
        val iconName: String,
        val iconApps: String? = null,
        val iconAdmin: String? = null,
        /** Optional positional hint used ONLY on the explicit `tiles`
         *  entries of a home_groups row that ALSO declares
         *  `tiles_from_section`. When non-blank, the tile is inserted
         *  right after the derived tile whose id matches. Blank =
         *  appended at the end of the group (legacy behaviour). */
        val insertAfterId: String = "",
    ) {
        /** Pick the right icon for the user's current mode. Apps vs Admin
         *  fall back to the unconditional iconName when no override exists. */
        fun iconForMode(mode: String): String = when (mode) {
            "admin" -> iconAdmin ?: iconName
            else    -> iconApps  ?: iconName  // "apps" or anything else
        }
    }
    /** A Home Apps group. [scroll] is "horizontal" when the row should
     *  scroll horizontally instead of wrapping at the 5-col grid limit
     *  — typical use case is a long Suite row that doesn't deserve its
     *  own multi-row block on the Home screen. Null = normal grid wrap. */
    data class HomeGroup(
        val title: String,
        val tiles: List<HomeTile>,
        val scroll: String? = null,
    )

    /** wg-mesh/v1 node — one row in the WG mesh status table. */
    data class MeshNode(
        val name: String,
        val role: String,           // hub | spoke | client
        val alias: String,
        val publicIp: String,
        val wgIp: String,
        val region: String,
        val provider: String,
        val os: String,
        val publicKeyFp: String,
        val portsPublic: List<String>,
        val wstunnelServer: Boolean,
        val wstunnelClient: Boolean,
    )
    /** A peering relationship between two mesh nodes. */
    data class MeshPeer(
        val from: String,
        val to: String,
        val allowedIps: List<String>,
        val keepalive: Int,
    )
    /** WireGuard transport (wg0 direct UDP, wg0-tcp wstunnel fallback). */
    data class MeshTransport(
        val name: String,
        val label: String,
        val protocol: String,
        val port: Int,
        val endpoint: String,
        val primary: Boolean,
        val fallback: Boolean,
        val activePeers: Int,
        val useCase: String,
    )
    /** Whole wg-mesh/v1 snapshot. */
    data class Mesh(
        val nodes: List<MeshNode>,
        val peers: List<MeshPeer>,
        val transports: List<MeshTransport>,
    )

    /** One row of the C3/Health public-services table. */
    data class PublicService(
        val name: String,
        val service: String,
        val vm: String,
        val publicUrl: String,
        val auth: String,
        val privateDns: String,
        val category: String,
    )
    /** One mail account declared in build.json::ui.mail_accounts.
     *  `kind` picks the transport (jmap | imap | imaps | exchange).
     *  Today the libs:mail JMAP slice is the only one with full
     *  transport support; IMAP accounts surface as "open inbox" rows
     *  until the IMAP slice lands. */
    data class MailAccount(
        val id:      String,
        val label:   String,
        val kind:    String,    // jmap | imap | imaps | exchange
        val server:  String,    // JMAP base / IMAP host
        val user:    String,
        val imapPort: Int = 0,
        val smtpPort: Int = 0,
        val icon:    String = "",
    )

    /** One companion Android app the launcher opens INSTEAD of an in-app
     *  fragment (build.json::ui.external_apps). A tile target of
     *  `extapp:<id>/<forkKey>` resolves to one of these: [MainActivity.
     *  launchExternalApp] tries `forks[forkKey]`, then [hubPackage], then —
     *  if neither is installed — installs [installApkUrl] (a direct APK URL,
     *  e.g. a GitHub release asset) targeting [installPackage] via libs:updater.
     *  Cloud-Comms is the constellation hub + 3 fork APKs. */
    data class ExternalApp(
        val id: String,
        val label: String,
        val hubPackage: String,
        /** Real installed package of a resigned STOCK upstream APK that is not
         *  repackaged to [hubPackage] yet (matrix=io.element.android.x,
         *  chat=com.mattermost.rnbeta) — same concept as Fleet.App.altId.
         *  Without it the tile can't see the store-installed app and offers a
         *  reinstall of something already on the device. */
        val altPackage: String,
        val installApkUrl: String,
        val installPackage: String,
        /** forkKey → fork applicationId (mail/chat/matrix). */
        val forks: Map<String, String>,
        /** #1736 the app's own Actions in the Cloud tap menu (label + tile-grammar target), declared in
         *  ui.external_apps[].actions; deep-link tiles of the app add theirs (CloudAppMenu.actionsOf). */
        val actions: List<AppAction> = emptyList(),
    )

    /** One declared app action: a [label] and the tile-grammar [target] it dispatches. */
    data class AppAction(val label: String, val target: String)

    /** One row of the C3/Health private-services table. */
    data class PrivateService(
        val name: String,
        val service: String,
        val vm: String,
        val privateDns: String,
        val protocol: String,
        val category: String,
        val dbEngine: String,
    )

    @Volatile private var cached:         List<Section>?           = null
    @Volatile private var cachedActions:  List<Action>?            = null
    @Volatile private var cachedSamples:  Map<String, List<Sample>>? = null
    @Volatile private var cachedGroups:   List<HomeGroup>?         = null
    @Volatile private var cachedMesh:     Mesh?                    = null
    @Volatile private var cachedSvcPub:   List<PublicService>?     = null
    @Volatile private var cachedSvcPriv:  List<PrivateService>?    = null
    @Volatile private var cachedLinktree: Map<String, LinktreeSlide>? = null
    @Volatile private var cachedMail:     List<MailAccount>?           = null
    @Volatile private var cachedExtApps:  List<ExternalApp>?           = null

    /** Decode a baked BuildConfig blob. A Java string constant tops out at
     *  65,535 bytes and ui.sections had eaten all but 1,399 of them, so
     *  app/build.gradle now deflates that one before base64 — 64,136 bytes
     *  down to 12,260. The gzip magic is the switch rather than a flag,
     *  because the dozen blobs still baked plain must keep decoding and the
     *  next one to approach the wall should need no change on this side. */
    /** The app context for the runtime datasets read below: set by [App] at start; the process's own application otherwise. */
    @Volatile var appContext: Context? = null
    private fun datasetContext(): Context? = appContext ?: runCatching {
        Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Context
    }.getOrNull()

    /** #1477 (runtime-data guard D3) Phone > WebApps' declaration: the shared tier-3 dataset phone-webapps served by Cloud Store (FleetData),
     *  until then its byte-identical cold-start seed `seed/phone-webapps.json`. No longer a BuildConfig field. Null when there is no context. */
    private fun phoneWebAppsJson(): String? {
        val app = datasetContext()?.applicationContext ?: return null
        return runCatching { com.diegonmarcos.superapp.fleetdata.FleetData.get(app, "phone-webapps") { it } }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: runCatching { app.assets.open("seed/phone-webapps.json").bufferedReader().use { it.readText() } }.getOrNull()
    }

    fun unbake(b64: String): String {
        val raw = Base64.decode(b64, Base64.NO_WRAP)
        if (raw.size < 2 || raw[0] != 0x1f.toByte() || raw[1] != 0x8b.toByte())
            return String(raw, Charsets.UTF_8)
        return java.util.zip.GZIPInputStream(raw.inputStream()).use {
            it.readBytes().toString(Charsets.UTF_8)
        }
    }

    /**
     * #868 THE navigation declaration, read through libs:bottomnav's [NavDecl]: ui.bottom_nav, the
     * section ids and the page tree (id/label/icon/action, nested pages) exactly as every other app
     * reads them. [all] below is the SuperApp-only EXTENSION of that same JSON: the facet / tile /
     * stack / mode / mirror keys no other app has, so the fleet dialect stays one dialect and this
     * file is only the thin wrapper that adds what only the launcher needs.
     */
    val nav: NavDecl by lazy {
        NavDecl.parse(JSONArray(unbake(BuildConfig.UI_SECTIONS_B64)), BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION)
    }

    fun all(): List<Section> {
        cached?.let { return it }
        val json = unbake(BuildConfig.UI_SECTIONS_B64)
        val arr = JSONArray(json)
        val parsed = mutableListOf<Section>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)

            val pages = mutableListOf<Page>()
            o.optJSONArray("pages")?.let { pa ->
                for (j in 0 until pa.length()) {
                    val po = pa.getJSONObject(j)
                    val pIcon = po.optString("icon", "").takeIf { it.isNotEmpty() }
                    val subs = mutableListOf<Page>()
                    val noSubtabs = po.optBoolean("no_subtabs", false)
                    // Two equivalent shapes — sub_pages OR menu.
                    val subArr = po.optJSONArray("sub_pages") ?: po.optJSONArray("menu")
                    if (subArr != null && !noSubtabs) {
                        for (k in 0 until subArr.length()) {
                            val so = subArr.getJSONObject(k)
                            val sIcon = so.optString("icon", "").takeIf { it.isNotEmpty() }
                            subs.add(Page(so.getString("id"), so.getString("label"), sIcon))
                        }
                    }
                    pages.add(Page(
                        id       = po.getString("id"),
                        label    = po.getString("label"),
                        iconName = pIcon,
                        subPages = subs,
                        action   = po.optString("action", ""),
                        facet    = po.optBoolean("facet", false),
                        noSubtabs = noSubtabs,
                        mode     = po.optString("mode", ""),
                        // `webapps_base` + `webapps_path` is the ONE declaration of the web apps' address (Cloud ▸ WebApps).
                        url      = po.optString("url", "").ifBlank {
                            po.optString("webapps_base", "").trimEnd('/').let { b ->
                                if (b.isBlank()) "" else "$b/${po.optString("webapps_path", "").trimStart('/')}"
                            }
                        },
                        mirrorSection = po.optString("mirror_section", ""),
                        mirrorPage = po.optString("mirror_page", ""),
                        redirect = po.optString("redirect", ""),
                        actionsFromSection = po.optString("actions_from_section", ""),
                        hidden   = po.optBoolean("hidden", false),
                        hiddenOn = po.optJSONArray("hidden_on")?.let { ha -> (0 until ha.length()).map { ha.getString(it) } }.orEmpty(),
                        separator = po.optBoolean("separator", false),
                        separatorBefore = po.optBoolean("separator_before", false),
                        tabs     = po.optJSONArray("tabs")?.takeUnless { noSubtabs }?.let { ta ->
                            (0 until ta.length()).map { ta.getString(it) }
                        }.orEmpty(),
                        isAction = po.optBoolean("is_action", false),
                        rowBreak = po.optBoolean("row_break", false),
                        group    = po.optString("group", ""),
                        subgroup = po.optString("subgroup", ""),
                        settings = po.optJSONArray("settings")?.let { sa -> (0 until sa.length()).map { sa.getString(it) } }.orEmpty(),
                        hubSections = po.optJSONArray("hub_sections")?.takeUnless { noSubtabs }?.let { ha -> (0 until ha.length()).map { ha.getString(it) } }.orEmpty(),
                        hubPages = po.optJSONArray("hub_pages")?.let { ha -> (0 until ha.length()).map { ha.getString(it) } }.orEmpty(),
                        appsFromTileGroup = po.optString("apps_from_tile_group", ""),
                        appsExtraTileIds = po.optJSONArray("apps_extra_tile_ids")?.let { ea ->
                            (0 until ea.length()).map { ea.getString(it) }
                        }.orEmpty(),
                    ))
                }
            }

            val kids = mutableListOf<String>()
            o.optJSONArray("drawer_default_children")?.let { ka ->
                for (j in 0 until ka.length()) kids.add(ka.getString(j))
            }

            // `module` may be JSON null (e.g. the master Home index). org.json
            // surfaces it as the string "null" via optString → normalize.
            val rawModule = o.optString("module", "")
            val module = rawModule.takeIf { it.isNotEmpty() && it != "null" }

            fun parseTilesInline(ta: org.json.JSONArray?): List<AggTile> {
                ta ?: return emptyList()
                val out = mutableListOf<AggTile>()
                for (j in 0 until ta.length()) {
                    val t = ta.getJSONObject(j)
                    out.add(
                        AggTile(
                            id        = t.optString("id", t.optString("label", "")),
                            label     = t.getString("label"),
                            iconName  = t.optString("icon", "ic_settings"),
                            target    = t.optString("target", ""),
                            separator = t.optBoolean("separator", false),
                            double    = t.optBoolean("double", false),
                            // A folder's entries are the same shape as a tile,
                            // so this reads them with itself rather than with a
                            // second parser that would drift from this one.
                            children   = parseTilesInline(t.optJSONArray("tiles")),
                            childrenUi = t.optString("children_ui", ""),
                            caption    = t.optString("caption", ""),
                            note       = t.optString("note", ""),
                            tint       = t.optBoolean("tint", true),
                            comingSoon = t.optBoolean("coming_soon", false),
                            fallback   = t.optString("fallback", ""),
                        )
                    )
                }
                return out
            }

            /** Every key with [prefix], keyed by what follows it — so
             *  `tiles_cloud-rss` becomes tilesByPage["cloud-rss"] without a
             *  Kotlin change. The page id in build.json IS the data key; that
             *  is the whole contract, and it means adding a facet page is a
             *  build.json edit rather than a new field here. */
            fun <T> parseByPage(prefix: String, read: (String) -> List<T>): Map<String, List<T>> {
                val out = LinkedHashMap<String, List<T>>()
                val it = o.keys()
                while (it.hasNext()) {
                    val key = it.next()
                    if (!key.startsWith(prefix)) continue
                    val page = key.removePrefix(prefix)
                    if (page.isBlank()) continue
                    val v = read(key)
                    if (v.isNotEmpty()) out[page] = v
                }
                return out
            }

            fun parseTiles(arrName: String): List<AggTile> =
                parseTilesInline(o.optJSONArray(arrName))

            /** sections[].tile_groups[*] = {title, tiles:[…]} */
            fun parseTileGroups(arrName: String): List<TileGroup> {
                val arr = o.optJSONArray(arrName) ?: return emptyList()
                val out = mutableListOf<TileGroup>()
                for (j in 0 until arr.length()) {
                    val g = arr.getJSONObject(j)
                    out.add(TileGroup(
                        title = g.optString("title", ""),
                        tiles = parseTilesInline(g.optJSONArray("tiles")),
                        glyph = g.optString("glyph", ""),
                    ))
                }
                return out
            }

            fun parseLinks(arr: org.json.JSONArray?): List<LinkItem> {
                arr ?: return emptyList()
                val out = mutableListOf<LinkItem>()
                for (j in 0 until arr.length()) {
                    val l = arr.getJSONObject(j)
                    out.add(LinkItem(
                        label = l.optString("label", ""),
                        url   = l.optString("url", ""),
                        icon  = l.optString("icon", ""),
                    ))
                }
                return out
            }

            fun parseColumns(arr: org.json.JSONArray?): List<LinkColumn> {
                arr ?: return emptyList()
                val out = mutableListOf<LinkColumn>()
                for (j in 0 until arr.length()) {
                    val c = arr.getJSONObject(j)
                    out.add(LinkColumn(
                        header    = c.optString("header", ""),
                        headerUrl = c.optString("header_url", ""),
                        links     = parseLinks(c.optJSONArray("links")),
                    ))
                }
                return out
            }

            fun parseStack(arrName: String): List<StackPanel> {
                val sa = o.optJSONArray(arrName) ?: return emptyList()
                val out = mutableListOf<StackPanel>()
                for (j in 0 until sa.length()) {
                    val p = sa.getJSONObject(j)
                    // Optional repos array for kind=repos / gha_runs.
                    val reposJson = p.optJSONArray("repos")
                    val reposList = mutableListOf<RepoRef>()
                    if (reposJson != null) {
                        for (k in 0 until reposJson.length()) {
                            val r = reposJson.getJSONObject(k)
                            reposList += RepoRef(
                                owner = r.optString("owner", ""),
                                repo  = r.optString("repo", ""),
                                label = r.optString("label", r.optString("repo", "")),
                            )
                        }
                    }
                    // Optional rows array for kind=stats (label/value lines).
                    val rowsJson = p.optJSONArray("rows")
                    val rowsList = mutableListOf<StatRow>()
                    if (rowsJson != null) {
                        for (k in 0 until rowsJson.length()) {
                            val r = rowsJson.optJSONObject(k) ?: continue
                            val lbl = r.optString("label"); val v = r.optString("value")
                            if (lbl.isNotBlank()) rowsList += StatRow(lbl, v)
                        }
                    }
                    // kind=cloud_dashboard — which cloud_services.json group(s)
                    // this card renders: `group` (string) or `groups` (array).
                    val dashGroupIds = mutableListOf<String>()
                    p.optString("group", "").takeIf { it.isNotBlank() }?.let(dashGroupIds::add)
                    p.optJSONArray("groups")?.let { ga ->
                        for (m in 0 until ga.length()) ga.optString(m).takeIf { it.isNotBlank() }?.let(dashGroupIds::add)
                    }
                    // kind=rss — the ntfy scope ids this card renders; absent
                    // means all of them.
                    // The anchors this panel declares it provides. An entry
                    // without an id is not addressable, so it is dropped.
                    val panelAnchors = mutableListOf<PanelAnchor>()
                    p.optJSONArray("anchors")?.let { aa ->
                        for (m in 0 until aa.length()) {
                            val a = aa.optJSONObject(m) ?: continue
                            val aid = a.optString("id", "")
                            if (aid.isBlank()) continue
                            panelAnchors += PanelAnchor(
                                id       = aid,
                                group    = a.optString("group", ""),
                                subgroup = a.optString("subgroup", ""),
                            )
                        }
                    }
                    val scopeIds = mutableListOf<String>()
                    p.optJSONArray("scopes")?.let { sa ->
                        for (m in 0 until sa.length()) sa.optString(m).takeIf { it.isNotBlank() }?.let(scopeIds::add)
                    }
                    out.add(StackPanel(
                        kind            = p.optString("kind", "placeholder"),
                        title           = p.optString("title", ""),
                        titleRes        = p.optString("title_res", ""),
                        subtitle        = p.optString("subtitle", ""),
                        collapsed       = p.optBoolean("collapsed", false),
                        links           = parseLinks(p.optJSONArray("links")),
                        columns         = parseColumns(p.optJSONArray("columns")),
                        tiles           = parseTilesInline(p.optJSONArray("tiles")),
                        slideId         = p.optString("slide_id", ""),
                        flattenColumns  = p.optBoolean("flatten_columns", false),
                        url             = p.optString("url", ""),
                        iconName        = p.optString("icon", ""),
                        repos           = reposList,
                        rows            = rowsList,
                        dashGroupIds    = dashGroupIds,
                        scopes          = scopeIds,
                        origin          = p.optString("origin", ""),
                        stream          = p.optString("stream", ""),
                        split           = p.optString("split", ""),
                        summary         = p.optBoolean("summary", false),
                        anchor          = p.optString("anchor", ""),
                        anchors         = panelAnchors,
                        aliases         = p.optJSONArray("aliases")?.let { aa -> (0 until aa.length()).map { aa.optString(it) }.filter { it.isNotBlank() } } ?: emptyList(),
                        source          = p.optString("source", ""),
                        classId         = p.optString("class", ""),
                        resource        = p.optString("resource", ""),
                        limit           = p.optInt("limit", 0),
                        aboveFilters    = p.optBoolean("above_filters", false),
                        bottom          = p.optBoolean("bottom", false),
                        site            = p.optString("site", ""),
                        registry        = p.optString("registry", ""),
                        repo            = p.optString("repo", ""),
                        path            = p.optString("path", ""),
                        planned         = p.optBoolean("planned", false),
                        note            = p.optString("note", ""),
                    ))
                }
                return out
            }

            /** sections[].filters_<page>[*] = {id, label, default, options:[…]} */
            fun parseFilters(arrName: String): List<StackFilter> {
                val fa = o.optJSONArray(arrName) ?: return emptyList()
                val out = mutableListOf<StackFilter>()
                for (j in 0 until fa.length()) {
                    val f = fa.optJSONObject(j) ?: continue
                    val id = f.optString("id", "")
                    if (id.isBlank()) continue
                    val oa = f.optJSONArray("options")
                    val opts = mutableListOf<FilterOption>()
                    for (k in 0 until (oa?.length() ?: 0)) {
                        val op = oa!!.optJSONObject(k) ?: continue
                        val oid = op.optString("id", "")
                        if (oid.isNotBlank()) opts += FilterOption(oid, op.optString("label", oid))
                    }
                    // A toggle with fewer than two choices is not a toggle;
                    // rendering it would be a button that does nothing.
                    if (opts.size < 2) continue
                    out += StackFilter(
                        id      = id,
                        label   = f.optString("label", id),
                        default = f.optString("default", opts.first().id),
                        options = opts,
                    )
                }
                return out
            }

            val sectionTileGroups = parseTileGroups("tile_groups")
            /** A page's own groups (`tile_groups_<page>`). A group that declares `web_builds` (app ids) and `web_base` is the page of the Cloud
             *  APKs' Kotlin/Wasm web builds (Cloud ▸ WebApps, #2148): it is the Cloud ▸ Apps page ITSELF, group for group (same titles, glyphs,
             *  order, folders, tiles), narrowed to the listed apps, each tile keeping its Apps label and glyph and opening the app's web build
             *  `<web_base><app id>/` instead of the app. A group left with no tile is not drawn. */
            /** Phone ▸ WebApps (#1466, #2148): data/phone-webapps.json (the shared dataset phone-webapps, #1477: served, else the byte-identical seed), one group per phone-app group, one tile per
             *  app, in the file's order. An app with a url opens it in the embedded browser; one with none is [AggTile.comingSoon]: greyed and
             *  disabled, the signal that it has no known web version. Each tile carries the app's own icon asset. */
            fun phoneWebAppGroups(): List<TileGroup> {
                val d = runCatching { org.json.JSONObject(phoneWebAppsJson() ?: return emptyList()) }.getOrNull() ?: return emptyList()
                val gs = d.optJSONArray("groups") ?: return emptyList()
                return (0 until gs.length()).mapNotNull { gi ->
                    val g = gs.getJSONObject(gi); val apps = g.optJSONArray("apps") ?: return@mapNotNull null
                    val tiles = (0 until apps.length()).map { ai ->
                        val a = apps.getJSONObject(ai)
                        val url = a.optString("url", "").takeIf { it.isNotBlank() && it != "null" }
                        AggTile(id = a.getString("pkg"), label = a.getString("label"), iconName = "ic_world", target = url.orEmpty(),
                            comingSoon = url == null, iconAsset = "webapp-icons/${a.getString("pkg")}.png")
                    }
                    if (tiles.isEmpty()) null else TileGroup(g.optString("title", ""), tiles)
                }
            }

            fun parsePageGroups(arrName: String): List<TileGroup> {
                val arr = o.optJSONArray(arrName) ?: return emptyList()
                return (0 until arr.length()).flatMap { j ->
                    val g = arr.getJSONObject(j)
                    val base = g.optString("web_base", "")
                    if (g.optBoolean("phone_webapps", false)) return@flatMap phoneWebAppGroups()
                    val ids = g.optJSONArray("web_builds")?.let { ia -> (0 until ia.length()).map { ia.getString(it) } }?.toSet()
                    if (ids == null) listOf(TileGroup(g.optString("title", ""), parseTilesInline(g.optJSONArray("tiles")), g.optString("glyph", ""), g.optBoolean("wrap", false)))
                    else {
                        fun narrow(ts: List<AggTile>): List<AggTile> = ts.mapNotNull { t ->
                            val app = t.target.removePrefix("extapp:").takeIf { t.target.startsWith("extapp:") && '#' !in t.target }
                            when {
                                t.separator -> t
                                app != null -> if (app in ids) t.copy(target = "$base$app/") else null
                                t.children.isNotEmpty() -> narrow(t.children).takeIf { it.any { c -> !c.separator } }?.let { t.copy(children = it) }
                                else -> null
                            }
                        }
                        sectionTileGroups.mapNotNull { sg ->
                            // a separator stays only between two kept tiles (a rule at an edge or doubled would be drawn on nothing)
                            val n = narrow(sg.tiles)
                            val tiles = n.filterIndexed { i, t -> !t.separator || (i > 0 && !n[i - 1].separator && i < n.size - 1) }
                            if (tiles.none { !it.separator }) null else sg.copy(tiles = tiles)
                        }
                    }
                }
            }

            parsed.add(
                Section(
                    id              = o.getString("id"),
                    label           = o.getString("label"),
                    iconName        = o.optString("icon", "ic_settings"),
                    iconApps        = o.optString("icon_apps", "").takeIf { it.isNotBlank() },
                    iconAdmin       = o.optString("icon_admin", "").takeIf { it.isNotBlank() },
                    module          = module,
                    bottomNav       = o.getString("id") in bottomNavIds(),
                    parent          = o.optString("parent", "").takeIf { it.isNotBlank() },
                    isMasterIndex   = o.optBoolean("is_master_index", false),
                    pages           = pages.filter { !it.hidden },
                    allPages        = pages,
                    defaultChildren = kids,
                    singlePage      = o.optBoolean("single_page", false),
                    gridColumns     = o.optInt("grid_columns", 0),
                    tabs            = o.optBoolean("tabs", false),
                    rowGroups       = o.optJSONArray("row_groups")?.let { ra ->
                        (0 until ra.length()).mapNotNull { ra.optJSONObject(it) }.map { g ->
                            RowGroup(g.optString("id"), g.optString("label"),
                                g.optJSONArray("pages")?.let { pa -> (0 until pa.length()).map { pa.optString(it) } }.orEmpty())
                        }
                    }.orEmpty(),
                    isAggregator    = o.optBoolean("is_aggregator", false),
                    tilesShared     = parseTiles("tiles_shared"),
                    tilesApps       = parseTiles("tiles_apps"),
                    tilesAdmin      = parseTiles("tiles_admin"),
                    tilesByPage     = parseByPage("tiles_") { parseTiles(it) },
                    tileGroups      = sectionTileGroups,
                    tileGroupsByPage = parseByPage("tile_groups_") { parsePageGroups(it) },
                    stackShared     = parseStack("stack_shared"),
                    stackApps       = parseStack("stack_apps"),
                    stackAdmin      = parseStack("stack_admin"),
                    stackByPage     = parseByPage("stack_") { parseStack(it) },
                    filtersByPage   = parseByPage("filters_") { parseFilters(it) },
                    statePages      = o.optJSONObject("state_pages")?.let { m -> m.keys().asSequence().associateWith { m.optString(it) } }.orEmpty(),
                    aliases         = o.optJSONArray("aliases")?.let { arr -> (0 until arr.length()).map { arr.getString(it) } }.orEmpty(),
                    pageAliases     = o.optJSONObject("page_aliases")?.let { m -> m.keys().asSequence().associateWith { m.getString(it) } }.orEmpty(),
                )
            )
        }
        cached = parsed
        return parsed
    }

    /** One stop in the horizontal-swipe walk-list (build.json::ui.swipe_walk).
     *  [section] is a ui.sections id; [page] optionally refines it.
     *  Null = land on the section's default page (e.g. Comms). */
    data class WalkStop(
        val id: String,
        val section: String,
        /** Page of [section] this stop lands on (build.json::swipe_walk[].page).
         *  Replaces the old `tab` (Suite) / `mode` (Infos, Labs) split — both
         *  were always just "which child of the section", i.e. a page id. */
        val page: String? = null,
        val label: String = "",
    )

    @Volatile private var cachedWalk: List<WalkStop>? = null

    /** build.json::ui.swipe_walk — the circular nav-stop order the
     *  bottom-nav swipe-cycle walks. Empty list ⇒ swipe-cycle is a no-op. */
    fun swipeWalk(): List<WalkStop> {
        cachedWalk?.let { return it }
        val json = String(Base64.decode(BuildConfig.UI_SWIPE_WALK_B64, Base64.NO_WRAP))
        val arr = JSONArray(json)
        val out = mutableListOf<WalkStop>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(WalkStop(
                id      = o.optString("id", ""),
                section = o.getString("section"),
                page    = o.optString("page", "").takeIf { it.isNotBlank() },
                label   = o.optString("label", ""),
            ))
        }
        cachedWalk = out
        return out
    }

    /** One titled section of a hub page: the subgroup's words as its heading, its pages as tiles. */
    data class HubSection(val title: String, val tiles: List<AggTile>)

    /**
     * #1545 #1548 The sections of a hub page ([Page.hubSections]), in declared order: per subgroup, every other visible,
     * non-separator page of [section] in it, in declaration order — derived, so the hub and the section's own nav cannot
     * disagree. Each tile keeps the page's OWN target: its `action` when it declares one (an app such as Webserver, a
     * section such as Cloud Mesh, a Cloud Store hand-off such as Apps Access — dispatched exactly as the Configs grid tile
     * is), else `page:<section>/<id>`, which opens the page inside this app. A subgroup with no pages yields no section.
     */
    fun hubSections(section: Section, hub: Page): List<HubSection> = hub.hubSections.mapNotNull { sub ->
        val listedHidden = section.pages.flatMap { it.hubPages }.toSet()   // #1719 hidden pages a visible page asks the hubs to keep listing
        section.allPages
            // #1623 Configs flattened its subgroups into the six top-level groups, so a hub whose
            // hub_sections name a group (e.g. the Agents hub over "Network") must match on group when
            // a page carries no subgroup. Pages that still declare a subgroup match on it, unchanged.
            .filter { (it.subgroup.ifBlank { it.group }) == sub && it.id != hub.id && it.redirect != "${section.id}/${hub.id}" && (!it.hidden || it.id in listedHidden) && !it.separator }
            .map { AggTile(it.id, it.label, it.iconName ?: "", hubTarget(section.id, it)) }
            .takeIf { it.isNotEmpty() }
            ?.let { HubSection(sub, it) }
    }

    /** Where a hub tile for [page] goes: its declared `action`, else the in-app page. */
    fun hubTarget(sectionId: String, page: Page): String = page.action.ifBlank { "page:$sectionId/${page.id}" }

    fun byId(id: String): Section? = all().firstOrNull { it.id == id } ?: all().firstOrNull { id in it.aliases }

    /** [id] or, when it is an old id a section declares in `aliases`, that section's current id. */
    fun canonicalId(id: String): String = byId(id)?.id ?: id

    /** (section, page) with both old ids resolved: `infos/work-pm` -> `boards/tasks`. Unknown ids pass through. */
    fun canonicalPage(sectionId: String, pageId: String): Pair<String, String> {
        val sec = byId(sectionId) ?: return sectionId to pageId
        val page = sec.pageAliases[pageId] ?: pageId
        // #1848 a page that declares `redirect` ("section/page") is another page's twin: the link opens that one.
        val to = sec.allPages.firstOrNull { it.id == page }?.redirect.orEmpty().split('/', limit = 2)
        if (to.size == 2 && to.none(String::isBlank)) return (byId(to[0])?.id ?: to[0]) to to[1]
        return sec.id to page
    }

    /** build.json::ui.bottom_nav — the section ids the bottom-nav island shows, left to right. */
    fun bottomNavIds(): List<String> = nav.bottomNav

    /** The island's sections in bar order. An id with no section is dropped, not drawn blank. */
    fun bottomNav(): List<Section> = bottomNavIds().mapNotNull { byId(it) }

    fun defaultSectionId(): String = BuildConfig.UI_DEFAULT_SECTION

    /** A page as the shared strip ([com.diegonmarcos.superapp.bottomnav.PageTabsView]) draws it. */
    fun navPage(p: Page): NavPage = NavPage(p.id, p.label, p.iconName.orEmpty(), p.action, separatorBefore = p.separatorBefore)

    /** Apps/Admin global toggle default — overridden by ModePrefs at runtime. */
    fun defaultMode(): String = BuildConfig.UI_DEFAULT_MODE

    /** The Apps/Admin mode a page declares (`mode` in build.json), or null.
     *  Scans every section because the only caller ([LauncherNavController
     *  .syncModeForPage]) is handed a bare page id by the tab strip. */
    fun modeForPageId(pageId: String): String? = all().firstNotNullOfOrNull { sec ->
        sec.allPages.firstOrNull { it.id == pageId && it.mode.isNotBlank() }?.mode
    }

    /**
     * The page whose tab strip [pageId] is a tab of, or null when [pageId] is
     * a page in its own right.
     *
     * This is what lets a page be MERGED INTO another page's strip without
     * killing its target: `page:config/onehand` names a page that no longer
     * has a screen of its own, and answering "it is Launcher's second tab"
     * here is cheaper — and cannot rot — compared with rewriting every deep
     * link, launcher shortcut, edge gesture and stored history entry that
     * still says `onehand`. Searched over [Section.allPages] because a tab is
     * normally `hidden`.
     */
    fun tabOwnerOf(sectionId: String, pageId: String): Page? =
        byId(sectionId)?.allPages?.firstOrNull { it.id != pageId && pageId in it.tabs }

    /** The fallback heading for a page that declares none, and the heading
     *  every `is_action` page sits under. The only two heading words Kotlin
     *  owns; every other one is [Page.group] / [Page.subgroup] from build.json. */
    const val GROUP_PAGES = "Pages"
    const val GROUP_ACTIONS = "Actions"

    /**
     * The (group, subgroup) headings [page] is LISTED under outside the grid —
     * the tablet rail ([SectionMenuFragment]) and the drawer's expansion of a
     * section ([HomeDrawerFragment]). Both used to walk `section.pages` flat,
     * so #649's Launcher / Setup ▸ Apps / Observability reached the phone
     * grid and nowhere else: an unfolded screen showed Configs as one list of
     * fourteen rows with no structure at all.
     *
     * Blank pair when [section] declares no headings, so every other section's
     * menus stay exactly as they were. A menu prints a heading row when the pair
     * changes from the previous page's, the same run-is-the-group rule
     * [TileGridFragment] draws by.
     */
    fun headingOf(section: Section, page: Page): Pair<String, String> = when {
        section.pages.none { it.group.isNotBlank() || it.subgroup.isNotBlank() } -> "" to ""
        page.isAction -> GROUP_ACTIONS to ""
        else -> page.group.ifBlank { GROUP_PAGES } to page.subgroup
    }

    /** Renamed Cloud tile ids, old -> new, `<section>/<tile id>`. Mirrors
     *  ui.retired_tile_ids in build.json (test-agi-tiles.sh checks they agree). */
    private val RETIRED_TILE_IDS = mapOf("cloud/ai-tlg-claude" to "cloud/ai-chat")

    /**
     * The app row [page] declares — [Page.appsFromTileGroup]'s whole group in
     * its declared order, then [Page.appsExtraTileIds] appended in theirs.
     *
     * RESOLVED, not stored. The tiles come back as the very [AggTile]s the
     * launcher renders, so the icons, the labels and above all the TARGETS are
     * whatever `tile_groups` says today — a page listing apps cannot go stale
     * against the group it names, and it cannot invent an app that group does
     * not have.
     *
     * A reference that resolves to nothing is DROPPED rather than drawn: an
     * icon with no target is the failure this page is supposed to avoid, so a
     * typo'd group or tile id shows up as a missing icon here and as a failed
     * assertion in test/test-drive-page-sections.sh, not as a dead tap.
     * Duplicates are collapsed by target, so naming a tile that the group
     * already carries adds nothing rather than a second copy of it.
     */
    fun appTilesFor(page: Page): List<AggTile> {
        fun tilesOf(sectionId: String): List<AggTile> =
            byId(sectionId)?.tileGroups?.flatMap { it.destinations }.orEmpty()

        val group = page.appsFromTileGroup
            .split('/', limit = 2)
            .takeIf { it.size == 2 && it.none(String::isBlank) }
            ?.let { (sectionId, title) ->
                byId(sectionId)?.tileGroups?.firstOrNull { it.title == title }?.destinations
            }
            .orEmpty()

        val extras = page.appsExtraTileIds.mapNotNull { rawRef ->
            // Follow a renamed tile id (ui.retired_tile_ids in build.json).
            val ref = RETIRED_TILE_IDS[rawRef] ?: rawRef
            ref.split('/', limit = 2)
                .takeIf { it.size == 2 && it.none(String::isBlank) }
                ?.let { (sectionId, tileId) -> tilesOf(sectionId).firstOrNull { it.id == tileId } }
        }

        return (group + extras).distinctBy { it.target }
    }

    /** [owner]'s tabs as declared pages of [sectionId], in strip order. A tab
     *  id with no page behind it is dropped rather than drawn as an empty
     *  tab — the strip must never offer something nothing can render. The
     *  owner's own id is dropped for a harder reason: rendering a tab asks
     *  for that page's fragment, and a page listed among its own tabs would
     *  ask for the strip that is asking, forever. */
    fun tabPagesOf(sectionId: String, owner: Page): List<Page> {
        val all = byId(sectionId)?.allPages.orEmpty()
        return owner.tabs.filter { it != owner.id }
            .mapNotNull { id -> all.firstOrNull { it.id == id } }
    }

    /** `<section>` to `<page>` for the page that DECLARES this dispatch
     *  target and OPENS A SCREEN with it — Configs ▸ Constellation
     *  (`action:constellation`) is the case. [Page.isAction] pages are
     *  excluded on purpose: they do something and return, so they have no
     *  screen to give a home to.
     *
     *  Lets the shell establish the declaring section as the back-stack base
     *  before such a page renders, so Back leaves it for the section that
     *  lists it rather than for whatever launched it. Source:
     *  build.json::sections[*].pages[*].action. */
    fun screenPageForTarget(target: String): Pair<String, String>? =
        all().firstNotNullOfOrNull { sec ->
            sec.allPages.firstOrNull { it.action == target && !it.isAction }
                ?.let { sec.id to it.id }
        }

    /** Aggregator's tiles for a page. The page's OWN `tiles_<id>` wins; only
     *  a page that declares none falls back to the section-wide lists
     *  (tile_groups flattened, then tiles_shared).
     *
     *  The section-wide lists used to win outright, which was invisible while
     *  no section had both: the moment Cloud carried tile_groups (18 cloud
     *  apps) AND per-page lists, every one of its pages rendered the same 18
     *  apps whatever it declared. A page that names its own list means it. */
    fun aggregatorTilesFor(sec: Section, page: String): List<AggTile> = when {
        sec.tilesByPage[page]?.isNotEmpty() == true -> sec.tilesByPage.getValue(page)
        sec.tileGroups.isNotEmpty()  -> sec.tileGroups.flatMap { it.destinations }
        sec.tilesShared.isNotEmpty() -> sec.tilesShared
        else -> emptyList()
    }

    /** Aggregator's stack panels for the given mode. `stack_shared` wins
     *  if present; otherwise apps/admin-specific list. Any panel with
     *  kind=linktree_slide + flatten_columns=true is expanded here into
     *  one synthetic link_grid panel per slide column, so each column
     *  reads as a top-level collapsible card. */
    fun aggregatorStackFor(sec: Section, mode: String): List<StackPanel> {
        val raw = when {
            sec.stackShared.isNotEmpty() -> sec.stackShared
            // The BODY asks by page id; the DRAWER (SectionMenuFragment) asks
            // by ModePrefs mode, which is still literally "apps"/"admin". A
            // section that renames its pages therefore has no key for the mode
            // — fall back to its first declared page so the drawer keeps
            // mirroring the body instead of going blank.
            // …then the page that DECLARES this mode (Page.mode), which is
            // what a section whose pages are no longer called apps/admin
            // answers with. Only then the blind first-page fallback, which
            // silently served Labs' stack for admin mode.
            // The mode-matching step takes the first page declaring this mode
            // that actually HAS a stack, not just the first one declaring it:
            // Cloud ▸ C3 declares mode=admin and is now a two-tile index with
            // no stack of its own, so stopping at it dropped the drawer
            // straight into the blind fallback and served Lnktree's panels for
            // Admin. Both steps read allPages — a hidden page (C3's
            // Observability / Topology) is declared, only unlisted.
            else -> sec.stackByPage[mode]
                ?: sec.allPages.filter { it.mode == mode }.firstNotNullOfOrNull { sec.stackByPage[it.id] }
                ?: sec.allPages.firstNotNullOfOrNull { sec.stackByPage[it.id] }
                ?: emptyList()
        }
        return raw.flatMap { panel ->
            if (panel.kind == "linktree_slide" && panel.flattenColumns) {
                val slide = linktreeSlide(panel.slideId) ?: return@flatMap listOf(panel)
                slide.columns.map { col ->
                    StackPanel(
                        kind     = "link_grid",
                        title    = col.header.ifBlank { panel.title },
                        subtitle = "",
                        // Body is a flat list of links — renderLinkGrid will
                        // emit them as a 5-col icon grid with no sub-header.
                        links    = col.links,
                    )
                }
            } else listOf(panel)
        }
    }

    /** The toggle row for the given mode, or none.
     *
     *  Deliberately WITHOUT [aggregatorStackFor]'s blind first-page fallback:
     *  a page that declares no filters must show no filter row. Falling back
     *  would hand Apps RSS's Cloud/Phone toggle to Infra RSS, where every panel
     *  is cloud and the Phone option would empty the screen for no reason. */
    /** #1672 the page whose state [mode] shares (itself unless `state_pages` says otherwise). */
    fun statePageFor(sec: Section, mode: String): String = sec.statePages[mode]?.takeIf { it.isNotBlank() } ?: mode

    fun stackFiltersFor(sec: Section, mode: String): List<StackFilter> =
        sec.filtersByPage[mode]
            ?: sec.statePages[mode]?.let { sec.filtersByPage[it] }
            ?: sec.pages.firstOrNull { it.mode == mode }?.let { sec.filtersByPage[it.id] }
            ?: emptyList()

    /** True iff THIS PAGE declares a stack — i.e. render
     *  [AggregatorStackFragment] instead of the default tile grid.
     *
     *  Deliberately an exact lookup, NOT [aggregatorStackFor]. That one answers
     *  a different question ("what stack for this MODE") and is allowed to fall
     *  back to the section's first page with a stack, because the drawer asks
     *  by ModePrefs mode and has no page id to offer. Asking it this question
     *  made every stackless page inherit a sibling's stack: Cloud ▸ Cloud
     *  rendered Labs' panels instead of the cloud apps grid, because
     *  stack_labs was simply the first stack in the section. */
    fun aggregatorIsStack(sec: Section, pageId: String): Boolean =
        sec.stackShared.isNotEmpty() || sec.stackByPage[pageId]?.isNotEmpty() == true

    fun homeActions(): List<Action> {
        cachedActions?.let { return it }
        cachedActions = parseActionsB64(BuildConfig.UI_HOME_ACTIONS_B64)
        return cachedActions!!
    }

    /** main-menu site map — the ONE declaration the home drawer's top-left
     *  menu renders (build.json::ui.main_menu). Rendered ABOVE the first
     *  section group, directly below the drawer header's Profile badge. Same
     *  shape as home_actions; the actions dispatch through the same path.
     *  This is the source of truth for the menu: no navigation surface
     *  restates a main-menu label as a Kotlin literal. */
    fun mainMenu(): List<Action> {
        cachedPrepend?.let { return it }
        cachedPrepend = parseActionsB64(BuildConfig.UI_MAIN_MENU_B64)
        return cachedPrepend!!
    }

    private fun parseActionsB64(b64: String): List<Action> {
        val json = String(Base64.decode(b64, Base64.NO_WRAP))
        val arr = JSONArray(json)
        val parsed = mutableListOf<Action>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            parsed.add(
                Action(
                    // main_menu entries don't have an `id` field
                    // (action_type is unique enough); fall back to that.
                    id         = o.optString("id", o.getString("action_type")),
                    label      = o.getString("label"),
                    iconName   = o.optString("icon", "ic_settings"),
                    actionType = o.getString("action_type"),
                )
            )
        }
        return parsed
    }
    private var cachedPrepend: List<Action>? = null

    /** Resolve `icon` name from build.json / linktree.json to a drawable
     *  res id. Handles both flavours:
     *   - Direct drawable name from build.json — `ic_settings`, `ic_p_c3_health`
     *   - Tabler/Remix-style svg from linktree.json — `map-pin-2.svg`,
     *     `device-desktop.svg` → tries `ic_map_pin_2`, then `ic_map_pin`,
     *     then the generic `ic_link_tile`.
     *
     *  Resolution order:
     *    1. literal name as-is
     *    2. stripped `.svg`, dashes → underscores, prefixed `ic_`
     *    3. progressively trimmed trailing `_<n>` suffixes (so
     *       `ic_map_pin_2` → `ic_map_pin`)
     *    4. `ic_link_tile` generic fallback
     *    5. 0 if even the fallback is missing
     */
    fun iconResFor(ctx: Context, name: String): Int {
        // Hot path on every aggregator render — a slide with 50 links calls
        // this 50× per panel rebuild, so cache by name. Cleared implicitly
        // on process death; Android resource ids are stable within a process.
        iconResCache[name]?.let { return it }
        val res = ctx.resources
        val pkg = ctx.packageName
        val fallback by lazy { res.getIdentifier("ic_link_tile", "drawable", pkg) }

        val resolved: Int = when {
            name.isBlank() -> fallback
            else -> {
                // 1. direct
                var hit = res.getIdentifier(name, "drawable", pkg)
                if (hit == 0) {
                    // 2. svg → ic_<slug>
                    val slug = name.removeSuffix(".svg").replace('-', '_').lowercase()
                    hit = res.getIdentifier("ic_$slug", "drawable", pkg)
                    // 3. progressively trim trailing _<n>
                    var trimmed = slug
                    while (hit == 0 && trailingIndexRe.containsMatchIn(trimmed)) {
                        trimmed = trailingIndexRe.replace(trimmed, "")
                        hit = res.getIdentifier("ic_$trimmed", "drawable", pkg)
                    }
                }
                if (hit != 0) hit else fallback
            }
        }
        iconResCache[name] = resolved
        return resolved
    }
    private val iconResCache = mutableMapOf<String, Int>()
    private val trailingIndexRe = Regex("_\\d+$")

    /** Per-page sample content from build.json::ui.page_samples. Keyed by
     *  "<section>/<page>". Returns empty list if no samples for that key. */
    fun pageSamples(key: String): List<Sample> {
        loadSamples()
        return cachedSamples?.get(key).orEmpty()
    }

    /** build.json::ui.home_groups — themed Home master view. Empty list
     *  means the legacy flat all-sections grid is used. */
    fun homeGroups(): List<HomeGroup> {
        cachedGroups?.let { return it }
        val json = String(Base64.decode(BuildConfig.UI_HOME_GROUPS_B64, Base64.NO_WRAP))
        val arr  = JSONArray(json)
        val parsed = mutableListOf<HomeGroup>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val tilesArr = o.optJSONArray("tiles") ?: continue
            val tiles = mutableListOf<HomeTile>()
            for (j in 0 until tilesArr.length()) {
                val t = tilesArr.getJSONObject(j)
                tiles.add(
                    HomeTile(
                        id            = t.getString("id"),
                        label         = t.getString("label"),
                        iconName      = t.optString("icon", "ic_settings"),
                        iconApps      = t.optString("icon_apps", "").takeIf { it.isNotBlank() },
                        iconAdmin     = t.optString("icon_admin", "").takeIf { it.isNotBlank() },
                        insertAfterId = t.optString("insert_after_id", ""),
                    )
                )
            }
            val parentTitle = o.getString("title")
            val scrollMode  = o.optString("scroll", "").takeIf { it.isNotBlank() }

            // Optional `tiles_from_section: <id>` — pulls tiles from a
            // canonical section's list so the home_groups JSON stays a
            // single reference, never a duplicate. Behaviour depends on
            // the referenced section's shape AND the explicit
            // `group_explode` flag on this entry:
            //   • tile_groups + group_explode:true  → EXPAND into one
            //     HomeGroup card per TileGroup (Labs uses this).
            //   • tile_groups + group_explode:false → FLATTEN all
            //     groups' tiles into a single HomeGroup (Suite — all
            //     18 tiles in one horizontal scroll strip).
            //   • flat tiles_shared                 → single HomeGroup,
            //     tiles PREPENDED to whatever explicit `tiles` the entry
            //     declares.
            //   • "<section>/<page>"                → that page's own
            //     `tiles_<page>` list. Needed once a section spends its
            //     plain tiles_shared on one card (Cloud's category index)
            //     but a second card needs another of its lists (Labs).
            val groupExplode = o.optBoolean("group_explode", false)
            val fromSection  = o.optString("tiles_from_section", "").takeIf { it.isNotBlank() }
            val fromPage     = fromSection?.substringAfter('/', "")?.takeIf { it.isNotBlank() }
            val referenced   = fromSection?.substringBefore('/')?.let { byId(it) }

            if (referenced != null && referenced.tileGroups.isNotEmpty() && groupExplode) {
                // Each TileGroup becomes its own HomeGroup card. Title
                // is the group's own — no "parent · " prefix — so the
                // surface reads like the user's spec ("C3", "Data&ML",
                // …) rather than "Labs · C3".
                for (grp in referenced.tileGroups) {
                    parsed.add(HomeGroup(
                        title  = grp.title,
                        tiles  = grp.tiles.map { agg ->
                            HomeTile(id = agg.target, label = agg.label, iconName = agg.iconName)
                        },
                        scroll = scrollMode,
                    ))
                }
                // Tail-bucket for any explicit `tiles` declared after
                // the groups — labelled "Other" so it's clear they're
                // group-less extras.
                if (tiles.isNotEmpty()) {
                    parsed.add(HomeGroup(
                        title  = "Other",
                        tiles  = tiles,
                        scroll = scrollMode,
                    ))
                }
                continue
            }

            val derivedTiles = mutableListOf<HomeTile>()
            // `tiles_from_bottom_nav: true` — one `section:<id>` tile per
            // bottom-nav section, in bottom-nav order (the master-index Home
            // itself is skipped: this IS its pane). Label and icon come from
            // the section, so the main-menu can never name a destination
            // differently from the bar or omit one the bar gained (#521).
            if (o.optBoolean("tiles_from_bottom_nav", false)) {
                bottomNav().filterNot { it.isMasterIndex }.forEach { sec ->
                    derivedTiles += HomeTile(
                        id        = "section:${sec.id}",
                        label     = sec.label,
                        iconName  = sec.iconName,
                        iconApps  = sec.iconApps,
                        iconAdmin = sec.iconAdmin,
                    )
                }
            }
            if (referenced != null) {
                when {
                    // "<section>/<page>" — the page's own tiles_<page> list.
                    // Checked FIRST: it was named explicitly, so it beats
                    // whatever default the section would otherwise offer.
                    fromPage != null -> {
                        referenced.tilesByPage[fromPage].orEmpty().forEach { agg ->
                            derivedTiles += HomeTile(
                                id       = agg.target,
                                label    = agg.label,
                                iconName = agg.iconName,
                            )
                        }
                    }
                    // tiles_shared = an explicit "home index" (one icon per
                    // category). Checked BEFORE tile_groups so a section that
                    // declares both (Suite) shows its category icons on the
                    // Home-Apps strip rather than flattening every app — the
                    // grouped apps still live on the bottom-nav section page.
                    referenced.tilesShared.isNotEmpty() -> {
                        referenced.tilesShared.forEach { agg ->
                            derivedTiles += HomeTile(
                                id       = agg.target,
                                label    = agg.label,
                                iconName = agg.iconName,
                            )
                        }
                    }
                    referenced.tileGroups.isNotEmpty() -> {
                        // FLATTEN: all tile_groups' tiles in declaration
                        // order become ONE HomeGroup card (sections with
                        // tile_groups but no tiles_shared index).
                        referenced.tileGroups.forEach { grp ->
                            grp.tiles.forEach { agg ->
                                derivedTiles += HomeTile(
                                    id = agg.target, label = agg.label, iconName = agg.iconName,
                                )
                            }
                        }
                    }
                    referenced.pages.isNotEmpty() -> {
                        // PAGES-DERIVED: synthesise one tile per declared
                        // sub-page of the referenced section. Single
                        // source of truth — sections[x].pages drives both
                        // the section page-grid AND the Home Apps row,
                        // so adding a page (e.g. Configs/Launcher) shows
                        // up everywhere automatically. Pages with an
                        // `action:` field route to that action directly;
                        // ones without resolve to page:<sectionId>/<pageId>.
                        referenced.pages.filterNot { it.separator }.forEach { p ->
                            val target = if (p.action.isNotBlank()) p.action
                                         else "page:${referenced.id}/${p.id}"
                            derivedTiles += HomeTile(
                                id       = target,
                                label    = p.label,
                                iconName = p.iconName.orEmpty(),
                            )
                        }
                    }
                }
            }
            // Merge explicit `tiles` entries into the derived list.
            // Each extra tile is either positional (insertAfterId !=
            // "") — slotted right after the matching derived tile —
            // or appended (legacy behaviour). Lets a home_groups row
            // declare cross-section shortcuts (e.g. section:wg under
            // Configs) AND control where they land, without giving up
            // the derivation from sections.<x>.pages.
            for (extra in tiles) {
                if (extra.insertAfterId.isBlank()) {
                    derivedTiles += extra
                } else {
                    val idx = derivedTiles.indexOfFirst { it.id == extra.insertAfterId }
                    if (idx >= 0) derivedTiles.add(idx + 1, extra) else derivedTiles += extra
                }
            }
            // Optional `tiles_from_linktree: <slideId>` — pulls every link
            // from the named linktree slide and creates URL-target tiles.
            val fromLinktree = o.optString("tiles_from_linktree", "").takeIf { it.isNotBlank() }
            if (fromLinktree != null) {
                val slide = linktreeSlide(fromLinktree)
                if (slide != null) {
                    val linkTiles = slide.columns.flatMap { col ->
                        col.links.map { lnk ->
                            HomeTile(id = lnk.url, label = lnk.label, iconName = lnk.icon.ifBlank { "ic_link" })
                        }
                    }
                    parsed.add(HomeGroup(title = parentTitle, tiles = linkTiles, scroll = scrollMode))
                    continue
                }
            }

            parsed.add(HomeGroup(
                title  = parentTitle,
                tiles  = derivedTiles,
                scroll = scrollMode,
            ))
        }
        cachedGroups = parsed
        return parsed
    }

    /** data/mesh.json (wg-mesh/v1 schema) — nodes + peers + transports.
     *  Snapshot of cloud/a_solutions/bb-net_wireguard-mesh/src/data/mesh.json;
     *  regenerated via data/regen.sh. */
    fun mesh(): Mesh {
        cachedMesh?.let { return it }
        val json = String(Base64.decode(BuildConfig.MESH_JSON_B64, Base64.NO_WRAP))
        val root = org.json.JSONObject(json)

        val nodes = mutableListOf<MeshNode>()
        val nodesArr = root.optJSONArray("nodes") ?: org.json.JSONArray()
        for (i in 0 until nodesArr.length()) {
            val n = nodesArr.getJSONObject(i)
            val ports = mutableListOf<String>()
            n.optJSONArray("ports_public")?.let { pa ->
                for (j in 0 until pa.length()) ports.add(pa.getString(j))
            }
            nodes.add(
                MeshNode(
                    name           = n.getString("name"),
                    role           = n.optString("role", "spoke"),
                    alias          = n.optString("alias", ""),
                    publicIp       = n.optString("public_ip", ""),
                    wgIp           = n.optString("wg_ip", ""),
                    region         = n.optString("region", ""),
                    provider       = n.optString("provider", ""),
                    os             = n.optString("os", ""),
                    publicKeyFp    = n.optString("public_key_fp", ""),
                    portsPublic    = ports,
                    wstunnelServer = n.optBoolean("wstunnel_server", false),
                    wstunnelClient = n.optBoolean("wstunnel_client", false),
                )
            )
        }

        val peers = mutableListOf<MeshPeer>()
        val peersArr = root.optJSONArray("peers") ?: org.json.JSONArray()
        for (i in 0 until peersArr.length()) {
            val p = peersArr.getJSONObject(i)
            val allowed = mutableListOf<String>()
            p.optJSONArray("allowed_ips")?.let { aa ->
                for (j in 0 until aa.length()) allowed.add(aa.getString(j))
            }
            peers.add(
                MeshPeer(
                    from       = p.optString("from", ""),
                    to         = p.optString("to", ""),
                    allowedIps = allowed,
                    keepalive  = p.optInt("persistent_keepalive", 0),
                )
            )
        }

        val transports = mutableListOf<MeshTransport>()
        val tArr = root.optJSONArray("transports") ?: org.json.JSONArray()
        for (i in 0 until tArr.length()) {
            val t = tArr.getJSONObject(i)
            transports.add(
                MeshTransport(
                    name        = t.getString("name"),
                    label       = t.optString("label", t.getString("name")),
                    protocol    = t.optString("protocol", "udp"),
                    port        = t.optInt("port", 51820),
                    endpoint    = t.optString("endpoint", ""),
                    primary     = t.optBoolean("primary", false),
                    fallback    = t.optBoolean("fallback", false),
                    activePeers = t.optInt("active_peers", 0),
                    useCase     = t.optString("use_case", ""),
                )
            )
        }

        val out = Mesh(nodes, peers, transports)
        cachedMesh = out
        return out
    }

    /** data/services_public.json — containers with caddy proxy.domain. */
    fun publicServices(): List<PublicService> {
        cachedSvcPub?.let { return it }
        val json = String(Base64.decode(BuildConfig.SERVICES_PUBLIC_B64, Base64.NO_WRAP))
        val arr = JSONArray(json)
        val out = mutableListOf<PublicService>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                PublicService(
                    name       = o.optString("name", ""),
                    service    = o.optString("service", ""),
                    vm         = o.optString("vm", ""),
                    publicUrl  = o.optString("public_url", ""),
                    auth       = o.optString("auth", ""),
                    privateDns = o.optString("private_dns", ""),
                    category   = o.optString("category", ""),
                )
            )
        }
        cachedSvcPub = out.sortedBy { it.name }
        return cachedSvcPub!!
    }

    /** data/services_private.json — containers without a public proxy
     *  (databases, queues, internal MCPs, side-cars, sysadmin tooling). */
    fun privateServices(): List<PrivateService> {
        cachedSvcPriv?.let { return it }
        val json = String(Base64.decode(BuildConfig.SERVICES_PRIVATE_B64, Base64.NO_WRAP))
        val arr = JSONArray(json)
        val out = mutableListOf<PrivateService>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                PrivateService(
                    name       = o.optString("name", ""),
                    service    = o.optString("service", ""),
                    vm         = o.optString("vm", ""),
                    privateDns = o.optString("private_dns", ""),
                    protocol   = o.optString("protocol", "tcp"),
                    category   = o.optString("category", ""),
                    dbEngine   = o.optString("db_engine", ""),
                )
            )
        }
        cachedSvcPriv = out.sortedBy { it.name }
        return cachedSvcPriv!!
    }

    /** build.json::ui.mail_accounts — declared seed accounts (JMAP / IMAP /
     *  IMAPS / Exchange). The libs:mail JMAP slice is currently the only
     *  transport with full read/send support; IMAP accounts render as a
     *  tappable row until the IMAP slice lands. */
    fun mailAccounts(): List<MailAccount> {
        cachedMail?.let { return it }
        val json = String(Base64.decode(BuildConfig.MAIL_ACCOUNTS_B64, Base64.NO_WRAP))
        val arr  = JSONArray(json)
        val out  = mutableListOf<MailAccount>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val ports = o.optJSONObject("ports")
            out.add(MailAccount(
                id       = o.optString("id", ""),
                label    = o.optString("label", ""),
                kind     = o.optString("kind", "jmap"),
                server   = o.optString("server", ""),
                user     = o.optString("user", ""),
                imapPort = ports?.optInt("imap", 0) ?: 0,
                smtpPort = ports?.optInt("smtp", 0) ?: 0,
                icon     = o.optString("icon", ""),
            ))
        }
        cachedMail = out
        return out
    }

    /** build.json::ui.external_apps — companion Android apps the launcher
     *  hands off to (Cloud-Comms hub + forks). Empty when the key is absent. */
    fun externalApps(): List<ExternalApp> {
        cachedExtApps?.let { return it }
        val json = String(Base64.decode(BuildConfig.EXTERNAL_APPS_B64, Base64.NO_WRAP))
        val arr  = JSONArray(json)
        val out  = mutableListOf<ExternalApp>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val forks = mutableMapOf<String, String>()
            o.optJSONObject("forks")?.let { fo ->
                val keys = fo.keys()
                while (keys.hasNext()) { val k = keys.next(); forks[k] = fo.getString(k) }
            }
            out.add(ExternalApp(
                id             = o.getString("id"),
                label          = o.optString("label", o.getString("id")),
                hubPackage     = o.optString("hub_package", ""),
                altPackage     = o.optString("alt_package", ""),
                installApkUrl  = o.optString("install_apk_url", ""),
                installPackage = o.optString("install_package", o.optString("hub_package", "")),
                forks          = forks,
                actions        = o.optJSONArray("actions")?.let { aa ->
                    (0 until aa.length()).mapNotNull { k ->
                        val x = aa.optJSONObject(k) ?: return@mapNotNull null
                        val l = x.optString("label"); val t = x.optString("target")
                        if (l.isBlank() || t.isBlank()) null else AppAction(l, t)
                    }
                }.orEmpty(),
            ))
        }
        cachedExtApps = out
        return out
    }

    fun externalApp(id: String): ExternalApp? = externalApps().firstOrNull { it.id == id }

    /** #571: true when [target] is `extapp:<id>[/<fork>][#…]` and NONE of the
     *  packages ShellActivity.launchExternalApp would try is launchable here —
     *  the case a tile draws as the #249 not-installed placeholder. Any other
     *  target, or an id external_apps does not know, is never "missing": the
     *  tile keeps its own icon and the dispatcher reports the problem on tap. */
    fun extappMissing(ctx: Context, target: String): Boolean {
        if (!target.startsWith("extapp:")) return false
        val parts = target.removePrefix("extapp:")
            .substringBefore(StackAnchors.FRAGMENT).split("/", limit = 2)
        val app = externalApp(parts[0]) ?: return false
        val fork = parts.getOrNull(1)?.let { app.forks[it] }
        return listOfNotNull(fork, app.hubPackage, app.altPackage)
            .filter { it.isNotBlank() }
            .none { ctx.packageManager.getLaunchIntentForPackage(it) != null }
    }

    /** Every package the constellation already offers a way into — the hub,
     *  the resigned-stock alt, the install target and every fork of each
     *  ui.external_apps entry, plus [ownPackage].
     *
     *  Derived from that roster rather than matched on a "com.diegonmarcos."
     *  prefix: two of our entries are not ours by name (cloud-office is
     *  com.collabora.libreoffice, and the matrix/chat alt packages are the
     *  stock upstream ids), so a prefix test would leak exactly the apps a
     *  user is most likely to also have installed from a store. */
    fun constellationPackages(ownPackage: String): Set<String> {
        val out = mutableSetOf(ownPackage)
        for (a in externalApps()) {
            out += a.hubPackage
            out += a.altPackage
            out += a.installPackage
            out += a.forks.values
        }
        out.remove("")
        return out
    }

    /** data/linktree.json — mirror of front/a-Portals/linktree/src/data/
     *  projects.json. Lookup is by `slide.id` (suite | lab-tools |
     *  circus | cloud). Used by [StackPanel.kind] = "linktree_slide". */
    fun linktreeSlide(id: String): LinktreeSlide? {
        loadLinktree()
        return cachedLinktree?.get(id)
    }

    // ── Cloud dashboard inventory (data/cloud_services.json) ─────────────
    private var cachedCloudDash: CloudDash? = null
    /** Decode the curated container inventory baked into
     *  BuildConfig.CLOUD_SERVICES_B64. Cached after first parse. */
    fun cloudServices(): CloudDash {
        cachedCloudDash?.let { return it }
        val raw = runCatching {
            String(Base64.decode(BuildConfig.CLOUD_SERVICES_B64, Base64.DEFAULT))
        }.getOrDefault("{}")
        val o = runCatching { org.json.JSONObject(raw) }.getOrDefault(org.json.JSONObject())
        val groups = mutableListOf<CloudGroup>()
        o.optJSONArray("groups")?.let { ga ->
            for (i in 0 until ga.length()) {
                val g = ga.optJSONObject(i) ?: continue
                val subs = mutableListOf<CloudSub>()
                g.optJSONArray("subgroups")?.let { sa ->
                    for (j in 0 until sa.length()) {
                        val s = sa.optJSONObject(j) ?: continue
                        val cs = mutableListOf<CloudContainer>()
                        s.optJSONArray("containers")?.let { ca ->
                            for (k in 0 until ca.length()) {
                                val c = ca.optJSONObject(k) ?: continue
                                val nm = c.optString("name"); if (nm.isBlank()) continue
                                cs += CloudContainer(nm, c.optString("label", nm), c.optString("url"),
                                    c.optInt("port", -1), c.optBoolean("external", false),
                                    c.optString("link", ""))
                            }
                        }
                        subs += CloudSub(s.optString("label"), s.optString("icon"), cs)
                    }
                }
                val provs = mutableListOf<DashProvider>()
                g.optJSONArray("providers")?.let { pa ->
                    for (j in 0 until pa.length()) {
                        val pr = pa.optJSONObject(j) ?: continue
                        val l = pr.optString("label"); if (l.isNotBlank()) provs += DashProvider(l, pr.optString("url"))
                    }
                }
                groups += CloudGroup(g.optString("id"), g.optString("label"), g.optString("icon"), subs, provs)
            }
        }
        return CloudDash(groups).also { cachedCloudDash = it }
    }

    private fun loadLinktree() {
        if (cachedLinktree != null) return
        val json = String(Base64.decode(BuildConfig.LINKTREE_JSON_B64, Base64.NO_WRAP))
        val root = org.json.JSONObject(json)
        val slides = root.optJSONArray("slides") ?: org.json.JSONArray()
        val map = mutableMapOf<String, LinktreeSlide>()
        for (i in 0 until slides.length()) {
            val s = slides.getJSONObject(i)
            val cols = mutableListOf<LinkColumn>()
            val ca = s.optJSONArray("columns") ?: org.json.JSONArray()
            for (j in 0 until ca.length()) {
                val c = ca.getJSONObject(j)
                val links = mutableListOf<LinkItem>()
                val la = c.optJSONArray("links") ?: org.json.JSONArray()
                for (k in 0 until la.length()) {
                    val l = la.getJSONObject(k)
                    links.add(LinkItem(
                        label = l.optString("label", ""),
                        url   = l.optString("url", ""),
                        icon  = l.optString("icon", ""),
                    ))
                }
                cols.add(LinkColumn(
                    header    = c.optString("header", ""),
                    headerUrl = c.optString("header_url", ""),
                    links     = links,
                ))
            }
            val sid = s.optString("id", "")
            if (sid.isNotEmpty()) {
                map[sid] = LinktreeSlide(
                    id      = sid,
                    title   = s.optString("title", sid),
                    columns = cols,
                )
            }
        }
        cachedLinktree = map
    }

    private fun loadSamples() {
        if (cachedSamples != null) return
        val json = String(Base64.decode(BuildConfig.UI_PAGE_SAMPLES_B64, Base64.NO_WRAP))
        val obj  = org.json.JSONObject(json)
        val parsed = mutableMapOf<String, List<Sample>>()
        val it = obj.keys()
        while (it.hasNext()) {
            val k = it.next()
            val arr = obj.optJSONArray(k) ?: continue
            val items = mutableListOf<Sample>()
            for (i in 0 until arr.length()) {
                val po = arr.getJSONObject(i)
                items.add(Sample(po.getString("title"), po.optString("subtitle", "")))
            }
            parsed[k] = items
        }
        cachedSamples = parsed
    }
}
