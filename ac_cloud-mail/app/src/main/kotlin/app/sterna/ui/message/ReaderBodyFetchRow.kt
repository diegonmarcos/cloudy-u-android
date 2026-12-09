package app.sterna.ui.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.sterna.R

/**
 * #2064 step 8 (design B.7.4): the reader's two "not whole" states, drawn over the bottom of the page and never in place
 * of it. [notDownloaded]: the header is on the phone, the body is queued ("Not downloaded yet", the preview, Retry).
 * [cut]: the body was shortened to the link's cap ("Load full message"). Nothing at all when neither holds.
 */
@Composable
fun ReaderBodyFetchRow(
    notDownloaded: Boolean,
    preview: String?,
    cut: Boolean,
    loadingFull: Boolean,
    onRetry: () -> Unit,
    onLoadFull: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!notDownloaded && !cut) return
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 96.dp).testTag(READER_BODY_FETCH_ROW_TAG),
        tonalElevation = 3.dp,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (notDownloaded) {
                if (!preview.isNullOrBlank()) Text(preview, style = MaterialTheme.typography.bodyMedium, maxLines = 6)
                Text(stringResource(R.string.reader_body_not_downloaded), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.message_retry)) }
            } else {
                Text(stringResource(R.string.reader_body_cut), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onLoadFull, enabled = !loadingFull) { Text(stringResource(R.string.reader_load_full_message)) }
            }
        }
    }
}

const val READER_BODY_FETCH_ROW_TAG = "reader_body_fetch_row"
