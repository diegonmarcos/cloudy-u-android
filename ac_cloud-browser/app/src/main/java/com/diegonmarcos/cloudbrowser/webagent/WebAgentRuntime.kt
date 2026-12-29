package com.diegonmarcos.cloudbrowser.webagent

import android.content.Context
import android.os.PowerManager
import android.webkit.WebView
import com.diegonmarcos.cloudbrowser.BuildConfig
import com.diegonmarcos.cloudbrowser.search.SearchAddon
import com.diegonmarcos.cloudbrowser.sites.SitesDecl
import com.diegonmarcos.superapp.ai.AiRequest
import com.diegonmarcos.superapp.ai.AiTool
import com.diegonmarcos.superapp.ai.toAiJson
import com.diegonmarcos.superapp.browser.AgentLoop
import com.diegonmarcos.superapp.browser.DevTools
import com.diegonmarcos.superapp.headless.HeadlessBrowserService
import com.diegonmarcos.superapp.headless.HeadlessRuntime
import kotlinx.serialization.json.JsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * #2261 the process-wide wiring of both WebView engines. Each engine drives ONLY its own off-screen sessions of libs:headless-browser
 * (a profile of its own: none of the person's tabs, cookies or saved data), never the visible browser. WebView remote debugging is on
 * only while the DevTools engine is working, then goes back to what the person set.
 */
class WebAgentRuntime private constructor(private val app: Context, val decl: WebAgentDecl) {
    private val headless get() = HeadlessRuntime.get(app)
    private val guards = WebGuards(decl.blockedHosts)
    private val opened = ConcurrentHashMap<String, LinkedHashMap<String, String>>()   // engine -> session id -> first url
    private val selected = ConcurrentHashMap<String, String>()
    private val locks = decl.engines.associate { it.id to Any() }
    private val jobs = LinkedHashMap<String, WebJob>()
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "web-agent").apply { isDaemon = true } }
    private var seq = 0
    private var debugHolds = 0

    /** Every IPC method and every button of the page; the reply is always {ok, ...}, never an exception. */
    fun call(engine: String, method: String, args: JSONObject): JSONObject = try {
        val e = decl.engine(engine) ?: throw Refused("no engine $engine")
        if (method !in decl.methods) throw Refused("unknown method $method")
        when (method) {
            "status" -> ok().put("engine", e.id).put("tabs", tabList(e.id)).put("jobs", JSONArray(jobList(e.id, args.optString("id")).map { it.json(args.optString("id").isNotEmpty()) }))
            "stop" -> {
                jobList(e.id, args.optString("id")).filter { it.state == WebJob.RUNNING }.forEach { it.stopped = true }
                ok()
            }
            "run_goal" -> runGoal(e, args)
            else -> {
                if (jobList(e.id, "").any { it.state == WebJob.RUNNING }) throw Refused("a goal is running: stop it or wait")
                awake()
                synchronized(locks.getValue(e.id)) { primitive(e, method, args) }
            }
        }
    } catch (t: Exception) {
        JSONObject().put("ok", false).put("error", t.message ?: t.javaClass.simpleName)
    }

    fun jobList(engine: String, id: String): List<WebJob> = synchronized(jobs) { jobs.values.filter { it.engine == engine && (id.isEmpty() || it.id == id) } }

    private fun ok() = JSONObject().put("ok", true)

    private fun awake() {
        if (!app.getSystemService(PowerManager::class.java).isInteractive) throw Refused("screen is off: no work while the screen is dark")
        HeadlessBrowserService.ensure(app)
    }

    private fun primitive(e: WebEngine, method: String, a: JSONObject): JSONObject {
        if (method == "tabs") return tabs(e, a)
        val tab = a.optString("tab").ifEmpty { selected[e.id].orEmpty() }
        if (method == "navigate" && (tab.isEmpty() || headless.dispatcher.handle(tab) == null)) return tabs(e, JSONObject().put("action", "open").put("url", a.getString("url")))
        return onPage(e, tab) { page ->
            when (method) {
                "read" -> page.read()
                "click" -> page.click(a.getInt("ref"))
                "fill" -> page.fill(a.getInt("ref"), a.getString("text"), a.optBoolean("submit"))
                "scroll" -> page.scroll(a.optInt("dy", 600))
                "navigate" -> page.navigate(a.getString("url"))
                "screenshot" -> JSONObject().put("mime", "image/jpeg").put("base64", page.screenshot())
                else -> throw Refused("unknown method $method")
            }.put("ok", true).put("tab", tab)
        }
    }

    private fun tabList(engine: String) = JSONArray(synchronized(opened) { opened[engine].orEmpty().toList() }
        .filter { headless.dispatcher.handle(it.first) != null }
        .map { JSONObject().put("id", it.first).put("url", it.second).put("selected", selected[engine] == it.first) })

    private fun tabs(e: WebEngine, a: JSONObject): JSONObject {
        val id = a.optString("tab")
        when (a.optString("action", "list")) {
            "list" -> {}
            "open" -> {
                val url = a.optString("url")
                guards.refuseUrl(url)?.let { throw Refused(it) }
                val tab = "wa-${e.id}-${synchronized(this) { ++seq }}"
                val r = headless.dispatcher.command(JSONObject().put("cmd", "open").put("url", url).put("session", tab).put("agent", e.id).put("profile", "webagent-${e.id}"))
                if (!r.optBoolean("ok")) { headless.dispatcher.close(tab); throw Refused(r.optJSONObject("error")?.optString("message").orEmpty()) }
                synchronized(opened) { opened.getOrPut(e.id) { LinkedHashMap() }[tab] = url }
                selected[e.id] = tab
            }
            "select" -> { if (headless.dispatcher.handle(id) == null || synchronized(opened) { opened[e.id]?.containsKey(id) } != true) throw Refused("no tab $id"); selected[e.id] = id }
            "close" -> {
                if (synchronized(opened) { opened[e.id]?.remove(id) } == null) throw Refused("no tab $id")
                headless.dispatcher.close(id)
                selected.remove(e.id, id)
            }
            else -> throw Refused("tabs action list|open|close|select")
        }
        return ok().put("tabs", tabList(e.id))
    }

    /** [f] on the engine's page [tab] through the engine's transport. */
    private fun <T> onPage(e: WebEngine, tab: String, f: (WebPrimitives) -> T): T {
        if (synchronized(opened) { opened[e.id]?.containsKey(tab) } != true) throw Refused("no open tab: navigate first")
        val handle = headless.dispatcher.handle(tab) ?: throw Refused("the tab was closed: navigate again")
        val view = headless.engine.viewOf(handle)
        val inProcess = InProcessTransport(view)
        fun settle() { Thread.sleep(400); val end = System.currentTimeMillis() + 10_000; while (System.currentTimeMillis() < end && runCatching { inProcess.eval("return document.readyState") }.getOrNull() != "complete") Thread.sleep(200) }
        if (e.transport != "cdp") return f(WebPrimitives(inProcess, guards, ::settle))
        val marker = java.util.UUID.randomUUID().toString()
        debugging(true)
        try {
            inProcess.eval("window.__cloudAgent=${JSONObject.quote(marker)};return true")
            return CdpTransport(marker).use { f(WebPrimitives(it, guards, ::settle)) }
        } finally { debugging(false) }
    }

    @Synchronized private fun debugging(on: Boolean) {
        debugHolds = (debugHolds + if (on) 1 else -1).coerceAtLeast(0)
        val wanted = debugHolds > 0 || DevTools.remoteDebugging || !headless.status().isNull("cdp")
        onMain { WebView.setWebContentsDebuggingEnabled(wanted) }
    }

    private fun runGoal(e: WebEngine, a: JSONObject): JSONObject {
        val goal = a.optString("goal").trim()
        if (goal.isEmpty() || goal.length > 4000) throw Refused("run_goal needs a goal (1..4000 characters)")
        awake()
        val url = a.optString("url")
        if (url.isNotEmpty()) synchronized(locks.getValue(e.id)) { tabs(e, JSONObject().put("action", "open").put("url", url)) }
        val tab = selected[e.id].orEmpty()
        if (tab.isEmpty() || headless.dispatcher.handle(tab) == null) throw Refused("no open tab: pass url")
        val job = synchronized(jobs) {
            if (jobs.values.any { it.engine == e.id && it.state == WebJob.RUNNING }) throw Refused("a goal is already running")
            WebJob("${e.id}-${System.currentTimeMillis().toString(36)}", e.id, goal).also {
                jobs[it.id] = it
                while (jobs.size > 10) jobs.remove(jobs.keys.first())
            }
        }
        val done = pool.submit {
            synchronized(locks.getValue(e.id)) {
                runCatching {
                    onPage(e, tab) { page ->
                        WebGoal(decl, page).run(job, e.prompt, a.optInt("max_steps", decl.maxSteps), model(job))
                        job.screenshot = runCatching { page.screenshot() }.getOrDefault("")
                    }
                }.onFailure { job.error = it.message ?: it.javaClass.simpleName; job.state = WebJob.FAILED }
            }
        }
        val wait = if (a.has("wait_ms")) a.optLong("wait_ms").coerceIn(0, 280_000) else decl.waitMs
        if (wait > 0) runCatching { done.get(wait, java.util.concurrent.TimeUnit.MILLISECONDS) }
        return ok().put("job", job.json(job.state != WebJob.RUNNING))
    }

    /** The fleet's model route, as the AI add-on takes it: the body to the AI-key owner engine, which adds the key. */
    private fun model(job: WebJob): (JSONArray) -> AgentLoop.ModelTurn {
        val specs: List<AiTool> = decl.tools.map { t ->
            object : AiTool {
                override val name = t.id
                override val description = t.description
                override val schema = t.schema().toString()
                override fun run(args: JsonObject) = "executed by the agent loop"
            }
        }
        val backend = SearchAddon.get(BuildConfig.SEARCH_CONFIG_B64).backend(SearchAddon.agentRelay(app))
        return { messages ->
            // touching the tab between model turns keeps the idle sweep off a long goal
            headless.dispatcher.handle(selected[job.engine].orEmpty())
            val r = backend.chat(AiRequest(decl.model, emptyList(), tools = specs, wire = messages.toAiJson(), stream = false)) {}
            if (r.error != null) AgentLoop.ModelTurn(null, emptyList(), r.error)
            else AgentLoop.ModelTurn(r.text, r.toolCalls.map { AgentLoop.Call(it.id, it.name, AgentLoop.args(it.arguments)) })
        }
    }

    companion object {
        @Volatile private var instance: WebAgentRuntime? = null
        fun get(ctx: Context): WebAgentRuntime = instance ?: synchronized(this) {
            instance ?: WebAgentRuntime(ctx.applicationContext,
                WebAgentDecl(SitesDecl.parseBase64(BuildConfig.SITES_DECL_B64).domains.optJSONObject("webview") ?: JSONObject())).also { instance = it }
        }
    }
}
