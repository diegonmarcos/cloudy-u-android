package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette

/**
 * #2496 where one source of a page stands: the route that answered ([via]: mesh | public, "" = not said), when the data shown was read ([atMs], 0 = none),
 * and, when the last read failed, the whole error text ([details]) with its short [reason].
 */
data class SourceStatus(val label: String, val via: String, val atMs: Long, val reason: String, val details: String, val pending: Boolean = false) {
    val failed get() = details.isNotEmpty()

    fun line(nowS: Long): String {
        val age = when {
            atMs > 0 -> "data " + StoresBoard.agoMs(nowS * 1000, atMs) + if (failed && via.isNotBlank()) " via $via" else ""
            failed && via.isNotBlank() -> via
            else -> "no data"
        }
        return listOf(label, when {
            pending -> "reading..."
            failed -> "not reached: $reason"
            else -> "reached" + if (via.isBlank()) "" else " via $via"
        }, age).joinToString(" \u00B7 ")
    }

    companion object {
        /** The short reason of a failure chain ("NETWORK ... mesh ... | public: NO_TOKEN ..."): what failed on each route, one phrase each. */
        fun reason(error: String): String {
            val mesh = "mesh" in error && "NETWORK" in error
            val public = when {
                "NO_TOKEN" in error -> "public route: no fleet bearer on this phone"
                "UNAUTHORIZED" in error -> "public route refused the bearer"
                "FORBIDDEN" in error -> "public route forbidden"
                else -> ""
            }
            return listOf(if (mesh) "mesh unreachable" else "", public).filter { it.isNotEmpty() }.joinToString("; ")
                .ifEmpty { error.lineSequence().first().take(90) }
        }

        fun of(labels: List<Pair<String, String>>, reads: Map<String, StoresBoard.Read>): List<SourceStatus> = labels.map { (label, key) ->
            val r = reads[key]
            val error = r?.error.orEmpty()
            SourceStatus(label, r?.source.orEmpty(), if (r?.body != null) r.at else 0L, if (error.isEmpty()) "" else reason(error), error, pending = r == null)
        }
    }
}

/** One compact line per source; "details" opens the full error text of the ones that failed. */
@Composable
fun SourceLines(sources: List<SourceStatus>, nowS: Long) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH)) {
        sources.forEach { s ->
            var open by remember(s.label) { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth()) {
                Text(s.line(nowS), color = if (s.failed) p.warn else p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag(DeploysTags.source(s.label)))
                if (s.failed) Text(if (open) "hide" else "details", color = p.accent, fontSize = KitStoreRow.caption,
                    modifier = Modifier.clickable { open = !open }.padding(start = KitStoreRow.gap).testTag(DeploysTags.sourceDetails(s.label)))
            }
            if (s.failed && open) SelectionContainer {
                Text(s.details, color = p.warn, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(DeploysTags.sourceError(s.label)))
            }
        }
    }
}
