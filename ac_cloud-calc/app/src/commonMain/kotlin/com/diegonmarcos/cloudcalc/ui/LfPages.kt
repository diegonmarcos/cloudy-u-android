package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.measure.LfCommands
import com.diegonmarcos.cloudcalc.measure.LfLibrary
import com.diegonmarcos.cloudcalc.measure.LfReader
import com.diegonmarcos.cloudcalc.measure.LfTag
import com.diegonmarcos.cloudcalc.measure.LfType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// #1407 Measure > LF-RFID-Tags, drawn by both targets. The reader link is the host's; reading, writing, cloning and emulating need one.

/** The reader link and the saved tags. */
interface LfHost {
    /** The connected reader, null without one. */
    val reader: LfReader?
    var lastTag: LfTag?
    val log: List<String>
    val library: List<LfTag>

    /** Status, the readers that can be connected, connect and disconnect. */
    @Composable fun ReaderCard()
    fun send(cmd: String)

    /** Append [tags] to the library and keep it. */
    fun add(tags: List<LfTag>)
    fun removeAt(index: Int)

    /** Hand an export of the library to the user. */
    fun share(body: String, mime: String)

    /** The action that reads a file the user picks; [onText] gets its text or why it could not be read. */
    @Composable fun rememberImport(onText: (Result<String>) -> Unit): () -> Unit
}

/** The tags of an imported file: the library's JSON, else its CSV. */
internal fun importedTags(text: String): List<LfTag> = if (text.trimStart().startsWith("[")) LfLibrary.fromJson(text) else LfLibrary.fromCsv(text)

@Composable
fun LfRfidPage(mode: Declarations.Mode, host: LfHost) {
    Column(Modifier.fillMaxSize().padding(CalcMetrics.gutter).probed("lfrfid_page").verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("125/134 kHz tags need an external reader: the phone's NFC radio only speaks 13.56 MHz.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        host.ReaderCard()
        when (Json.parseToJsonElement(mode.spec).jsonObject["tab"]?.jsonPrimitive?.content) {
            "edit" -> LfEditor(host)
            "library" -> LfLibraryPane(host)
            else -> LfRead(host)
        }
    }
}

@Composable
private fun TagView(t: LfTag) {
    Text("${t.type.label}  ${t.id}", style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
    t.fields.forEach { (k, v) -> Text("$k: $v", fontSize = 13.sp) }
    t.blocks.forEachIndexed { i, b -> Text("Block $i  $b", fontFamily = FontFamily.Monospace, fontSize = 13.sp) }
}

@Composable
private fun LfRead(host: LfHost) {
    val r = host.reader
    if (r == LfReader.PROXMARK3) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(onClick = { host.send(LfCommands.search(r)) }) { Text("Search") }
        OutlinedButton(onClick = { host.send(LfCommands.EM_READER) }) { Text("EM") }
        OutlinedButton(onClick = { host.send(LfCommands.HID_READER) }) { Text("HID") }
        OutlinedButton(onClick = { host.send(LfCommands.FDX_READER) }) { Text("FDX") }
        OutlinedButton(onClick = { host.send(LfCommands.T55XX_DETECT); host.send(LfCommands.T55XX_DUMP) }) { Text("T5577") }
    }
    if (r == LfReader.FLIPPER) Button(onClick = { host.send(LfCommands.search(r)) }) { Text("Read") }
    if (r == LfReader.EM_SERIAL) Text("Hold an EM4100 tag on the reader.", fontSize = 12.sp)
    host.lastTag?.let { t ->
        TagView(t)
        Button(onClick = { host.add(listOf(t.copy(name = "Tag ${host.library.size + 1}"))) }) { Text("Save to library") }
    }
    host.log.takeLast(12).forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 10.sp) }
}

@Composable
private fun LfEditor(host: LfHost) {
    val r = host.reader
    val blocks = remember { mutableStateListOf(*(host.lastTag?.blocks?.takeIf { it.isNotEmpty() } ?: listOf("00148040", "00000000", "00000000")).toTypedArray()) }
    var pwd by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var error by remember { mutableStateOf("") }
    fun ask(what: String, build: () -> List<String>) = runCatching { confirm = what to build() }.onFailure { error = it.message ?: "invalid" }
    if (r?.canWrite != true) Text("Writing needs a Proxmark3 (T5577) or a Flipper Zero; RDM6300-style readers are read-only.", fontSize = 12.sp)
    Text("T5577 blocks", style = MaterialTheme.typography.titleSmall)
    blocks.forEachIndexed { i, b ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(b, { blocks[i] = it.uppercase().take(8) }, Modifier.weight(1f), label = { Text("Block $i") }, singleLine = true)
            TextButton(onClick = { ask("Write block $i", build = { listOf(LfCommands.t55xxWrite(i, blocks[i], pwd.ifEmpty { null })) }) }, enabled = r == LfReader.PROXMARK3) { Text("Write") }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (blocks.size < 8) OutlinedButton(onClick = { blocks.add("00000000") }) { Text("Add block") }
        OutlinedTextField(pwd, { pwd = it.uppercase().take(8) }, Modifier.weight(1f), label = { Text("Password (optional)") }, singleLine = true)
    }
    host.lastTag?.takeIf { it.type != LfType.T5577 }?.let { t ->
        Text("Last read: ${t.type.label} ${t.id}", fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (r != null && r.canWrite) Button(onClick = { ask("Clone ${t.type.label} ${t.id} to a T5577", build = { listOf(LfCommands.clone(r, t)) }) }) { Text("Clone") }
            if (r == LfReader.FLIPPER) OutlinedButton(onClick = { ask("Emulate ${t.id}", build = { listOf(LfCommands.emulate(t)) }) }) { Text("Emulate") }
        }
    }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
    confirm?.let { (what, cmds) ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("$what?") },
            text = { Text("This overwrites the tag on the reader. Sends:\n" + cmds.joinToString("\n"), fontFamily = FontFamily.Monospace) },
            confirmButton = { TextButton(onClick = { cmds.forEach(host::send); confirm = null; error = "" }) { Text("Write") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
}

@Composable
private fun LfLibraryPane(host: LfHost) {
    var msg by remember { mutableStateOf("") }
    val import = host.rememberImport { read ->
        runCatching {
            val tags = importedTags(read.getOrThrow())
            host.add(tags); msg = "Imported ${tags.size} tags"
        }.onFailure { msg = "Import failed: ${it.message}" }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { host.share(LfLibrary.toJson(host.library.toList()), "application/json") }) { Text("Export JSON") }
        OutlinedButton(onClick = { host.share(LfLibrary.toCsv(host.library.toList()), "text/csv") }) { Text("Export CSV") }
        OutlinedButton(onClick = import) { Text("Import") }
    }
    if (msg.isNotEmpty()) Text(msg, fontSize = 12.sp)
    if (host.library.isEmpty()) Text("No saved tags yet. Read a tag and tap Save to library.", fontSize = 12.sp)
    host.library.toList().forEachIndexed { i, t ->
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(t.name, style = MaterialTheme.typography.titleSmall)
            TagView(t)
            Row {
                TextButton(onClick = { host.lastTag = t }) { Text("Load") }
                TextButton(onClick = { host.removeAt(i) }) { Text("Delete") }
            }
        }
    }
}
