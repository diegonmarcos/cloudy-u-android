package com.diegonmarcos.cloudme.health

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.MeColors

/** #2471 one node of the page tree; the caller builds it from the declared sections. */
data class PageNode(val id: String, val label: String, val children: List<PageNode> = emptyList())

/** The path from this node down to [id], or empty when it is not in the tree. */
fun PageNode.pathTo(id: String): List<PageNode> {
    if (this.id == id) return listOf(this)
    for (child in children) child.pathTo(id).let { if (it.isNotEmpty()) return listOf(this) + it }
    return emptyList()
}

/**
 * The top menu of a page tree: closed, a breadcrumb down to [current]; open, every level of [root], each
 * branch expandable, [current] highlighted. A leaf tap calls [onPick] and closes the menu.
 */
@Composable
fun HealthMenu(root: PageNode, current: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    val path = root.pathTo(current)
    Column(modifier.fillMaxWidth().background(MeColors.surface)) {
        Text(
            "☰  " + path.joinToString(" › ") { it.label }, color = MeColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.fillMaxWidth().clickable { open = !open }.testTag("me:health:menu").padding(horizontal = 16.dp, vertical = 12.dp),
        )
        if (open) Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            val collapsed = remember { mutableStateOf(setOf<String>()) }
            MenuNode(root, 0, current, collapsed.value, { id -> collapsed.value = if (id in collapsed.value) collapsed.value - id else collapsed.value + id }) {
                open = false
                onPick(it)
            }
        }
    }
}

@Composable
private fun MenuNode(n: PageNode, depth: Int, current: String, collapsed: Set<String>, toggle: (String) -> Unit, pick: (String) -> Unit) {
    val branch = n.children.isNotEmpty()
    val shown = branch && n.id !in collapsed
    Text(
        (if (!branch) "" else if (shown) "▾ " else "▸ ") + n.label,
        color = if (n.id == current) MeColors.onPrimary else MeColors.text, fontSize = 13.sp,
        fontWeight = if (branch) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.fillMaxWidth().padding(start = (12 + depth * 16).dp, end = 12.dp).clip(RoundedCornerShape(8.dp))
            .background(if (n.id == current) MeColors.primary else Color.Transparent)
            .clickable { if (branch) toggle(n.id) else pick(n.id) }
            .testTag("me:health:menu:${n.id}").padding(horizontal = 8.dp, vertical = 8.dp),
    )
    if (shown) n.children.forEach { MenuNode(it, depth + 1, current, collapsed, toggle, pick) }
}
