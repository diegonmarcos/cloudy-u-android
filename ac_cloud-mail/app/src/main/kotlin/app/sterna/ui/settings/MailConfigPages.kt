package app.sterna.ui.settings

import android.app.Application
import android.content.Context
import android.net.DnsResolver
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import app.sterna.container
import app.sterna.core.data.account.MailProtocol
import app.sterna.core.data.account.StoredAccount
import app.sterna.core.data.filter.FilterRule
import app.sterna.core.data.mail.FilterRulesState
import app.sterna.fleet.MailFleetServices
import app.sterna.intel.IntelHttp
import app.sterna.intel.IntelRepository
import app.sterna.intel.IntelStatus
import app.sterna.push.PushController
import app.sterna.ui.inbox.lastSyncAgo
import app.sterna.ui.text.MailAiRegistry
import app.sterna.ui.text.MailTextToolsPrefs
import app.sterna.ui.theme.MailMetrics
import com.diegonmarcos.superapp.fleetendpoints.EndpointRouter
import com.diegonmarcos.superapp.fleetendpoints.FleetBearers
import com.diegonmarcos.superapp.fleetendpoints.FleetTransport
import java.net.InetSocketAddress
import java.security.cert.X509Certificate
import java.text.DateFormat
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/** #2406 the new pages of Cloud Mail's Configs. Every value is read from its source when the page opens. */
internal const val CONFIG_FACT_TAG = "mailcfg_fact_"

internal typealias Facts = List<Pair<String, String>>

private fun Context.sterna() = (applicationContext as Application).container

