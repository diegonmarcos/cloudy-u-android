package com.diegonmarcos.clouddrive

import android.content.Context
import com.diegonmarcos.cloudlib.gitrepos.StalePackCleaner
import com.diegonmarcos.cloudlib.rclone.unison.UnisonConfig
import java.util.concurrent.ConcurrentHashMap

actual object DriveBuild {
    actual val CONNECTIONS_B64: String get() = BuildConfig.CONNECTIONS_B64
    actual val GIT_REPOS_B64: String get() = BuildConfig.GIT_REPOS_B64
    actual val MIRROR_JOBS_B64: String get() = BuildConfig.MIRROR_JOBS_B64
    actual val RCLONE_JOBS_B64: String get() = BuildConfig.RCLONE_JOBS_B64
    actual val RCLONE_REMOTES_B64: String get() = BuildConfig.RCLONE_REMOTES_B64
    actual val REPOS_SOT_B64: String get() = BuildConfig.REPOS_SOT_B64
    actual val SYNC_RULES_B64: String get() = BuildConfig.SYNC_RULES_B64
    actual val UI_APPS_B64: String get() = BuildConfig.UI_APPS_B64
    actual val UI_BOTTOM_NAV: String get() = BuildConfig.UI_BOTTOM_NAV
    actual val UI_CONSTELLATION_B64: String get() = BuildConfig.UI_CONSTELLATION_B64
    actual val UI_DEFAULT_SECTION: String get() = BuildConfig.UI_DEFAULT_SECTION
    actual val UI_GIT_SHEET_JSON: String get() = BuildConfig.UI_GIT_SHEET_JSON
    actual val UI_ICON_DEFAULT: String get() = BuildConfig.UI_ICON_DEFAULT
    actual val UI_SECTIONS_B64: String get() = BuildConfig.UI_SECTIONS_B64
    actual val UI_TOP_BAR_B64: String get() = BuildConfig.UI_TOP_BAR_B64
    actual val UI_VOLUMES_B64: String get() = BuildConfig.UI_VOLUMES_B64
    actual val UI_WEBSERVER_B64: String get() = BuildConfig.UI_WEBSERVER_B64
    actual val UNISON_B64: String get() = BuildConfig.UNISON_B64

    /**
     * Set once per process by [DeclInit] (a ContentProvider, so it runs before any Activity, Service or Worker): the application context the served declarations
     * are read with. Null only in a plain JVM test, where the `clouddrive.seed.dir` system property names the seed folder instead.
     */
    @Volatile var appContext: Context? = null
    private val declCache = ConcurrentHashMap<String, String>()

    /**
     * #1562 the SERVED dataset of Cloud Store (app/com.diegonmarcos.clouddrive/decl-*, last-known-good behind it) when it exists and is valid, else the
     * bundled cold-start SEED (assets/seed/, a byte copy of the served file that DeclSeedTest pins to build.json). A served update is applied at the
     * next start, so a screen never changes shape under the user.
     */
    actual fun decl(dataset: String, valid: (String) -> Unit): String = declCache.getOrPut(dataset) {
        val ctx = appContext
        val parse = { t: String -> valid(t); t }
        if (ctx != null) com.diegonmarcos.superapp.fleetdata.ServedDecl.get(ctx, dataset, "seed/$dataset.json", own = true, parse = parse).value.orEmpty()
        else System.getProperty("clouddrive.seed.dir")?.let { dir -> runCatching { java.io.File(dir, "$dataset.json").readText() }.getOrNull() }.orEmpty()
    }

    actual val stalePackDefaults: List<String> get() = StalePackCleaner.DEFAULT_PATTERNS

    actual fun safeStalePackPattern(pattern: String): Boolean = StalePackCleaner.safePattern(pattern)
}

/**
 * #1084 the Unison folder pairs (data/drive-sync-rules.json `unison`), parsed and validated by libs:rclone; a pair that breaks a rule is a sentence in
 * `problems`, never a half-valid run.
 */
val Declarations.unison: UnisonConfig.Declared get() = unisonDeclared

private val unisonDeclared: UnisonConfig.Declared by lazy {
    runCatching {
        val root = runCatching { android.os.Environment.getExternalStorageDirectory().absolutePath }.getOrNull() ?: UnisonConfig.DEFAULT_STORAGE_ROOT
        UnisonConfig.parse(Declarations.decode(DriveBuild.UNISON_B64), root)
    }.getOrElse { UnisonConfig.Declared(emptyList(), listOf("the unison declaration is not valid JSON: ${it.message}")) }
}
