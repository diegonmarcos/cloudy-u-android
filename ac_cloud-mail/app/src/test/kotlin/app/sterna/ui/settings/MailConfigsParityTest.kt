package app.sterna.ui.settings

import app.sterna.core.data.account.StoredAccount
import app.sterna.ui.mailNav
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.navbartop2.SecondRowIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2406 FIELD-PARITY TEST of the new Configs layout (rule 16: a reorg moves and renames, it never removes). Below, written out, are the
 * 35 rows of the Settings screen it replaces (the ticket's screenshot) and the two rows added after it, each with where it lives now.
 */
class MailConfigsParityTest {

    /** Old row -> what reaches it now: a page id of MailConfigs.kt, or a route the Accounts row opens. */
    private val oldRows: List<Pair<String, String>> = listOf(
        "Account" to "account", "Server" to "server", "Signatures" to "signatures", "Folders" to "folders", "Filter" to "filter",
        "Vacation Answer" to "vacation",
        "Accounts" to "chrome:accounts", "Add account" to "chrome:addAccount", "Alert (RSS) accounts" to "chrome:alertAccounts",
        "Account settings" to "accountSettings",
        "AI Routing" to "textAiRouting", "Text Enhancement" to "textEnhance", "Text Resume" to "textResume",
        "Answer Prediction" to "textAnswer", "Translation" to "textTranslation",
        "Appearance" to "appearance", "Reading and writing" to "reading",
        "Sender" to "pagenav", "Proj" to "pagenav", "Pipes" to "pagenav", "Mail" to "pagenav", "Home" to "pagenav", "Intelligence" to "pagenav",
        "Notifications" to "notifications", "Privacy & security" to "privacy", "Storage" to "storage", "Backup & restore" to "backup",
        "Update" to "update", "General" to "general", "Agents" to "agents", "Cache & Data" to "cache", "Perms" to "perms",
        "Logcat" to "logcat", "X-Ray App" to "xray", "About" to "about",
    )
    private val addedSince = listOf("Android channels" to "channels", "Remote Control" to "remote")

    private val pages = APP_PAGES + DEFAULT_PAGES

    private fun chromeRoutes(): Set<String> {
        val chrome = source("MailConfigsChrome.kt")
        return Regex(""""(accounts|addAccount|alertAccounts)"""").findAll(chrome).map { "chrome:" + it.groupValues[1] }.toSet()
    }

    private fun gaps(all: List<ConfigPage>): List<String> {
        val reach = all.map { it.id }.toSet() + chromeRoutes()
        return (oldRows + addedSince).filter { it.second !in reach }.map { it.first }
    }

    @Test fun `all 35 rows of the old screen and the two added since have a place`() {
        assertEquals(35, oldRows.size)
        assertEquals(35, oldRows.map { it.first }.toSet().size)
        assertEquals(emptyList<String>(), gaps(pages))
    }

    @Test fun `dropping any page that holds an old row is detected`() {
        val holding = (oldRows + addedSince).map { it.second }.filterNot { it.startsWith("chrome:") }.toSet()
        for (id in holding) assertTrue("dropping $id went unnoticed", gaps(pages.filter { it.id != id }).isNotEmpty())
    }

    @Test fun `the six page-navigation choices are still offered`() {
        for (id in listOf("sender", "proj", "pipes", "mail", "home", "intel")) {
            val s = mailNav.sections.first { it.id == id }
            assertTrue("$id lost its row", s.allPages().size > 1 || s.id in NAV_DYNAMIC_SECTIONS)
        }
        val nav = source("SettingsTree.kt")
        assertTrue(nav.contains("options = SecondRowMode.entries"))
        assertTrue(nav.contains("store.setMode(section.id, if (m == declared) null else m)"))
    }

    @Test fun `every page and every old route is a registered destination`() {
        val sources = listOf("SettingsScreen.kt", "SettingsTree.kt", "MailConfigsHost.kt").joinToString("\n") { source(it) }
        val registered = Regex("""composable\("([^"]+)"\)""").findAll(sources).map { it.groupValues[1] }.toList()
        val matchers = registered.map { r -> Regex("^" + r.split(Regex("""\{[^}]+\}""")).joinToString("[^/]+") { Regex.escape(it) } + "$") }
        val dangling = pages.map { it.route.replace("{id}", "a1") }.filter { r -> matchers.none { it.matches(r) } }
        assertEquals("pages with no composable()", emptyList<String>(), dangling)
        val oldRoutes = listOf(
            "hub", "accounts", "addAccount", "account/{id}", "sharedAccount/{id}", "appearance", "reading", "notifications", "vacation",
            "filters", "alertAccounts", "privacy", "storage", "update", "backup", "textAiRouting", "textEnhance", "textResume",
            "textAnswer", "textTranslation", "tree/{section}", "accountPage/{focus}", "accountFocus/{focus}/{id}", "fleet/{id}",
        )
        assertEquals("old deep links that no longer resolve", emptyList<String>(), oldRoutes - registered.toSet())
    }

    @Test fun `every section of the account screen sits on one focus page`() {
        val lines = source("SettingsScreen.kt").lines()
        val expected = mapOf(
            "settings_account_section" to "OTHERS", "settings_account_colour_section" to "OTHERS",
            "settings_account_notifications_section" to "OTHERS", "settings_server_settings_section" to "SERVER", "gw_title" to "SERVER",
            "ep_title" to "SERVER", "settings_protocol_section" to "SERVER", "settings_identities_section" to "SIGNATURES",
            "settings_sync_section" to "FOLDERS", "settings_pgp_section" to "OTHERS", "settings_storage_section" to "OTHERS",
        )
        val found = expected.keys.associateWith { key ->
            val at = lines.indexOfFirst { it.trim() == "SettingsSection(stringResource(R.string.$key)) {" }
            assertTrue("the account screen lost its section $key", at >= 0)
            (at downTo 0).firstNotNullOfOrNull { i -> Regex("""^\s*if \(show\(FOCUS_(\w+)\)\) \{$""").find(lines[i])?.groupValues?.get(1) }
        }
        assertEquals(expected, found)
        assertTrue("fun show(page: String) = focus == null || focus == page" in lines.joinToString("\n"))
    }

    @Test fun `the rows are the owner's, in order`() {
        val app = stripPages(ConfigParent.APP, false, emptySet())
        assertEquals(
            listOf(
                "Account" to listOf("Account", "Identities", "Server", "Security", "Quota", "Sync", "Signatures", "Folders", "Labels", "Filter", "Blocked senders", "Vacation", "Suppressions", "Account settings"),
                "Text" to listOf("AI Routing", "Mail intelligence", "Enhancement", "Resume", "Answer Prediction", "Translation", "Cost & models"),
                "MCP" to listOf("Mail App", "Graph RAG", "Semantic", "Access", "Index status"),
                "UI" to listOf("Appearance", "Reading & writing", "Swipe actions", "Density & threading", "Page nav"),
            ),
            app.groupBy { it.rowLabel }.map { (row, ps) -> row to ps.map { it.label } },
        )
        val default = stripPages(ConfigParent.DEFAULT, false, DEFAULT_PAGES.map { it.fleetId }.toSet())
        assertEquals("a default page no shared group lists", emptyList<String>(), default.filter { it.rowLabel.isEmpty() }.map { it.id })
        assertEquals(
            FleetConfigsExtensions.GROUPS,
            default.groupBy { it.rowLabel }.entries.sortedBy { it.value.first().rowRank }.map { it.key to it.value.map { p -> p.id } },
        )
    }

    @Test fun `an opt-in page is listed only when its lib is linked`() {
        FleetConfigsExtensions.clearForTest()
        val none = stripPages(ConfigParent.DEFAULT, false).map { it.id }
        assertTrue(listOf("agents", "logcat", "xray", "remote").none { it in none })
        assertTrue(listOf("general", "channels", "cache", "perms", "about").all { it in none })
    }

    @Test fun `every chip has an icon of the catalogue`() {
        assertEquals(emptyList<String>(), pages.map { it.icon }.filterNot { SecondRowIcons.has(it) })
        assertEquals(pages.size, pages.map { it.id }.toSet().size)
    }

    @Test fun `the selected account scopes the account row`() {
        val a = StoredAccount(id = "a1", server = "s", username = "me@x.example")
        val b = StoredAccount(id = "a2", server = "s", username = "other@x.example")
        fun page(id: String) = pages.first { it.id == id }
        assertEquals("accountFocus/$FOCUS_SERVER/a2", routeFor(page("server"), "a2", listOf(a, b)))
        assertEquals("accountFocus/$FOCUS_OTHERS/a1", routeFor(page("accountSettings"), "a1", listOf(a, b)))
        assertEquals("no account selected: the picker", "accountPage/$FOCUS_SERVER", routeFor(page("server"), null, listOf(a)))
        assertEquals("a stale selection: the picker", "accountPage/$FOCUS_SERVER", routeFor(page("server"), "gone", listOf(a)))
        // RSS is an account like any other: its Account page is its feed sources; it has no mailbox pages
        assertEquals("alertAccounts", routeFor(page("account"), RSS_ACCOUNT_ID, listOf(a)))
        assertEquals("noAccount", routeFor(page("server"), RSS_ACCOUNT_ID, listOf(a)))
        assertEquals("textEnhance", routeFor(page("textEnhance"), RSS_ACCOUNT_ID, listOf(a)))
        val off = stripPages(ConfigParent.APP, true, emptySet()).filterNot { it.enabled }.map { it.id }.toSet()
        assertEquals(APP_PAGES.filter { it.needsMailbox }.map { it.id }.toSet(), off)
        assertTrue("quota" in off && "account" !in off)
    }

    @Test fun `editors open full screen so unsaved text is never dropped by a chip`() {
        for (route in listOf("accountFocus/{focus}/{id}", "account/{id}", "filters", "vacation", "addAccount", "accounts")) {
            assertTrue("$route must not sit under the chrome", !chromeShown(route))
        }
        for (route in listOf("hub", "quota", "appearance", "fleet/{id}", "health", "mcpMail")) assertTrue(route, chromeShown(route))
    }

    @Test fun `About keeps the app's own rows`() {
        assertEquals(listOf("version", "source", "license", "author"), ABOUT_ROWS.map { it.key })
        assertTrue(source("SettingsTree.kt").contains("ABOUT_ROWS.forEach { AboutRow(it)"))
    }

    private fun source(name: String) = File(ROOT, "app/src/main/kotlin/app/sterna/ui/settings/$name").readText()

    private companion object {
        val ROOT: File by lazy {
            generateSequence(File("").absoluteFile) { it.parentFile }
                .firstOrNull { File(it, "app/src/main/kotlin/app/sterna/ui/settings/SettingsScreen.kt").isFile }
                ?: error("cannot locate the module root from ${File("").absolutePath}")
        }
    }
}
