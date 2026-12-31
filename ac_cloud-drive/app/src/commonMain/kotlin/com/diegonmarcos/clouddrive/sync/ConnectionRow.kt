package com.diegonmarcos.clouddrive.sync

import com.diegonmarcos.clouddrive.Declarations
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import com.diegonmarcos.clouddrive.ui.DriveMetrics
import com.diegonmarcos.clouddrive.ui.DriveTags
import com.diegonmarcos.clouddrive.ui.Hairline
import com.diegonmarcos.clouddrive.ui.StatusLight
import com.diegonmarcos.clouddrive.ui.StatusLightRow

/** What one connection row prints. */
data class ConnectionLine(val name: String, val kind: String, val endpoint: String, val status: String, val reason: String, val notes: String)

/** The fields of a declared connection the row prints (#2355: the row is commonMain). */
fun Declarations.ConnectionDecl.line() = ConnectionLine(name, kind, endpoint, status, reason, notes)

/**
 * #604 ONE declared connection as a row. Extracted so Volumes ▸ Cloud-Machines draws the
 * host-level connections in the SAME language as Configs ▸ Mounts draws the container ones.
 */
@Composable
fun ConnectionRow(c: ConnectionLine) {
    Row(Modifier.fillMaxWidth().testTag(DriveTags.SYNC_CONNECTION_ROW).padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.pad), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(c.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${c.kind} · ${c.endpoint}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val note = if (c.status == "unreachable") c.reason.ifBlank { c.notes } else c.notes
            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        // The declared status is the fleet's word about the fleet, not a look from this phone: honest grey.
        StatusLightRow(if (c.status == "ok") StatusLight.State.UNVERIFIABLE else StatusLight.State.OFF, c.name)
    }
    Hairline(Modifier.padding(horizontal = DriveMetrics.gutter))
}
