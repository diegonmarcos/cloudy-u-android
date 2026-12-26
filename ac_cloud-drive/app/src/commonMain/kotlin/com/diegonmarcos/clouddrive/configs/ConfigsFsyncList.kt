package com.diegonmarcos.clouddrive.configs

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.diegonmarcos.clouddrive.sync.ConnectionLine
import com.diegonmarcos.clouddrive.sync.ConnectionRow
import com.diegonmarcos.clouddrive.ui.DriveMetrics
import com.diegonmarcos.clouddrive.ui.EmptyState
import com.diegonmarcos.clouddrive.ui.SectionHeader

/**
 * #2355 the drawing of Configs ▸ Fsync (ConfigsFsyncPage on the APK): the account line the host supplies, the header with the
 * count, the explanation and one [ConnectionRow] per declared server; no entry shows the empty state.
 */
@Composable
fun ConfigsFsyncList(
    header: String,
    body: String,
    emptyText: String,
    emptyIcon: ImageVector,
    rows: List<ConnectionLine>,
    modifier: Modifier = Modifier,
    account: @Composable () -> Unit,
) {
    LazyColumn(modifier.fillMaxSize()) {
        item { account() }
        item { SectionHeader(header, count = rows.size) }
        item { Text(body, Modifier.padding(horizontal = DriveMetrics.sectionInset), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (rows.isEmpty()) item { EmptyState(emptyIcon, emptyText, "") }
        items(rows, key = { "fsync-conn-" + it.name }) { c -> ConnectionRow(c) }
    }
}