@Composable
private fun ConfigPageBody(title: String, sub: String, facts: Facts?, buttons: List<Pair<String, () -> Unit>> = emptyList()) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MailMetrics.s16), verticalArrangement = Arrangement.spacedBy(MailMetrics.s10)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (facts == null) Text("Reading…", style = MaterialTheme.typography.bodyMedium)
        facts?.forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().testTag(CONFIG_FACT_TAG + k)) {
                Text(k, Modifier.width(MailMetrics.s132), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(v, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (buttons.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(MailMetrics.s10)) {
            buttons.forEach { (label, run) -> OutlinedButton(onClick = run) { Text(label) } }
        }
    }
}

/** Reads off the main thread; a failure is a row saying why, never an empty page. */
@Composable
private fun readFacts(vararg keys: Any?, read: suspend () -> Facts): Facts? = produceState<Facts?>(null, *keys) {
    value = withContext(Dispatchers.IO) {
        runCatching { read() }.getOrElse { listOf("Status" to notAvailable(it.message ?: it.javaClass.simpleName)) }
    }
}.value

private fun intelRepository(context: Context) = context.sterna().intel

private suspend fun intelStatus(context: Context): Pair<IntelStatus?, String> =
    when (val r = intelRepository(context).status()) {
        is IntelRepository.Result.Ok -> r.value to ""
        is IntelRepository.Result.Failed -> null to notAvailable("${r.type}: ${r.message}")
    }

private fun time(ms: Long?): String = if (ms == null || ms <= 0) "never" else DateFormat.getDateTimeInstance().format(java.util.Date(ms))

/** The service reports epoch seconds. */
private fun epoch(s: Long?): String = time(s?.times(1000))

@Composable
internal fun NoAccountPage() = ConfigPageBody(
    "No mailbox for this page", "RSS is a feed account.",
    listOf("Status" to notAvailable("this page works on a mail account; pick one in the Accounts row")),
)

@Composable
internal fun AccountSummaryPage(account: StoredAccount?, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    if (account == null) return ConfigPageBody("Account", "No account yet.", emptyList(), listOf("Add account" to { onOpen("addAccount") }))
    val signedIn = context.sterna().accountStore.credentials(account.id) != null
    ConfigPageBody(
        account.label(), "The selected account; it scopes the Account row.",
        listOf(
            "Address" to account.username,
            "Protocol" to account.protocol.name,
            "Server" to account.server.ifBlank { account.imapHost },
            "Sign-in" to if (signedIn) "signed in (${account.authType.name})" else "sign-in needed",
            "Unread" to account.unread.toString(),
            "Identities" to (account.serverIdentities.size + account.identities.size).toString(),
        ),
        listOf("Account settings" to { onOpen("accountFocus/$FOCUS_OTHERS/${account.id}") }),
    )
}

@Composable
internal fun IdentitiesPage(account: StoredAccount?, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    if (account == null) return NoAccountPage()
    var reload by remember { mutableIntStateOf(0) }
    val facts = readFacts(account.id, reload) {
        val c = context.sterna()
        val server = if (account.protocol == MailProtocol.IMAP) account.serverIdentities
        else runCatching { c.mailRepository.serverIdentities(c.accountStore.credentials(account.id)!!) }.getOrElse { account.serverIdentities }
        val rows = server.map { "Server" to it.display() } + account.identities.map { "Local alias" to it.display() }
        rows.ifEmpty { listOf("Status" to "no identity beyond the account address ${account.username}") }
            .mapIndexed { i, (k, v) -> "$k ${i + 1}" to v }
    }
    ConfigPageBody(
        "Identities", "The addresses this account can send as (Identity/get, plus local aliases).", facts,
        listOf("Add or edit" to { onOpen("accountFocus/$FOCUS_SIGNATURES/${account.id}") }, "Read again" to { reload++; Unit }),
    )
}

private fun certificateFacts(host: String, port: Int): Facts {
    (SSLSocketFactory.getDefault().createSocket() as SSLSocket).use { s ->
        s.connect(InetSocketAddress(host, port), 5000)
        s.soTimeout = 5000
        s.startHandshake()
        val cert = s.session.peerCertificates.first() as X509Certificate
        val days = (cert.notAfter.time - System.currentTimeMillis()) / 86_400_000
        return listOf("TLS expires" to "${time(cert.notAfter.time)} ($days days)", "TLS issuer" to cert.issuerX500Principal.name.substringBefore(',', cert.issuerX500Principal.name))
    }
}

private suspend fun txt(name: String): List<String>? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return withTimeoutOrNull(5000) {
        suspendCancellableCoroutine { done ->
            val cancel = CancellationSignal()
            done.invokeOnCancellation { cancel.cancel() }
            DnsResolver.getInstance().rawQuery(
                null, name, DnsResolver.CLASS_IN, 16, DnsResolver.FLAG_EMPTY, Runnable::run, cancel,
                object : DnsResolver.Callback<ByteArray> {
                    override fun onAnswer(answer: ByteArray, rcode: Int) { done.resume(txtAnswers(answer)) }
                    override fun onError(error: DnsResolver.DnsException) { done.resume(null) }
                },
            )
        }
    }
}

private fun record(answers: List<String>?, prefix: String): String =
    if (answers == null) notAvailable("the DNS lookup did not answer")
    else answers.firstOrNull { it.startsWith(prefix, ignoreCase = true) } ?: "no $prefix record published"

@Composable
internal fun SecurityPage(account: StoredAccount?) {
    if (account == null) return NoAccountPage()
    val facts = readFacts(account.id) {
        val imap = account.protocol == MailProtocol.IMAP
        val url = account.server.let { if ("://" in it) it else "https://$it" }.toHttpUrlOrNull()
        val host = if (imap) account.imapHost else url?.host.orEmpty()
        val domain = account.username.substringAfter('@', "")
        val tls = runCatching { certificateFacts(host, if (imap) account.imapPort else url?.port ?: 443) }
            .getOrElse { listOf("TLS expires" to notAvailable("no TLS answer from $host: ${it.message}")) }
        val dns: Facts = if (domain.isBlank()) listOf("DNS" to notAvailable("the account address has no domain"))
        else listOf(
            "SPF published" to record(txt(domain), "v=spf1"),
            "DMARC published" to record(txt("_dmarc.$domain"), "v=DMARC1"),
            "DKIM" to notAvailable("the app does not know the domain's DKIM selector"),
        )
        listOf("App passwords" to notAvailable("the server's admin API is not reachable from the phone"), "Server" to host) + tls + dns
    }
    ConfigPageBody("Security", "Server certificate and the domain's published mail records (records, not per-message results).", facts)
}

