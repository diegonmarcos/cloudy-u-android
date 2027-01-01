package com.diegonmarcos.cloudmediacenter

import com.diegonmarcos.cloudmediacenter.store.legacyFiles
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2526 what the web app stored survives the update, except the tokens. */
class LegacyStoreTest {
    @Test
    fun everyStoredKeyBecomesAFileAndNoSecretDoes() {
        val dump = """{"cmc_ui":"{\"theme\":\"dark\"}","cmc_apify.backend":"selfhosted","cmc_library_v1":"{}",""" +
            """"cmc_cfg_music":"{}","cmc_sources_v1":"{}","cmc_user_sources_v1":"[]","cmc_sources_cfg_v1":"{}","cmc_sync_v1":"{}",""" +
            """"cmc_music_library":"{\"version\":1}","cmc_secret_apify.token":"aaa.bbb","other":"x"}"""
        val files = legacyFiles(dump)
        assertEquals(
            listOf(
                "web/cmc_ui", "web/cmc_apify.backend", "web/cmc_library_v1", "web/cmc_cfg_music", "web/cmc_sources_v1",
                "web/cmc_user_sources_v1", "web/cmc_sources_cfg_v1", "web/cmc_sync_v1", "music-library.json",
            ),
            files.keys.toList(),
        )
        assertEquals("""{"theme":"dark"}""", files["web/cmc_ui"])
        assertEquals(emptyMap<String, String>(), legacyFiles("not json"))
    }
}
