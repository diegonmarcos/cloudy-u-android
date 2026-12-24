package com.diegonmarcos.superapp.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2300 tree serialisation, action dispatch, gating and the by-name Compose reader. */
class ScreenTest {

    private val button = UiTree.Node("w0:2", "Button", text = "Save", tag = "save", bounds = listOf(1, 2, 3, 4), actions = listOf(UiTree.CLICK))
    private val label = UiTree.Node("w0:3", "Text", text = "Save")
    private val list = UiTree.Node("w0:4", "Scrollable", actions = listOf(UiTree.SCROLL))
    private val root = UiTree.Node("w0", "FrameLayout", children = listOf(button, label, list))

    @Test fun treeSerialisesEveryFieldAndEscapes() {
        val n = UiTree.Node("w0:1", "TextField", text = "a\"b\n", desc = "name", tag = "t", state = listOf("focused"),
            bounds = listOf(0, 1, 2, 3), actions = listOf("set_text"), children = listOf(UiTree.Node("w0:5", "Node")))
        assertEquals(
            "{\"ref\":\"w0:1\",\"role\":\"TextField\",\"text\":\"a\\\"b\\n\",\"desc\":\"name\",\"tag\":\"t\",\"state\":[\"focused\"]," +
                "\"bounds\":[0,1,2,3],\"actions\":[\"set_text\"],\"children\":[{\"ref\":\"w0:5\",\"role\":\"Node\",\"bounds\":[0,0,0,0]}]}",
            UiTree.toJson(n))
        assertFalse(UiTree.toJson(UiTree.Node("r", "Text", text = "x".repeat(1000))).contains("x".repeat(UiTree.MAX_TEXT + 1)))
    }

    private fun run(args: Map<String, String>, accept: Boolean = true): Pair<UiTree.Outcome, List<String>> {
        val (c, why) = UiTree.command(args)
        val done = ArrayList<String>()
        if (c == null) return UiTree.Outcome(false, "", why) to done
        val o = UiTree.dispatch(listOf(root), c, { n, k -> done.add("${k.action} ${n.ref} ${k.dy}"); accept }, { done.add("back"); true })
        return o to done
    }

    @Test fun actionsReachTheNodeThatOffersThem() {
        // the label shares the button's text: only the button offers click, so the text is not ambiguous
        assertEquals(listOf("click w0:2 0.0"), run(mapOf("action" to "click", "text" to "save")).second)
        assertEquals(listOf("click w0:2 0.0"), run(mapOf("action" to "click", "tag" to "save")).second)
        assertEquals(listOf("scroll w0:4 0.8"), run(mapOf("action" to "scroll")).second)
        assertEquals(listOf("scroll w0:4 -0.8"), run(mapOf("action" to "scroll", "direction" to "up", "ref" to "w0:4")).second)
        assertEquals(listOf("back"), run(mapOf("action" to "back")).second)
    }

    @Test fun actionsAreRefusedWithAReason() {
        assertTrue(run(mapOf("action" to "click", "ref" to "w0:3")).first.error.contains("does not offer"))
        assertTrue(run(mapOf("action" to "click", "ref" to "w9")).first.error.contains("no node"))
        assertTrue(run(mapOf("action" to "click")).first.error.contains("name a node"))
        assertTrue(run(mapOf("action" to "set_text", "tag" to "save")).first.error.contains("value"))
        assertTrue(run(mapOf("action" to "reboot")).first.error.contains("must be one of"))
        assertFalse(run(mapOf("action" to "click", "tag" to "save"), accept = false).first.ok)
        val twice = listOf(button, button.copy(ref = "w0:9"))
        val s = UiTree.Selector(tag = "save")
        assertTrue((UiTree.find(twice, s, "click") as UiTree.Found.Refused).why.contains("2 nodes"))
        assertEquals("w0:9", (UiTree.find(twice, s.copy(nth = 1), "click") as UiTree.Found.One).node.ref)
    }

    @Test fun onlyFleetCallersAndOnlyWhileServed() {
        assertNull(ScreenGate.refusal(true, true, ScreenGate.SCREENSHOT))
        assertTrue(ScreenGate.refusal(false, true, ScreenGate.UI_TREE)!!.contains("CONSTELLATION_DATA"))
        assertTrue(ScreenGate.refusal(true, false, ScreenGate.UI_TREE)!!.contains("switched off"))
        assertTrue(ScreenGate.refusal(true, true, "shell")!!.contains("unknown method"))
        assertTrue(ScreenGate.notOnScreen("com.x").contains("not on screen"))
        assertEquals("at=7 caller=fleet@10.0.0.2x op=action:set_text ok=true size=3",
            ScreenGate.auditLine(7, "fleet@10.0.0.2\nx", "action:set_text", true, 3))
    }

    // ── Compose's names, as fakes ──
    class Key(val name: String)
    class Action(val action: Any)
    class Rect { fun getLeft() = 1f; fun getTop() = 2f; fun getRight() = 3f; fun getBottom() = 4f }
    class Node(val id: Int, private val props: Map<String, Any?>, val children: List<Node> = emptyList()) {
        val config: Iterable<Map.Entry<Key, Any?>> get() = props.mapKeys { Key(it.key) }.entries
        val boundsInWindow = Rect()
    }

    @Test fun composeSemanticsBecomeNodesAndActionsInvoke() {
        var clicked = 0
        val onClick: () -> Boolean = { clicked++; true }
        val field = Node(2, mapOf("EditableText" to "hunter2", "Password" to Unit, "SetText" to Action({ _: Any -> true })))
        val tree = Node(1, mapOf("Role" to "Tab", "Text" to listOf("Home"), "TestTag" to "tab_home", "Selected" to true,
            "OnClick" to Action(onClick)), listOf(field, Node(3, mapOf("InvisibleToUser" to Unit))))
        val handles = HashMap<String, Any>()
        val n = ComposeReader.read(tree, "w0/c", 10, 20, false, handles, intArrayOf(100))!!
        assertEquals("w0/c:1", n.ref)
        assertEquals(listOf("Tab", "Home", "tab_home"), listOf(n.role, n.text, n.tag))
        assertEquals(listOf(11, 22, 13, 24), n.bounds)
        assertEquals(listOf("selected"), n.state)
        assertEquals(1, n.children.size)
        assertEquals(UiTree.REDACTED, n.children[0].text)
        assertEquals("TextField", n.children[0].role)
        val (c, _) = UiTree.command(mapOf("action" to "click", "tag" to "tab_home"))
        assertTrue(UiTree.dispatch(listOf(n), c!!, { node, k -> ComposeReader.perform(handles.getValue(node.ref), k, 2, 2) }, { false }).ok)
        assertEquals(1, clicked)
        assertEquals(UiTree.REDACTED, ComposeReader.read(tree, "w0/c", 0, 0, true, HashMap(), intArrayOf(100))!!.text)
    }
}