private fun bytes(n: Long): String = if (n >= 1 shl 20) "%.1f MB".format(n / 1048576.0) else "${n / 1024} KB"

@Composable
internal fun QuotaPage(account: StoredAccount?) {
    val context = LocalContext.current
    if (account == null) return NoAccountPage()
    val facts = readFacts(account.id) {
        val c = context.sterna()
        val quotas = c.accountStore.credentials(account.id)?.let { c.mailRepository.loadQuotas(it) }.orEmpty()
        val server = quotas.map { q ->
            val limit = q.limit
            val used = if (q.resourceType == "octets") bytes(q.used) else q.used.toString()
            val free = limit?.let { if (q.resourceType == "octets") bytes(it - q.used) else (it - q.used).toString() }
            q.name.ifBlank { q.resourceType } to if (free == null) "$used used, no limit" else "$used used, $free free"
        }.ifEmpty { listOf("Server quota" to notAvailable("the server reported no quota (IMAP, no quota support, or unreachable)")) }
        server + c.mailRepository.observeMailboxes(account.id).first().map { it.name to "${it.totalEmails} messages, size not reported per folder" }
    }
    ConfigPageBody("Quota", "Used and free as the server reports it (JMAP quota); per folder the server gives counts only.", facts)
}

@Composable
internal fun SyncPage(account: StoredAccount?, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    if (account == null) return NoAccountPage()
    val facts = readFacts(account.id) {
        val c = context.sterna()
        val s = c.settingsRepository
        val monitor = c.mailRepository.monitor.state.value
        listOf(
            "Delivery" to s.deliveryMode.first().name,
            "Push now" to PushController.statusFor(context, account.id).javaClass.simpleName,
            "Mail window" to c.accountStore.syncWindow(account.id).name,
            "Offline bodies" to s.offlineWindow.first().toString(),
            "Body cache limit" to s.bodyCacheLimit.first().toString(),
            "Attachments" to s.offlineAttachmentLimit.first().toString(),
            "Last offline sync" to time(s.offlineLastSync.first()),
            "Last check" to (monitor.lastCheckMs?.let { lastSyncAgo(it) } ?: "none since the app started"),
        )
    }
    ConfigPageBody(
        "Sync", "How and how much this account is fetched.", facts,
        listOf("Change delivery" to { onOpen("notifications") }, "Change offline window" to { onOpen("reading") }),
    )
}

@Composable
internal fun LabelsPage() {
    val context = LocalContext.current
    val facts = readFacts(Unit) {
        when (val r = intelRepository(context).taxonomy()) {
            is IntelRepository.Result.Ok -> r.value.filter { it.keyword != null }.map { it.code to "${it.name} · colour ${notAvailable("the taxonomy declares none")}" }
            is IntelRepository.Result.Failed -> listOf("Status" to notAvailable("${r.type}: ${r.message}"))
        }
    }
    ConfigPageBody("Labels", "The categories Mail Intelligence files into, from its taxonomy.", facts)
}

private suspend fun filterRules(context: Context, account: StoredAccount): Pair<List<FilterRule>?, String> {
    val c = context.sterna()
    val credentials = c.accountStore.credentials(account.id) ?: return null to notAvailable("sign-in needed")
    return when (val s = c.mailRepository.loadFilterRules(credentials)) {
        is FilterRulesState.Loaded -> s.rules to ""
        else -> null to notAvailable("this account has no server-side filters (Sieve)")
    }
}

