package app.cloudnotes.pro.configs

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #2030 Cloud Notes' Cache & Data workspaces section: one line per workspace database, its -wal / -shm counted with it. Each check
 * is shown to fail on a mutant: a stray file counted, a database split from its WAL.
 */
class NotesCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun each_workspace_database_is_one_line() {
        val root = tmp.newFolder("workspaces")
        val p = File(root, "workspace/local").apply { mkdirs() }
        File(p, "abc.db").writeBytes(ByteArray(1000)); File(p, "abc.db-wal").writeBytes(ByteArray(200)); File(p, "abc.db-shm").writeBytes(ByteArray(30))
        File(p, "xyz.db").writeBytes(ByteArray(500))
        File(p, "notes.txt").writeBytes(ByteArray(9000))                     // not a workspace database
        File(root, "userspace/cloud").mkdirs(); File(root, "userspace/cloud/u1.db").writeBytes(ByteArray(40))
        val r = NotesCacheDetails.workspaces(root)
        assertEquals(listOf("workspace · local · abc", "workspace · local · xyz", "userspace · cloud · u1"), r.children.map { it.name })
        assertEquals(1770L, r.bytes)                                          // mutant: notes.txt counted adds 9000
        assertEquals(3L, r.children.first().files)                            // mutant: db and its WAL / SHM split into lines
        assertEquals(0L, NotesCacheDetails.workspaces(File(root, "absent")).bytes)
    }
}
