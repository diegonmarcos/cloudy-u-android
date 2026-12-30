package com.diegonmarcos.clouddrive.runtime

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import com.diegonmarcos.clouddrive.ui.DriveMetrics
import com.diegonmarcos.clouddrive.ui.Hairline
import com.diegonmarcos.clouddrive.ui.SectionHeader

/** The sentences of a list that has no rows to draw; the host reads them from res/values. */
data class ListedWords(val loading: String, val signedOut: String, val failed: String)

/** A runtime list: its state as a sentence, or its rows. [note] stands under the header (what of the APK's page is not here). */
@Composable
fun <T> RuntimeListPage(title: String, state: Listed<T>, words: ListedWords, note: String, modifier: Modifier = Modifier, row: @Composable (T) -> Unit) {
    val rows = (state as? Listed.Rows<T>)?.rows.orEmpty()
    LazyColumn(modifier.fillMaxSize()) {
        item {
            SectionHeader(title, count = (state as? Listed.Rows<T>)?.rows?.size)
            val says = when (state) {
                Listed.Loading -> words.loading
                Listed.SignedOut -> words.signedOut
                is Listed.Failed -> "${words.failed}: ${state.why}"
                is Listed.Rows -> ""
            }
            if (says.isNotBlank()) Text(says, Modifier.padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.pad), style = MaterialTheme.typography.bodyMedium)
            if (note.isNotBlank()) Text(note, Modifier.padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.pad), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(rows) { row(it) }
    }
}

/** A title over dense detail lines. */
@Composable
fun TextRow(text: RowText) {
    Column(Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.pad)) {
        Text(text.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        text.lines.forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    Hairline(Modifier.padding(horizontal = DriveMetrics.gutter))
}
