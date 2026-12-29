package com.diegonmarcos.superapp.fleetxray.tests

import android.content.ComponentName
import android.content.Context
import android.content.pm.ComponentInfo
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import com.diegonmarcos.superapp.fleetxray.perf.XrayBenchmarks
import java.io.File

/**
 * The tests every app has with no code of its own, each checking what THIS app declares and holds (manifest components, providers,
 * databases, preferences, fleet declaration) plus one test per benchmark it declares. An app adds its own with [XrayTests.register].
 */
public object XraySelfTests {
    public fun all(): List<XrayTest> = base + XrayTests.declared() + XrayBenchmarks.declared().map { b ->
        XrayTest("bench." + b.op, b.title, b.maxMs) { ctx -> b.run(ctx)?.let { throw XraySkip(it) } }
    } + PageWalk.test   // #2300 last: it moves through the app

    private val base: List<XrayTest> = listOf(
        XrayTest("fleet.declaration", "Fleet declaration is loaded") { _ ->
            val d = FleetConfigs.current
            if (d.name.isBlank() || d.version.isBlank()) "name or version is blank" else null
        },
        XrayTest("app.launch", "Launcher activity resolves") { ctx ->
            val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: throw XraySkip("this app has no launcher activity")
            if (i.resolveActivity(ctx.packageManager) == null) "the launch intent resolves to nothing" else null
        },
        XrayTest("manifest.classes", "Every declared component class is in the APK") { ctx -> missingClasses(ctx) },
        XrayTest("manifest.providers", "Every enabled provider of this app answers") { ctx -> deadProviders(ctx) },
        XrayTest("storage.files", "Files directory round-trip") { ctx -> roundTrip(ctx.filesDir) },
        XrayTest("storage.cache", "Cache directory round-trip") { ctx -> roundTrip(ctx.cacheDir) },
        XrayTest("storage.space", "At least 100 MB free") { ctx ->
            val free = ctx.filesDir.usableSpace
            if (free < 100L * 1024 * 1024) "only ${free / (1024 * 1024)} MB free" else null
        },
        XrayTest("data.prefs", "Every preferences file parses") { ctx -> badPrefs(File(ctx.applicationInfo.dataDir, "shared_prefs")) },
        XrayTest("data.sqlite", "Every SQLite database passes its integrity check", 60_000L) { ctx -> badDatabases(ctx) },
    )

    @Suppress("DEPRECATION")
    private fun components(ctx: Context): List<ComponentInfo> {
        val p = ctx.packageManager.getPackageInfo(ctx.packageName,
            PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS)
        return p.activities.orEmpty().toList<ComponentInfo>() + p.services.orEmpty() + p.receivers.orEmpty() + p.providers.orEmpty()
    }

    private fun missingClasses(ctx: Context): String? {
        val missing = components(ctx).map { (it as? android.content.pm.ActivityInfo)?.targetActivity ?: it.name }.distinct()
            .filter { runCatching { Class.forName(it, false, ctx.classLoader) }.isFailure }
        return if (missing.isEmpty()) null else "missing: " + missing.joinToString(", ")
    }

    private fun deadProviders(ctx: Context): String? {
        val dead = components(ctx).filterIsInstance<android.content.pm.ProviderInfo>().filter {
            it.processName == ctx.applicationInfo.processName &&
                ctx.packageManager.getComponentEnabledSetting(ComponentName(it.packageName, it.name)) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }.mapNotNull { it.authority?.substringBefore(';') }.filter { a ->
            val c = runCatching { ctx.contentResolver.acquireUnstableContentProviderClient(a) }.getOrNull()
            c?.close()
            c == null
        }
        return if (dead.isEmpty()) null else "no answer: " + dead.joinToString(", ")
    }

    internal fun roundTrip(dir: File): String? {
        val f = File.createTempFile("xray-test", ".tmp", dir)
        return try {
            f.writeText("xray")
            if (f.readText() == "xray") null else "read back differs"
        } finally {
            f.delete()
        }
    }

    internal fun badPrefs(dir: File): String? {
        val files = dir.listFiles { f -> f.name.endsWith(".xml") }.orEmpty()
        if (files.isEmpty()) throw XraySkip("no preferences file yet")
        val bad = files.filter { f ->
            runCatching { javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f) }.isFailure
        }
        return if (bad.isEmpty()) null else "unreadable: " + bad.joinToString(", ") { it.name }
    }

    private fun badDatabases(ctx: Context): String? {
        // an encrypted database does not start with the SQLite header and cannot be checked from here
        val dbs = ctx.databaseList().map { ctx.getDatabasePath(it) }.filter { f ->
            f.isFile && f.length() >= 16 && f.inputStream().use { s -> ByteArray(15).also { s.read(it) }.toString(Charsets.US_ASCII) == "SQLite format 3" }
        }
        if (dbs.isEmpty()) throw XraySkip("no plain SQLite database")
        val bad = dbs.mapNotNull { f ->
            runCatching {
                SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY, { }).use { db ->
                    db.rawQuery("PRAGMA quick_check", null).use { c -> if (c.moveToFirst() && c.getString(0) == "ok") null else f.name + " is corrupt" }
                }
            }.getOrElse { f.name + ": " + it.javaClass.simpleName }
        }
        return if (bad.isEmpty()) null else bad.joinToString(", ")
    }
}
