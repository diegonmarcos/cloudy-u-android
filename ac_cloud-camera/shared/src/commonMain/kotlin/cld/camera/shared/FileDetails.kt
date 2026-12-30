package cld.camera.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The names of the facts about a capture, in the words of the platform. */
class FileDetailLabels(
    val name: String, val path: String, val size: String, val resolution: String, val duration: String,
    val created: String, val modified: String, val notFound: String,
)

/** What is known about one capture; a fact the platform cannot tell is null. */
data class FileDetails(
    val name: String, val path: String, val bytes: Long?, val resolution: String?, val video: Boolean, val durationText: String?,
    val created: String?, val modified: String?,
)

/** Megabytes to two decimals. */
fun megabytes(bytes: Long): String {
    val hundredths = (bytes + 5_000) / 10_000
    return "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')} MB"
}

/** The rows of the File Details dialog in their order: a duration only for a video, what is unknown says so. */
fun fileDetailRows(d: FileDetails, labels: FileDetailLabels, size: (Long) -> String = ::megabytes): List<Pair<String, String>> = buildList {
    fun row(label: String, value: String?) = add(label to (value ?: labels.notFound))
    row(labels.name, d.name)
    row(labels.path, d.path)
    row(labels.size, d.bytes?.let(size))
    row(labels.resolution, d.resolution)
    if (d.video) row(labels.duration, d.durationText)
    row(labels.created, d.created)
    row(labels.modified, d.modified)
}

/** The facts of a capture, each under its name, selectable. */
@Composable
fun FileDetailsCard(rows: List<Pair<String, String>>, ink: Color, modifier: Modifier = Modifier) {
    SelectionContainer {
        Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp).testTag("file_details")) {
            rows.forEachIndexed { i, (label, value) ->
                Text(label, color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = if (i == 0) 0.dp else 10.dp))
                Text(value, color = ink, fontSize = 14.sp, modifier = Modifier.testTag("file_detail_$i"))
            }
        }
    }
}
