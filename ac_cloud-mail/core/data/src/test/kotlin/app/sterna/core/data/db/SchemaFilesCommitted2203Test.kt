package app.sterna.core.data.db

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2203 Room's exported schema of the HEAD version is COMMITTED, not left to a compile: a cache hit skips the export and the migration
 * ladder test then had no file to read. A version bump without its schema file in the same commit is red here, and each committed file
 * says the version its name says.
 */
class SchemaFilesCommitted2203Test {
    private val dir = File("schemas/app.sterna.core.data.db.SternaDatabase")

    @Test fun `the head version has its exported schema committed`() {
        val head = File(dir, "$SCHEMA_VERSION.json")
        assertTrue("schemas/.../$SCHEMA_VERSION.json is not committed: copy the schema Room exported for v$SCHEMA_VERSION (the CI artifact mail-room-schemas) in the commit that bumps SCHEMA_VERSION", head.isFile)
    }

    @Test fun `every committed schema file is the version its name says and none is newer than the head`() {
        val files = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        assertTrue(files.isNotEmpty())
        for (f in files) {
            val v = f.name.removeSuffix(".json").toInt()
            assertTrue("${f.name} is newer than SCHEMA_VERSION $SCHEMA_VERSION", v <= SCHEMA_VERSION)
            val inside = Json.parseToJsonElement(f.readText()).jsonObject["database"]!!.jsonObject["version"]!!.jsonPrimitive.content.toInt()
            assertEquals("${f.name} holds version $inside", v, inside)
        }
    }
}
