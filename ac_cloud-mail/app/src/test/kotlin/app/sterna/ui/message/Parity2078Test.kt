package app.sterna.ui.message

import app.sterna.ui.ParityBaseline2078
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2078 parity: the instant-open work removed nothing. Every function and string the reader, list and Sync screens declared before it, every
 * Sync page section, every property of the state classes, every op of the core's query door and every string key of every locale is still
 * there. The baseline is [ParityBaseline2078], generated from f336e5600d before the first change of the ticket.
 */
class Parity2078Test {
    private val root: File by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/kotlin/app/sterna").isDirectory }
    }

    private fun text(rel: String) = File(root, rel).readText()
    private fun funs(t: String) = Regex("""\bfun\s+(?:<[^>]+>\s+)?(?:[A-Za-z0-9_.]+\.)?([A-Za-z0-9_]+)\(""").findAll(t).map { it.groupValues[1] }.toSet()
    private fun strings(t: String) = Regex("""R\.string\.([a-z0-9_]+)""").findAll(t).map { it.groupValues[1] }.toSet()
    private fun sections(t: String) = Regex("""Section\("([^"]+)"\)""").findAll(t).map { it.groupValues[1].replace(Regex("""\s*\(\$.*$"""), "") }.toSet()
    private fun missing(baseline: List<String>, current: Set<String>) = baseline.filter { it.isNotBlank() && it !in current }

    private val ui = "app/src/main/kotlin/app/sterna/ui/"
    private val data = "core/data/src/main/kotlin/app/sterna/core/data/mail/"

    private val screens = mapOf(
        ui + "message/MessageScreen.kt" to (ParityBaseline2078.MESSAGE_SCREEN_FUNS to ParityBaseline2078.MESSAGE_SCREEN_STRINGS),
        ui + "message/MessageViewModel.kt" to (ParityBaseline2078.MESSAGE_VM_FUNS to ParityBaseline2078.MESSAGE_VM_STRINGS),
        ui + "inbox/InboxScreen.kt" to (ParityBaseline2078.INBOX_SCREEN_FUNS to ParityBaseline2078.INBOX_SCREEN_STRINGS),
        ui + "inbox/InboxViewModel.kt" to (ParityBaseline2078.INBOX_VM_FUNS to ParityBaseline2078.INBOX_VM_STRINGS),
        ui + "sync/SyncScreen.kt" to (ParityBaseline2078.SYNC_SCREEN_FUNS to ParityBaseline2078.SYNC_SCREEN_STRINGS),
        ui + "sync/SyncViewModel.kt" to (ParityBaseline2078.SYNC_VM_FUNS to ParityBaseline2078.SYNC_VM_STRINGS),
        ui + "message/LabelSheet.kt" to (ParityBaseline2078.LABEL_SHEET_FUNS to ParityBaseline2078.LABEL_SHEET_STRINGS),
        ui + "message/MenuSections.kt" to (ParityBaseline2078.MENU_SECTIONS_FUNS to ParityBaseline2078.MENU_SECTIONS_STRINGS),
    )

    @Test fun `every screen and ViewModel keeps every function and string it had`() {
        for ((path, base) in screens) {
            val t = text(path)
            assertEquals("$path functions", emptyList<String>(), missing(base.first, funs(t)))
            assertEquals("$path strings", emptyList<String>(), missing(base.second, strings(t)))
        }
    }

    @Test fun `the Sync page keeps every section and gains the two of #2078`() {
        val s = sections(text(ui + "sync/SyncScreen.kt"))
        assertEquals(emptyList<String>(), missing(ParityBaseline2078.SYNC_SECTIONS, s))
        assertTrue(s.any { it.startsWith("Open timing") } && "Projection (last tick)" in s)
    }

    private fun props(path: String, cls: String): Set<String> {
        val t = text(path)
        val start = Regex("""(?:data class|sealed interface|class|interface)\s+$cls\b""").find(t)!!
        var depth = 0
        var started = false
        var i = start.range.last + 1
        while (i < t.length) {
            val c = t[i]
            if (c == '(' || c == '{') { depth++; started = true }
            else if (c == ')' || c == '}') {
                depth--
                if (started && depth == 0) {
                    if (c == ')' && Regex("""^\s*(?::[^{\n]*)?\{""").containsMatchIn(t.substring(i + 1, minOf(t.length, i + 80)))) { i++; continue }
                    break
                }
            }
            i++
        }
        return Regex("""\b(?:val|var)\s+(\w+)\s*[:=]""").findAll(t.substring(start.range.last + 1, i)).map { it.groupValues[1] }.toSet()
    }

    @Test fun `the state classes keep every property`() {
        val specs = listOf(
            Triple(data + "SyncMonitor.kt", "SyncMonitorState", ParityBaseline2078.SYNC_MONITOR_STATE_PROPS),
            Triple(data + "LocalStoreStatus.kt", "LocalDbStatus", ParityBaseline2078.LOCAL_DB_STATUS_PROPS),
            Triple(data + "LocalStoreStatus.kt", "DbFileStatus", ParityBaseline2078.DB_FILE_STATUS_PROPS),
            Triple(data + "LocalStoreStatus.kt", "QueueItemView", ParityBaseline2078.QUEUE_ITEM_VIEW_PROPS),
            Triple(data + "LocalReaderStore.kt", "ReaderSnapshot", ParityBaseline2078.READER_SNAPSHOT_PROPS),
            Triple(ui + "message/MessageViewModel.kt", "MessageState", ParityBaseline2078.MESSAGE_STATE_PROPS),
        )
        for ((path, cls, base) in specs) assertEquals("$cls", emptyList<String>(), missing(base, props(path, cls)))
    }

    @Test fun `the core's query door keeps every op`() {
        val rs = File(root, "../ab_cloud-libs-shared/libs/mail-core-rs/src/jni_api.rs").readText()
        val ops = Regex("""^\s*"(\w+)"\s*=>""", RegexOption.MULTILINE).findAll(rs).map { it.groupValues[1] }.toSet()
        assertEquals(emptyList<String>(), missing(ParityBaseline2078.CORE_OPS, ops))
    }

    @Test fun `every locale keeps every string key`() {
        val dirs = File(root, "app/src/main/res").listFiles { f -> f.name == "values" || (f.name.startsWith("values-") && File(f, "strings.xml").isFile) }!!
        assertTrue(dirs.size >= 9)
        val plainStrings = Regex("""<string\s+name="([^"]+)"""").findAll(File(root, "app/src/main/res/values/strings.xml").readText()).map { it.groupValues[1] }.toSet()
        for (d in dirs) {
            val keys = Regex("""<(?:string|plurals|string-array)\s+name="([^"]+)"""").findAll(File(d, "strings.xml").readText()).map { it.groupValues[1] }.toSet()
            // Plurals and arrays live in the default values only; every `<string>` key is in every locale.
            val own = if (d.name == "values") ParityBaseline2078.STRING_KEYS else ParityBaseline2078.STRING_KEYS.filter { it in plainStrings }
            assertEquals("${d.name} keys", emptyList<String>(), missing(own, keys))
        }
    }

    @Test fun `mutation - a deleted Sync page row, function, property or op is caught`() {
        val sync = text(ui + "sync/SyncScreen.kt")
        assertTrue("Errors" in missing(ParityBaseline2078.SYNC_SECTIONS, sections(sync.replace("""Section("Errors (""", """Section("Faults ("""))))
        val vm = text(ui + "message/MessageViewModel.kt").replace("fun refreshMailboxIds(", "fun refreshMailboxIdsX(")
        assertTrue("refreshMailboxIds" in missing(ParityBaseline2078.MESSAGE_VM_FUNS, funs(vm)))
        assertTrue("checks" in missing(ParityBaseline2078.SYNC_MONITOR_STATE_PROPS, props(data + "SyncMonitor.kt", "SyncMonitorState") - "checks"))
        assertTrue("reader" in missing(ParityBaseline2078.CORE_OPS, setOf("list")))
    }

    @Test fun `the baseline is real and not empty`() {
        assertTrue(ParityBaseline2078.MESSAGE_SCREEN_FUNS.size > 100 && ParityBaseline2078.MESSAGE_VM_FUNS.size > 50)
        assertTrue(ParityBaseline2078.STRING_KEYS.size > 1400 && ParityBaseline2078.CORE_OPS.size >= 14)
        assertTrue(ParityBaseline2078.SYNC_SECTIONS.size >= 4 && ParityBaseline2078.SYNC_MONITOR_STATE_PROPS.size >= 13)
    }
}