@Composable
internal fun BlockedPage(account: StoredAccount?, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    if (account == null) return NoAccountPage()
    val facts = readFacts(account.id) {
        val (rules, why) = filterRules(context, account)
        if (rules == null) listOf("Status" to why)
        else blockedSenders(rules).mapIndexed { i, r -> "Blocked ${i + 1}" to "${r.value} -> ${r.moveTo}${if (r.enabled) "" else " (off)"}" }
            .ifEmpty { listOf("Block list" to "empty") } +
            ("Allow list" to notAvailable("the app writes no allow rules"))
    }
    ConfigPageBody(
        "Blocked senders", "Senders the server files away on arrival (Sieve). Edit or unblock them in Filter.", facts,
        listOf("Edit in Filter" to { onOpen("filters") }),
    )
}

/** #2404 the list lives in c3-infra-mcp, which this phone cannot call: said, with the addresses it would be about. */
internal const val SUPPRESSIONS_WHY =
    "the c3-infra-mcp tool mail.oci.suppressions (#2404) is not live on the fleet router, and Cloud Mail has no fleet endpoint to c3-infra-mcp"

@Composable
internal fun SuppressionsPage(account: StoredAccount?) {
    if (account == null) return NoAccountPage()
    val addresses = (listOf(account.username) + account.serverIdentities.map { it.email } + account.identities.map { it.email }).distinct()
    ConfigPageBody(
        "Suppressions", "OCI Email Delivery suppression list for this account's addresses.",
        listOf("Status" to notAvailable(SUPPRESSIONS_WHY), "Addresses" to addresses.joinToString("\n"), "Remove" to notAvailable("same reason")),
    )
}

@Composable
internal fun MailIntelPage() {
    val context = LocalContext.current
    var reload by remember { mutableIntStateOf(0) }
    val facts = readFacts(reload) {
        val (status, why) = intelStatus(context)
        if (status == null) listOf("Status" to why) else
            listOf(
                "Tier 0" to "Sieve rules and the sorter's views",
                "Tier 1 mode" to (status.tier1?.mode ?: notAvailable("the service reports no tier 1 block")),
            ) + status.modules.map { it.id to "switch ${if (it.switchOn) "on" else "off"} · ${it.health}" } +
            ("Change" to notAvailable("switches and the mode are never forwarded to the phone (/v1/switches)"))
    }
    ConfigPageBody("Mail intelligence", "Sorting mode and the mail.intel switches, from the service's /v1/status.", facts, listOf("Read again" to { reload++; Unit }))
}

@Composable
internal fun CostModelsPage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val facts = readFacts(Unit) {
        val provider = MailAiRegistry.provider(MailTextToolsPrefs.providerId(context))
        val model = MailTextToolsPrefs.modelId(context, provider.id)
        val lane = if (model.endsWith(":free")) "free lane" else "not a :free model; the provider's price applies"
        val tools = listOf("Enhancement", "Resume", "Answer Prediction", "Translation").map { it to "${provider.id} · $model · $lane" }
        val usage: Facts = when (val r = intelRepository(context).usage("service_model")) {
            is IntelRepository.Result.Ok -> r.value.rows.filter { it.key.startsWith("mail-") }
                .map { it.key to "${it.calls} calls (${it.localCalls} local) · $${it.costUsd}" }
                .ifEmpty { listOf("Gateway usage" to "no mail-* call recorded") }
            is IntelRepository.Result.Failed -> listOf("Gateway usage" to notAvailable("${r.type}: ${r.message}"))
        }
        val caps: Facts = when (val r = intelRepository(context).budgets()) {
            is IntelRepository.Result.Ok -> r.value.services.filter { it.scope.startsWith("mail-") }
                .map { "Cap ${it.scope}" to if (it.cap.off) "0 USD: paid calls refused" else "day ${it.cap.dailyUsd} / month ${it.cap.monthlyUsd} USD" }
            is IntelRepository.Result.Failed -> listOf("Caps" to notAvailable("${r.type}: ${r.message}"))
        }
        tools + usage + caps
    }
    ConfigPageBody(
        "Cost & models", "Model and lane per text tool, then what the gateway recorded for mail services.", facts,
        listOf("Change model" to { onOpen("textAiRouting") }),
    )
}

