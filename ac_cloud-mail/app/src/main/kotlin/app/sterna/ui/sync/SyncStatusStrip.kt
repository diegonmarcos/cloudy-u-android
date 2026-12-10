package app.sterna.ui.sync

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import app.sterna.core.data.mail.SyncMonitorState
import app.sterna.ui.theme.MailMetrics

/** #2077 the compact strip at the top of the message list: offline state, last check, queue depth, progress. A tap opens the Sync page. */
@Composable
fun SyncStatusStrip(state: SyncMonitorState, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = MailMetrics.s16, vertical = MailMetrics.s2)) {
        Text(
            SyncFormat.strip(state, System.currentTimeMillis()),
            style = MaterialTheme.typography.labelSmall,
            color = if (state.online) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        state.current?.takeIf { it.totalBytes > 0 }?.let {
            LinearProgressIndicator(progress = { (it.doneBytes.toFloat() / it.totalBytes).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        }
    }
}
