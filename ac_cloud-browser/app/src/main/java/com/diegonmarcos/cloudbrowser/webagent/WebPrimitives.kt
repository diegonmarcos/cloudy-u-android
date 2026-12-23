package com.diegonmarcos.cloudbrowser.webagent

import com.diegonmarcos.superapp.browser.AgentPolicy
import org.json.JSONObject

/**
 * #2261 how an engine reaches its own WebView: Open Dive in-process (evaluateJavascript, a view draw, dispatchTouchEvent), Browser Use /
 * WebBrain over the DevTools protocol. Blocking; never called on the main thread. [eval] runs [body] as a function body and answers its value.
 */
interface WebTransport {
    fun eval(body: String): Any?
    /** A tap at CSS viewport coordinates. */
    fun tap(x: Double, y: Double)
    /** Replace the focused field's value ([selector] is that field, for transports that set it through the DOM). */
    fun type(selector: String, text: String)
    fun navigate(url: String)
    /** A base64 JPEG of the page. It stays in this app and with the IPC caller: the model never gets it. */
    fun screenshot(): String
}

class Refused(message: String) : Exception(message)

/** #2261 what an agent may never do, whatever a model or an IPC caller asks. Pure. */
class WebGuards(private val blockedHosts: List<String>) {
    /** Why [url] may not be opened, or null: http(s) only, never a loopback or private on-phone name (the phone's own admin APIs). */
    fun refuseUrl(url: String): String? {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return "only http(s) pages"
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase()?.trim('[', ']')?.trimEnd('.') ?: return "no host in the address"
        // a number-only or hex host is another spelling of an IPv4 address (2130706433, 0x7f000001)
        if (host.all { it.isDigit() } || host.startsWith("0x") || host == "::" || host.startsWith("::ffff:")) return "refused: $host is not a plain host name"
        val hit = blockedHosts.any { b -> if (b.endsWith(".")) host.startsWith(b) else host == b || host.endsWith(".$b") }
        return if (hit) "refused: $host is this phone itself" else null
    }

    /** True for a password, card or one-time-code field: it is never filled (Cloud Vault does that). */
    fun sensitive(field: JSONObject): Boolean {
        if (field.optString("type").lowercase() == "password") return true
        val auto = field.optString("autocomplete").lowercase()
        if (auto.startsWith("cc-") || "password" in auto || "one-time" in auto) return true
        return listOf("name", "id", "placeholder", "label").any { k ->
            field.optString(k).let { it.isNotBlank() && AgentPolicy.refuse("fill_form", JSONObject().put("fields", JSONObject().put(it, "x"))) != null }
        }
    }
}

/** The page reader and the named primitives, one implementation over either transport. */
class WebPrimitives(private val t: WebTransport, private val guards: WebGuards, private val settle: () -> Unit = {}) {
    fun read(): JSONObject = JSONObject(t.eval(READ) as? String ?: "{}")

    fun navigate(url: String): JSONObject {
        guards.refuseUrl(url)?.let { throw Refused(it) }
        t.navigate(url); settle()
        return landed()
    }

    fun click(ref: Int): JSONObject {
        val at = locate(ref)
        t.tap(at.getDouble("x"), at.getDouble("y")); settle()
        return landed().put("clicked", ref)
    }

    fun fill(ref: Int, text: String, submit: Boolean): JSONObject {
        val at = locate(ref)
        if (guards.sensitive(at)) throw Refused("refused: the agent never fills passwords, card numbers or codes")
        t.tap(at.getDouble("x"), at.getDouble("y"))
        t.type(selector(ref), text)
        if (submit) {
            t.eval("var e=document.querySelector(${JSONObject.quote(selector(ref))});if(!e)return false;" +
                "var k={key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true};" +
                "if(e.dispatchEvent(new KeyboardEvent('keydown',k))&&e.form)e.form.requestSubmit();e.dispatchEvent(new KeyboardEvent('keyup',k));return true")
            settle()
        }
        return landed().put("filled", ref)
    }

    fun scroll(dy: Int): JSONObject = JSONObject(t.eval("window.scrollBy(0,$dy);return JSON.stringify({y:Math.round(scrollY),height:document.documentElement.scrollHeight})") as? String ?: "{}")

    fun screenshot(): String = t.screenshot()

    /** Where the page is now; a click or a redirect that reached the phone itself is left at once. */
    private fun landed(): JSONObject {
        val url = t.eval("return location.href") as? String ?: ""
        if (url.startsWith("http", true)) guards.refuseUrl(url)?.let { t.navigate("about:blank"); throw Refused(it) }
        return JSONObject().put("url", url).put("title", t.eval("return document.title") as? String ?: "")
    }

    private fun locate(ref: Int): JSONObject {
        val raw = t.eval("var e=document.querySelector(${JSONObject.quote(selector(ref))});if(!e)return null;e.scrollIntoView({block:'center',inline:'center'});" +
            "var r=e.getBoundingClientRect();return JSON.stringify({x:r.left+r.width/2,y:r.top+r.height/2,type:e.type||'',autocomplete:e.getAttribute('autocomplete')||''," +
            "name:e.getAttribute('name')||'',id:e.id||'',placeholder:e.getAttribute('placeholder')||'',label:e.getAttribute('aria-label')||''})") as? String
        return JSONObject(raw ?: throw Refused("no element $ref on this page: read it again"))
    }

    companion object {
        fun selector(ref: Int) = "[data-wa-ref=\"$ref\"]"

        /** The DOM reading: visible text and the interactive elements, each numbered. A password field's value is never read. */
        const val READ = "var out=[],n=0;document.querySelectorAll('[data-wa-ref]').forEach(function(e){e.removeAttribute('data-wa-ref')});" +
            "var all=document.querySelectorAll('a[href],button,input,textarea,select,[role=button],[role=link],[onclick],[contenteditable=true]');" +
            "for(var i=0;i<all.length&&out.length<120;i++){var e=all[i],r=e.getBoundingClientRect(),s=getComputedStyle(e);" +
            "if(!r.width||!r.height||s.visibility==='hidden'||s.display==='none'||e.type==='hidden')continue;e.setAttribute('data-wa-ref',++n);" +
            "var v=e.type==='password'?'':(e.value||'');" +
            "out.push({ref:n,tag:e.tagName.toLowerCase(),type:e.type||'',label:String(e.getAttribute('aria-label')||e.innerText||e.getAttribute('placeholder')||e.name||v).trim().slice(0,80)," +
            "href:(e.href||'').slice(0,200)})}" +
            "return JSON.stringify({url:location.href,title:document.title,text:(document.body?document.body.innerText:'').slice(0,6000),elements:out})"
    }
}
