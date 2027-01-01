package com.diegonmarcos.cloudmediacenter.store

import com.diegonmarcos.cloudmediacenter.pages.PageJson
import com.diegonmarcos.cloudmediacenter.sync.SourceChoice
import com.diegonmarcos.cloudmediacenter.sync.SyncLibrary
import com.diegonmarcos.cloudmediacenter.sync.SyncSchedule
import com.diegonmarcos.fleet.platform.AppPlatform
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

const val SECRETS = "cloud_media_secrets"

/** What the app keeps: files under web/ (the names the web app used) and the tokens in the platform's secret store. */
class AppStore(private val platform: AppPlatform) {
    private val choicesSerializer = MapSerializer(String.serializer(), SourceChoice.serializer())

    suspend fun text(key: String): String = platform.files.readText("$WEB_DIR/$key").orEmpty()

    suspend fun setText(key: String, value: String) = platform.files.writeText("$WEB_DIR/$key", value)

    private suspend fun <T> read(key: String, s: KSerializer<T>, fallback: T): T =
        runCatching { PageJson.decodeFromString(s, text(key)) }.getOrDefault(fallback)

    private suspend fun <T> write(key: String, s: KSerializer<T>, value: T) = setText(key, PageJson.encodeToString(s, value))

    suspend fun choices(): Map<String, SourceChoice> = read("cmc_sources_cfg_v1", choicesSerializer, emptyMap())

    suspend fun saveChoices(value: Map<String, SourceChoice>) = write("cmc_sources_cfg_v1", choicesSerializer, value)

    suspend fun library(): SyncLibrary = read("cmc_library_v1", SyncLibrary.serializer(), SyncLibrary())

    suspend fun saveLibrary(value: SyncLibrary) = write("cmc_library_v1", SyncLibrary.serializer(), value)

    suspend fun schedule(): SyncSchedule = read("cmc_sync_v1", SyncSchedule.serializer(), SyncSchedule())

    suspend fun saveSchedule(value: SyncSchedule) = write("cmc_sync_v1", SyncSchedule.serializer(), value)

    suspend fun cfg(tab: String): TabCfg = read("cmc_cfg_$tab", TabCfg.serializer(), TabCfg()).normal()

    suspend fun saveCfg(tab: String, value: TabCfg) = write("cmc_cfg_$tab", TabCfg.serializer(), value.normal())

    fun secret(name: String): String = platform.secure(SECRETS).getString(name).orEmpty()

    fun saveSecret(name: String, value: String) = platform.secure(SECRETS).putString(name, value)

    fun forgetSecret(name: String) = platform.secure(SECRETS).remove(name)
}
