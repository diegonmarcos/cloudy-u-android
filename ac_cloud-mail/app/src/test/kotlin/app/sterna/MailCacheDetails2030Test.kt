package app.sterna

import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #2030 Cloud Mail's Cache & Data: the offline mail section measures the mail store's files and the offline attachments, and
 * build.json declares the mail stores (the declaration parses into the shape libs:ui-nav-bars bakes).
 */
class MailCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun the_mail_store_files_and_the_offline_attachments_are_each_a_line() {
        val store = tmp.newFolder("mail-core"); val att = tmp.newFolder("offline-attachments")
        File(store, "mail.db").writeBytes(ByteArray(900)); File(store, "mail.db-wal").writeBytes(ByteArray(100))
        File(att, "acc1/m1").mkdirs(); File(att, "acc1/m1/a.pdf").writeBytes(ByteArray(300))
        val r = MailCacheDetails.offline(store, att)
        assertEquals(listOf("mail store · mail.db", "offline attachments", "mail store · mail.db-wal"), r.children.map { it.name })
        assertEquals(1300L, r.bytes)
        // no attachments: no attachments line
        assertTrue(MailCacheDetails.offline(store, File(att, "absent")).children.none { it.name == "offline attachments" })
    }

    @Test fun build_json_declares_the_mail_store_and_offline_attachments_with_every_field() {
        val bj = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "build.json") }
            .first { it.isFile && it.readText().contains("\"background_network\"") }
        val stores = JSONObject(bj.readText()).getJSONObject("background_network").getJSONArray("stores")
        val decls = FleetConfigs.parse(JSONObject().put("cache_stores", stores).toString()).cacheStores
        val ids = decls.map { it.id }
        for (id in listOf("mail-core", "offline-attachments", "app-database", "outbox", "local-drafts")) assertTrue("$id is not declared", id in ids)
        assertEquals(stores.length(), decls.size)
        assertTrue(decls.all { it.what.isNotBlank() && it.refetchCost.isNotBlank() && it.invalidation.isNotBlank() })
        assertEquals("files/mail-core", decls.first { it.id == "mail-core" }.path)
    }
}
