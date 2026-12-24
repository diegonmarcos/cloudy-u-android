package com.diegonmarcos.superapp.screen

/**
 * #2300 Compose's semantics tree read by NAME (reflection), so libs:devtools links into every app, Compose or not, without depending on
 * Compose. The names are Compose's public API; consumer-rules.pro keeps them through R8. Takes plain objects, so the JVM tests drive it.
 */
internal object ComposeReader {
    private fun call(o: Any, name: String): Any? = runCatching { o.javaClass.getMethod(name).apply { isAccessible = true }.invoke(o) }.getOrNull()

    /** The root semantics node of an AndroidComposeView (it implements RootForTest), or null for every other view. */
    fun rootOf(view: Any): Any? = call(view, "getSemanticsOwner")?.let { call(it, "getRootSemanticsNode") }

    private fun props(node: Any): Map<String, Any?> {
        val config = call(node, "getConfig") as? Iterable<*> ?: return emptyMap()
        return config.mapNotNull { it as? Map.Entry<*, *> }.mapNotNull { e -> (e.key?.let { call(it, "getName") } as? String)?.let { it to e.value } }.toMap()
    }

    private fun joined(v: Any?): String = if (v is List<*>) v.joinToString(" ") { it.toString() } else v?.toString().orEmpty()

    /**
     * [dx]/[dy] turn window coordinates into screen coordinates; [secure] blanks every text of a FLAG_SECURE window.
     * [handles] gets ref -> semantics node, for the action.
     */
    fun read(node: Any, prefix: String, dx: Int, dy: Int, secure: Boolean, handles: MutableMap<String, Any>, budget: IntArray): UiTree.Node? {
        if (budget[0] <= 0) return null
        budget[0]--
        val p = props(node)
        if ("InvisibleToUser" in p || "HideFromAccessibility" in p) return null
        val ref = "$prefix:${call(node, "getId")}"
        handles[ref] = node
        val rect = call(node, "getBoundsInWindow")
        fun edge(n: String, off: Int) = ((rect?.let { call(it, n) } as? Float)?.toInt() ?: 0) + off
        val password = "Password" in p
        fun shown(s: String) = if (s.isNotEmpty() && (password || secure)) UiTree.REDACTED else s
        val state = buildList {
            if ("Disabled" in p) add("disabled")
            if (p["Selected"] == true) add("selected")
            p["ToggleableState"]?.let { add("toggle:${it.toString().lowercase()}") }
            if (p["Focused"] == true) add("focused")
            if (password) add("password")
            if ("Heading" in p) add("heading")
            if ("IsDialog" in p) add("dialog")
            if ("IsPopup" in p) add("popup")
            p["StateDescription"]?.let { add(it.toString()) }
        }
        val actions = buildList {
            if ("OnClick" in p) add(UiTree.CLICK)
            if ("OnLongClick" in p) add(UiTree.LONG_CLICK)
            if ("SetText" in p) add(UiTree.SET_TEXT)
            if ("ScrollBy" in p) add(UiTree.SCROLL)
            if ("Expand" in p) add(UiTree.EXPAND)
            if ("Collapse" in p) add(UiTree.COLLAPSE)
            if ("Dismiss" in p) add(UiTree.DISMISS)
        }
        val editable = p["EditableText"]?.toString().orEmpty()
        val role = p["Role"]?.toString() ?: when {
            "SetText" in p -> "TextField"
            "ScrollBy" in p -> "Scrollable"
            "Text" in p -> "Text"
            "ContentDescription" in p -> "Image"
            "OnClick" in p -> "Clickable"
            else -> "Node"
        }
        val kids = (call(node, "getChildren") as? List<*>).orEmpty()
            .mapNotNull { c -> c?.let { read(it, prefix, dx, dy, secure, handles, budget) } }
        return UiTree.Node(
            ref, role, shown(editable.ifEmpty { joined(p["Text"]) }), shown(joined(p["ContentDescription"])), p["TestTag"]?.toString().orEmpty(),
            state, listOf(edge("getLeft", dx), edge("getTop", dy), edge("getRight", dx), edge("getBottom", dy)), actions, kids,
        )
    }

    private val NAMES = mapOf(
        UiTree.CLICK to "OnClick", UiTree.LONG_CLICK to "OnLongClick", UiTree.SET_TEXT to "SetText", UiTree.SCROLL to "ScrollBy",
        UiTree.EXPAND to "Expand", UiTree.COLLAPSE to "Collapse", UiTree.DISMISS to "Dismiss",
    )

    /** Invoke the node's own semantics action, on the UI thread. [width]/[height] turn the command's fractions into pixels. */
    fun perform(node: Any, c: UiTree.Command, width: Int, height: Int): Boolean {
        val action = props(node)[NAMES[c.action]]?.let { call(it, "getAction") } ?: return false
        @Suppress("UNCHECKED_CAST")
        val result = when (c.action) {
            UiTree.SET_TEXT -> (action as? Function1<Any, Any?>)?.let { f -> annotated(node, c.value)?.let { f(it) } }
            UiTree.SCROLL -> (action as? Function2<Float, Float, Any?>)?.invoke(c.dx * width, c.dy * height)
            else -> (action as? Function0<Any?>)?.invoke()
        }
        return result == true
    }

    /** `AnnotatedString(value)`: a public constructor whose first parameter is the String and whose others are lists. */
    private fun annotated(node: Any, value: String): Any? = runCatching {
        val c = Class.forName("androidx.compose.ui.text.AnnotatedString", false, node.javaClass.classLoader).constructors
            .filter { k -> k.parameterTypes.firstOrNull() == String::class.java && k.parameterTypes.drop(1).all { it == List::class.java } }
            .minByOrNull { it.parameterTypes.size }!!
        c.newInstance(*(listOf<Any>(value) + List(c.parameterTypes.size - 1) { emptyList<Any>() }).toTypedArray())
    }.getOrNull()
}
