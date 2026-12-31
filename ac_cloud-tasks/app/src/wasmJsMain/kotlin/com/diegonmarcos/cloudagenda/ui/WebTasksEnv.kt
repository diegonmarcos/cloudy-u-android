package com.diegonmarcos.cloudagenda.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudagenda.agent.AgentStatus
import com.diegonmarcos.cloudagenda.agent.MailItem
import com.diegonmarcos.cloudagenda.agent.MailSource
import com.diegonmarcos.cloudagenda.agent.SearchTasksTool
import com.diegonmarcos.cloudagenda.data.AgentConfig
import com.diegonmarcos.cloudagenda.data.Attachment
import com.diegonmarcos.cloudagenda.data.AttachmentKind
import com.diegonmarcos.cloudagenda.data.BacklogSnapshot
import com.diegonmarcos.cloudagenda.data.BacklogSource
import com.diegonmarcos.cloudagenda.data.DocumentTasksStore
import com.diegonmarcos.cloudagenda.data.IdbTasksDocument
import com.diegonmarcos.cloudagenda.data.MockTask
import com.diegonmarcos.cloudagenda.data.NotesDecl
import com.diegonmarcos.cloudagenda.data.NotesModel
import com.diegonmarcos.cloudagenda.data.NotesStore
import com.diegonmarcos.cloudagenda.data.ProjectSelection
import com.diegonmarcos.cloudagenda.data.SampleProjects
import com.diegonmarcos.cloudagenda.data.Structure
import com.diegonmarcos.cloudagenda.data.TaskFilter
import com.diegonmarcos.cloudagenda.data.TasksPrefsStore
import com.diegonmarcos.cloudagenda.data.ThemeMode
import com.diegonmarcos.cloudagenda.data.TripRoadmap
import com.diegonmarcos.cloudagenda.data.VaultState
import com.diegonmarcos.cloudagenda.data.dataObject
import com.diegonmarcos.cloudagenda.time.nowMillis
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.superapp.ai.AiChatPage
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiDesign
import com.diegonmarcos.superapp.ai.AiFile
import com.diegonmarcos.superapp.ai.AiFileSessions
import com.diegonmarcos.superapp.ai.AiGatewayBackend
import com.diegonmarcos.superapp.ai.AiMemoryPrefs
import com.diegonmarcos.superapp.ai.AiStandardHost
import com.diegonmarcos.superapp.ai.AiStrings
import com.diegonmarcos.superapp.ai.AiWeb
import com.diegonmarcos.superapp.ai.AiWebAccess
import com.diegonmarcos.superapp.ai.materialAiTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive

private val AI_ASSETS = listOf("ai/ai-design.json", "ai/ai-tasks.json", "ai/ai-catalogue.json", "ai/model-tabs.json", "ai/models-snapshot.json")
private const val VAULT_ROWS = "fleet-data/1/personal/repos-vault-rows.json"

/** The browser's TasksPrefs: the same file name and keys, in the page's kv. */
private class WebTasksPrefs(platform: AppPlatform) : TasksPrefsStore {
    private val kv = platform.kv("tasks_prefs")
    var themeMode: ThemeMode
        get() = ThemeMode.of(kv.getString("theme_mode"))
        set(v) = kv.putString("theme_mode", v.id)
    override var filter: TaskFilter
        get() = TaskFilter.decode(kv.getString("filter"))
        set(v) = kv.putString("filter", v.encode())
    override var selectedListId: String
        get() = kv.getString("selected_list") ?: ""
        set(v) = kv.putString("selected_list", v)
    var projectSelection: ProjectSelection
        get() = ProjectSelection.decode(kv.getString("home_projects"))
        set(v) = kv.putString("home_projects", v.encode())
}

/**
 * [TasksEnv] in a browser: the tasks in IndexedDB, the prefs and notes in the page's storage, the declarations from the page's documents.
 * The vault folders come from cloud-me-api with the visitor's session. Cloud Mail, the agent's worker, the system pickers and the backlog
 * clone are the phone's: each says so where it is asked for.
 */
internal class WebTasksEnv(private val platform: AppPlatform, document: IdbTasksDocument, private val scope: CoroutineScope) : TasksEnv {
    private val repo = DocumentTasksStore(document)
    private val prefs = WebTasksPrefs(platform)
    private fun doc(name: String) = platform.docs.require(name)
    private val projects = doc("projects")

    override val controller = TasksController(repo, prefs, scope).also { it.start() }

    override val themeMode: ThemeMode get() = prefs.themeMode
    override fun saveThemeMode(mode: ThemeMode) { prefs.themeMode = mode }