internal enum class MailMcp(val title: String, val sub: String, val module: String?, val tool: (String) -> Boolean) {
    MAIL("Mail App MCP", "The tools agents use on your mail: cloudy-apps-communication-mcp (it replaced cloud-mail-mcp).", null, { true }),
    GRAPH("Mail Graph RAG MCP", "The knowledge graph tools of the same MCP, over the service's search_graph module.", "search_graph",
        { "graph" in it || it == "mail_thread" }),
    SEMANTIC("Mail Semantic Search MCP", "The semantic search tools of the same MCP, over the search_semantic module.", "search_semantic",
        { "semantic" in it }),
}

internal data class McpProbe(val facts: Facts, val endpoint: String)

/** One real MCP round trip (initialize, tools/list) against [base]: the status, route, version and tools are what answered. */
internal fun probeMcp(
    base: String,
    mcp: MailMcp,
    router: EndpointRouter = FleetTransport.router,
    bearers: FleetBearers = FleetTransport.bearers,
): McpProbe {
    val endpoint = base.trimEnd('/') + "/mcp"
    val http = IntelHttp(router, bearers)
    val publicHost = endpoint.toHttpUrlOrNull()?.host.orEmpty()
    val started = System.currentTimeMillis()
    val hello = http.rpc(
        endpoint,
        """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"cloud-mail","version":"1"}}}""",
    )
    val ms = System.currentTimeMillis() - started
    val mesh = router.isMeshHost(hello.host)
    val list = if (hello.ok) http.rpc(endpoint, """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""", hello.session) else null
    val tools = toolNames(list?.let { rpcObject(it.body) }).filter(mcp.tool)
    return McpProbe(
        listOf(
            "Status" to if (hello.ok) "reachable · $ms ms (${if (mesh) "mesh" else "public"})" else "HTTP ${hello.code} from ${hello.host}",
            "Endpoint" to endpoint,
            "Route" to "mesh first, public bearer fallback · used now: ${if (mesh) "mesh" else "public"}",
            "Token" to "fleet bearer · " + tokenFingerprint(bearers.forHost(publicHost)),
            "Last call" to notAvailable("the MCP keeps no call log the phone can read"),
            "Version" to (serverVersion(rpcObject(hello.body)) ?: notAvailable("the server named none")),
            "Tools (${tools.size})" to tools.joinToString(" · ").ifEmpty { notAvailable("tools/list returned none") },
        ),
        endpoint,
    )
}

@Composable
internal fun McpPage(mcp: MailMcp) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var test by remember(mcp) { mutableIntStateOf(0) }
    var endpoint by remember(mcp) { androidx.compose.runtime.mutableStateOf("") }
    val facts = readFacts(mcp, test) {
        val probe = runCatching { probeMcp(MailFleetServices.communicationMcpBase(), mcp) }.onSuccess { endpoint = it.endpoint }
            .getOrElse { McpProbe(listOf("Status" to "unreachable: ${it.message}"), "") }
        val module = mcp.module?.let { id ->
            val (status, why) = intelStatus(context)
            listOf("Index module" to (status?.module(id)?.let { "switch ${if (it.switchOn) "on" else "off"} · ${it.health} · last run ${epoch(it.lastRun)}" } ?: why.ifEmpty { notAvailable("the service reports no $id module") }))
        }.orEmpty()
        probe.facts + module
    }
    ConfigPageBody(
        mcp.title, mcp.sub, facts,
        listOf(
            "Test connection" to { test++; Unit },
            "Copy endpoint" to { if (endpoint.isNotEmpty()) clipboard.setText(AnnotatedString(endpoint)) },
        ),
    )
}

