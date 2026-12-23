package com.diegonmarcos.fleet.platform

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState

/**
 * #2216 G1 which declared page the router drew. The app's ONE router marks the container of the page it resolved with the build.json::ui page id
 * ([fleetPage]); the runtime parity job opens AppRoot at every declared leaf page on both targets and requires this mark with that id. A property of
 * its own (not a test tag), so it sits on a node that already carries the app's test tag.
 */
val FleetPageKey = SemanticsPropertyKey<String>("FleetPage")

/** Marks the node that holds the page [id] the router resolved (guard G1 reads it on both targets). */
fun Modifier.fleetPage(id: String): Modifier = semantics { this[FleetPageKey] = id }

/**
 * #2216 G3 THE ONE semantics dumper, compiled into both parity runs (Robolectric on the Android side, Compose Multiplatform ui-test in the browser): the
 * same function reads the same tree on both, so the two dumps are comparable line for line. A line per node that carries something a user perceives
 * or a test drives (test tag, page mark, role, text, editable text, content description, state description, heading, selected, toggle state,
 * disabled), in tree order, indented by the number of such ancestors. Nodes without any of those (layout wrappers, which differ by platform) are
 * transparent. Bounds are left out on purpose: Android and the browser rasterise text differently, so positions are G4's (the image compare), not G3's.
 */
object ParitySemantics {
    const val FORMAT = "fleet-parity-semantics/1"

    fun dump(root: SemanticsNode): String {
        val out = StringBuilder(FORMAT).append('\n')
        walk(root, 0, out)
        return out.toString()
    }

    /** The page id of the [FleetPageKey] marks in [root], in tree order (G1: exactly one, equal to the page the run asked for). */
    fun pages(root: SemanticsNode): List<String> {
        val found = mutableListOf<String>()
        fun visit(n: SemanticsNode) {
            n.config.getOrNull(FleetPageKey)?.let { found += it }
            n.children.forEach { visit(it) }
        }
        visit(root)
        return found
    }

    private fun walk(node: SemanticsNode, depth: Int, out: StringBuilder) {
        val line = line(node)
        val next = if (line != null) {
            repeat(depth) { out.append("  ") }
            out.append(line).append('\n')
            depth + 1
        } else depth
        node.children.forEach { walk(it, next, out) }
    }

    private fun line(node: SemanticsNode): String? {
        val c = node.config
        val parts = mutableListOf<String>()
        c.getOrNull(FleetPageKey)?.let { parts += "page=" + esc(it) }
        c.getOrNull(SemanticsProperties.TestTag)?.let { parts += "tag=" + esc(it) }
        c.getOrNull(SemanticsProperties.Role)?.let { parts += "role=" + roleName(it) }
        c.getOrNull(SemanticsProperties.Heading)?.let { parts += "heading" }
        c.getOrNull(SemanticsProperties.Text)?.takeIf { it.isNotEmpty() }?.let { t -> parts += "text=" + t.joinToString(" | ") { esc(it.text) } }
        c.getOrNull(SemanticsProperties.EditableText)?.let { parts += "edit=" + esc(it.text) }
        c.getOrNull(SemanticsProperties.ContentDescription)?.takeIf { it.isNotEmpty() }?.let { d -> parts += "desc=" + d.joinToString(" | ") { esc(it) } }
        c.getOrNull(SemanticsProperties.StateDescription)?.let { parts += "state=" + esc(it) }
        c.getOrNull(SemanticsProperties.Selected)?.let { parts += if (it) "selected" else "unselected" }
        c.getOrNull(SemanticsProperties.ToggleableState)?.let { parts += "toggle=" + toggleName(it) }
        c.getOrNull(SemanticsProperties.Disabled)?.let { parts += "disabled" }
        return if (parts.isEmpty()) null else parts.joinToString(" ")
    }

    private fun roleName(r: Role): String = when (r) {
        Role.Button -> "button"
        Role.Checkbox -> "checkbox"
        Role.Switch -> "switch"
        Role.RadioButton -> "radio"
        Role.Tab -> "tab"
        Role.Image -> "image"
        Role.DropdownList -> "dropdown"
        else -> r.toString().lowercase()
    }

    private fun toggleName(s: ToggleableState): String = when (s) {
        ToggleableState.On -> "on"
        ToggleableState.Off -> "off"
        ToggleableState.Indeterminate -> "indeterminate"
    }

    /** One line per node: newlines and backslashes are escaped, so a multi-line text cannot fake a node. */
    private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")
}
