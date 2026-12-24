package com.diegonmarcos.superapp.screen

import com.diegonmarcos.superapp.logexport.LogExportContract

/**
 * #2300 the screen description and the self-actions, pure (no Android types) so the JVM tests pin them: the node model, its JSON, how a
 * caller names a node, and which action goes to which node. The View / Compose walkers fill the model; [ScreenApi] performs on it.
 */
object UiTree {
    const val MAX_NODES = 1500
    const val MAX_TEXT = 400
    /** What a password field reads as, always: its content never leaves the app. */
    const val REDACTED = "(redacted)"

    const val CLICK = "click"
    const val LONG_CLICK = "long_click"
    const val SET_TEXT = "set_text"
    const val SCROLL = "scroll"
    const val EXPAND = "expand"
    const val COLLAPSE = "collapse"
    const val DISMISS = "dismiss"
    const val BACK = "back"
    val ACTIONS = listOf(CLICK, LONG_CLICK, SET_TEXT, SCROLL, EXPAND, COLLAPSE, DISMISS, BACK)

    /** [bounds] is left, top, right, bottom in SCREEN pixels. [ref] names the node for an action, valid while the screen stands. */
    data class Node(
        val ref: String, val role: String, val text: String = "", val desc: String = "", val tag: String = "",
        val state: List<String> = emptyList(), val bounds: List<Int> = listOf(0, 0, 0, 0),
        val actions: List<String> = emptyList(), val children: List<Node> = emptyList(),
    )

    fun flatten(roots: List<Node>): List<Node> = roots.flatMap { listOf(it) + flatten(it.children) }

    fun toJson(n: Node): String = buildString { write(n, this) }

    private fun write(n: Node, out: StringBuilder) {
        fun str(k: String, v: String) {
            if (v.isNotEmpty()) out.append(",\"").append(k).append("\":").append(LogExportContract.jsonString(v.take(MAX_TEXT)))
        }
        fun list(k: String, v: List<String>) {
            if (v.isNotEmpty()) out.append(",\"").append(k).append("\":[").append(v.joinToString(",") { LogExportContract.jsonString(it) }).append(']')
        }
        out.append("{\"ref\":").append(LogExportContract.jsonString(n.ref)).append(",\"role\":").append(LogExportContract.jsonString(n.role))
        str("text", n.text); str("desc", n.desc); str("tag", n.tag); list("state", n.state)
        out.append(",\"bounds\":[").append(n.bounds.joinToString(",")).append(']')
        list("actions", n.actions)
        if (n.children.isNotEmpty()) {
            out.append(",\"children\":[")
            n.children.forEachIndexed { i, c -> if (i > 0) out.append(','); write(c, out) }
            out.append(']')
        }
        out.append('}')
    }

    /** The node a caller names: by [ref], else by every one of tag / text / desc / role given; [nth] picks among several. */
    data class Selector(val ref: String = "", val tag: String = "", val text: String = "", val desc: String = "", val role: String = "", val nth: Int? = null) {
        val empty: Boolean get() = ref.isEmpty() && tag.isEmpty() && text.isEmpty() && desc.isEmpty() && role.isEmpty()
    }

    sealed class Found {
        data class One(val node: Node) : Found()
        data class Refused(val why: String) : Found()
    }

    /** [action] narrows the matches to nodes that offer it, so a button's label and the button itself are not "ambiguous". */
    fun find(roots: List<Node>, s: Selector, action: String): Found {
        val all = flatten(roots)
        if (s.ref.isNotEmpty()) {
            val n = all.firstOrNull { it.ref == s.ref } ?: return Found.Refused("no node ${s.ref} on this screen: read ui_tree again")
            return if (action in n.actions) Found.One(n) else Found.Refused("node ${s.ref} (${n.role}) does not offer $action")
        }
        fun same(want: String, have: String) = want.isEmpty() || have.equals(want, ignoreCase = true)
        val named = all.filter { same(s.tag, it.tag) && same(s.text, it.text) && same(s.desc, it.desc) && same(s.role, it.role) }
        val hits = named.filter { action in it.actions }
        return when {
            s.nth != null -> hits.getOrNull(s.nth)?.let { Found.One(it) } ?: Found.Refused("nth=${s.nth}: ${hits.size} matching node(s) offer $action")
            hits.size == 1 -> Found.One(hits[0])
            hits.isEmpty() -> Found.Refused(if (named.isEmpty()) "no node matches" else "${named.size} node(s) match, none offers $action")
            else -> Found.Refused("${hits.size} nodes match (${hits.take(5).joinToString { it.ref }}): pass ref or nth")
        }
    }

    /** One requested action. [dx]/[dy] are fractions of the node's size, positive = right / down. */
    data class Command(val action: String, val selector: Selector, val value: String = "", val dx: Float = 0f, val dy: Float = 0f)

    /** The command in a call's arguments, or why they are refused. */
    fun command(a: Map<String, String>): Pair<Command?, String> {
        val action = a["action"].orEmpty()
        if (action !in ACTIONS) return null to "action must be one of ${ACTIONS.joinToString(", ")}"
        val sel = Selector(a["ref"].orEmpty(), a["tag"].orEmpty(), a["text"].orEmpty(), a["desc"].orEmpty(), a["role"].orEmpty(), a["nth"]?.toIntOrNull())
        var dx = 0f
        var dy = 0f
        if (action == SCROLL) when (a["direction"] ?: "down") {
            "down" -> dy = 0.8f
            "up" -> dy = -0.8f
            "right" -> dx = 0.8f
            "left" -> dx = -0.8f
            else -> return null to "direction must be up, down, left or right"
        }
        if (action == SET_TEXT && a["value"] == null) return null to "set_text needs value"
        // back needs no node; scroll without one takes the first scrollable node
        if (action != BACK && action != SCROLL && sel.empty) return null to "name a node: ref, or tag / text / desc / role"
        return Command(action, sel, a["value"].orEmpty(), dx, dy) to ""
    }

    data class Outcome(val ok: Boolean, val ref: String, val error: String = "")

    /** Resolve the node and hand it to [perform] (the Android side) or [back]. */
    fun dispatch(roots: List<Node>, c: Command, perform: (Node, Command) -> Boolean, back: () -> Boolean): Outcome {
        if (c.action == BACK) return if (back()) Outcome(true, "") else Outcome(false, "", "back was not handled")
        val node = if (c.action == SCROLL && c.selector.empty) {
            flatten(roots).firstOrNull { SCROLL in it.actions } ?: return Outcome(false, "", "nothing on this screen scrolls")
        } else when (val f = find(roots, c.selector, c.action)) {
            is Found.One -> f.node
            is Found.Refused -> return Outcome(false, "", f.why)
        }
        return if (perform(node, c)) Outcome(true, node.ref) else Outcome(false, node.ref, "the node did not accept ${c.action}")
    }
}