@Composable
internal fun McpAccessPage() = ConfigPageBody(
    "Access", "Which agents may use each MCP.",
    MailMcp.entries.flatMap { m ->
        listOf(m.title to notAvailable("the MCP publishes no per-agent grant (read-only or read-write) and no recent calls"))
    } + ("Reaching it" to "over the public route a call needs the fleet bearer; over the mesh it needs a mesh address"),
)

@Composable
internal fun IndexStatusPage() {
    val context = LocalContext.current
    var reload by remember { mutableIntStateOf(0) }
    val facts = readFacts(reload) {
        val (status, why) = intelStatus(context)
        if (status == null) listOf("Status" to why) else {
            listOf("search_semantic" to "Semantic", "search_graph" to "Graph RAG").flatMap { (id, name) ->
                val m = status.module(id) ?: return@flatMap listOf(name to notAvailable("the service reports no $id module"))
                listOf(
                    "$name last run" to "${epoch(m.lastRun)} · ${m.lastOutcome ?: "no outcome"}",
                    "$name backlog" to (m.backlog?.toString() ?: "not reported"),
                )
            } + listOf("Graph" to (status.graph?.let { "${it.nodes} nodes · ${it.edges} edges · ${it.messages} messages" } ?: "not reported")) +
                ("Rebuild" to notAvailable("reindex is never forwarded to the phone (/v1/reindex)"))
        }
    }
    ConfigPageBody("Index status", "The Graph RAG and Semantic indexes, from the service's /v1/status.", facts, listOf("Read again" to { reload++; Unit }))
}

@Composable
internal fun HealthPage() {
    val context = LocalContext.current
    var reload by remember { mutableIntStateOf(0) }
    val facts = readFacts(reload) {
        val link = runCatching { MailFleetServices.communicationMcpBase() }
        val routes = FleetTransport.router.status.value.map { (key, route) -> "Route $key" to route.state().name.lowercase() }
        val errors = context.sterna().mailRepository.monitor.state.value.errors.takeLast(5)
            .mapIndexed { i, e -> "Error ${i + 1}" to "${time(e.atMs)} ${e.where}: ${e.message}" }
        listOf("Fleet link" to link.fold({ "registered: $it" }, { notAvailable(it.message.orEmpty()) })) +
            routes.ifEmpty { listOf("Route" to "no fleet call made yet") } +
            errors.ifEmpty { listOf("Last errors" to "none since the app started") }
    }
    ConfigPageBody("Health", "This app's fleet link, the route in use and its last errors.", facts, listOf("Read again" to { reload++; Unit }))
}

@Composable
internal fun DataExportPage(account: StoredAccount?, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    var pending by remember { androidx.compose.runtime.mutableStateOf("") }
    var result by remember { androidx.compose.runtime.mutableStateOf("nothing exported yet") }
    val rules = produceState<Pair<List<FilterRule>?, String>?>(null, account?.id) {
        value = withContext(Dispatchers.IO) {
            if (account == null) null to notAvailable("no mail account selected")
            else runCatching { filterRules(context, account) }.getOrElse { null to notAvailable(it.message.orEmpty()) }
        }
    }.value
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) result = runCatching {
            context.contentResolver.openOutputStream(uri)!!.use { it.write(pending.toByteArray()) }
            "written"
        }.getOrElse { "failed: ${it.message}" }
    }
    val buttons = buildList<Pair<String, () -> Unit>> {
        add("Export settings" to { onOpen("backup") })
        val list = rules?.first
        if (account != null && list != null) add("Export filters" to { pending = filtersExport(account.username, list); save.launch("mail-filters.json") })
    }
    ConfigPageBody(
        "Data export", "Settings leave through Backup & restore; filters as a JSON file.",
        listOf(
            "Filters" to (rules?.let { r -> r.first?.let { "${it.size} rules" } ?: r.second } ?: "reading…"),
            "Last export" to result,
        ),
        buttons,
    )
}