    override val host = object : TasksHost {
        override val mail = object : MailSource {
            override fun unavailableReason() = "Cloud Mail is read on the phone: a web page cannot open it."
            override fun recent(since: Long, limit: Int, subject: String): List<MailItem> = emptyList()
            override fun bodyText(accountId: String, id: String) = ""
        }

        /** An image or file link is a document of the phone's picker. */
        override fun pickDocument(kind: AttachmentKind) = Unit

        override fun open(a: Attachment) {
            if (a.uri.startsWith("https://") || a.uri.startsWith("http://")) platform.actions.openUrl(a.uri)
        }
    }

    override val pickedLink: Attachment? = null
    override fun consumePicked() = Unit

    /** The page carries no fixture: its views draw the visitor's own tasks. */
    override val mock: List<MockTask> = emptyList()
    override val projectScope = ProjectScope(prefs.projectSelection, SampleProjects.parseConfigs(projects)) { prefs.projectSelection = it }

    private val vault = platform.kv("cloud-me-api")
    private fun structureOf(state: VaultState): Structure {
        val rows = vault.getString("vault_rows").orEmpty()
        return Structure.parse(rows.ifBlank { "{}" }, doc("repos.outline"), doc("cloud-me-tasks"), if (rows.isBlank()) state else VaultState.READY)
    }

    override var structure: Structure by mutableStateOf(structureOf(VaultState.LOADING))
        private set

    override fun refreshStructure() {
        structure = structureOf(VaultState.LOADING)
        scope.launch {
            val url = doc("cloud_me_api").trimEnd('/') + "/me/repos/cloud-me_configs/file?path=" + VAULT_ROWS.replace("/", "%2F")
            val reply = platform.http.send(FleetRequest(url, accept = "text/plain"))
            val state = when {
                reply.code == 404 -> VaultState.EMPTY
                reply.ok && runCatching { dataObject(reply.body) }.isSuccess -> {
                    vault.putString("vault_rows", reply.body)
                    VaultState.READY
                }
                else -> VaultState.ERROR
            }
            structure = structureOf(state)
        }
    }

    override val trip: TripRoadmap = TripRoadmap.parse(doc("trip"))

    override val backlog: BacklogSource = BacklogSource { BacklogSnapshot(reason = "The backlog is the private clone Cloud Drive keeps on the phone; it is not published to a web page.") }

    override val notes: NotesModel = NotesDecl.parse(doc("notes")).let { decl ->
        val kv = platform.kv("tasks_notes")
        NotesModel(
            object : NotesStore {
                override fun read(): String? = kv.getString(decl.prefsKey)
                override fun write(text: String) = kv.putString(decl.prefsKey, text)
            },
            decl,
        )
    }

    private val chat: AiChatState by lazy {
        AiWeb.gatewayUrl = dataObject(doc("web_ai")).getValue("gateway_url").jsonPrimitive.content
        AiWeb.assets = AI_ASSETS.associateWith { doc("asset:$it").encodeToByteArray() }
        val ctx = AiWeb.context
        val cfg = AiConfig.load(ctx).copy(gatewayChatPath = dataObject(doc("web_ai")).getValue("chat_path").jsonPrimitive.content)
        AiChatState(
            AiStandardHost(
                cfg, AiFileSessions(AiFile("ai-sessions.json")), AiMemoryPrefs(cfg.defaultModel),
                gateway = AiGatewayBackend(cfg, AiWeb.gatewayUrl), tools = listOf(SearchTasksTool(repo)), design = AiDesign.load(ctx),
            ),
        )
    }

    /** The APK's panel, over the token row a page needs to reach the gateway. */
    @Composable
    override fun AiPanel() = Column {
        AiWebAccess()
        AiChatPage(
            chat, materialAiTheme(AiStrings(hello = "Search or ask", helloSub = "One box: ask me anything, or have me find a task.")),
            Modifier.weight(1f, fill = false), sessionsList = true,
        )
    }

    /** The gateway's CORS answer allows no agent header from a web page, so no agent is offered. */
    override val agents: List<AgentChoice> = emptyList()
    override fun loadModels(): List<ModelChoice> = emptyList()

    override val secret: String = ""
    override val secretAvailable: Boolean = false

    override fun saveAgent(config: AgentConfig, secret: String) = controller.saveAgent(config)

    override fun runAgent() = repo.recordAgentRun(nowMillis(), AgentStatus.MAIL_UNAVAILABLE, "The mail agent runs on the phone, where Cloud Mail is.")
}
