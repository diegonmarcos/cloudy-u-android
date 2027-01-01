package com.diegonmarcos.superapp.updater.cache

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.diegonmarcos.superapp.updater.BuildConfig
import com.diegonmarcos.superapp.updater.apk.ApkIntegrity
import java.io.File
import java.security.MessageDigest

/**
 * #625 — THE APK CACHE. Where a downloaded APK lives, and the ONE rule that may
 * delete it.
 *
 * ## Why this file exists: the cache was `cacheDir`
 *
 * Every download in this module and in libs:appstore landed in
 * `context.cacheDir`. That directory is, by the platform's own contract,
 * RECLAIMABLE: Android deletes from it under storage pressure without asking
 * anyone, and Settings ▸ Storage ▸ Clear cache wipes it outright. A 267 MB
 * artifact therefore really did disappear between "downloaded" and "installed",
 * repeatedly — which is indistinguishable, from outside, from the store
 * deleting its own download on purpose, and is exactly how it was reported.
 *
 * There was no delete-on-failure bug to find. The deleting process was the
 * operating system, doing precisely what `cacheDir` means. So the fix is not a
 * guard on a call site; it is moving the bytes somewhere the OS will not
 * reclaim and making THIS object the only thing that removes them.
 *
 * [dir] is `noBackupFilesDir/<declared>`: app-private, persistent, and outside
 * the backup set (uploading a fleet of APKs to a cloud backup is not a thing
 * anyone asked for). The name, the size bound and the eviction policy are
 * declared in `build.json::release.apk_cache` and reach here through
 * BuildConfig — there is no constant in this file to disagree with them.
 *
 * ## Retention: what "properly installed" is allowed to mean
 *
 * The previous rule was "the PackageInstaller broadcast said STATUS_SUCCESS, so
 * delete". That is a statement about a message, not about the device. This one
 * asks the device, and it is careful about what it can actually prove:
 *
 * - PROVEN, by hashing the file on disk: it is byte-for-byte the artifact that
 *   was downloaded and identified ([Record.sha256], recorded at download time).
 * - PROVEN, by hashing the INSTALLED PACKAGE: [installedSha256] hashes the APK
 *   Android is actually running, reached through `ApplicationInfo.sourceDir`,
 *   and that digest must equal the cached artifact's. This is THE rule. An
 *   earlier revision of this file claimed "an app cannot read another package's
 *   base.apk without root, so nothing here can hash it" and settled for
 *   versionCode + signing certificate instead. That claim is wrong: `/data/app`
 *   denies LISTING but still permits traversal to a path the platform itself
 *   handed us, and `base.apk` is world-readable — which is how every APK
 *   extractor on the phone works unrooted. The heuristic it justified is also
 *   too weak to act on: a REBUILT same-version APK has a different digest and
 *   an identical versionCode and certificate, and #517/#518 are a whole history
 *   of versionCode confusion in this fleet.
 * - FALLBACK, named as one: when [installedSha256] cannot read those bytes (a
 *   split-APK install, a path that will not open), the old versionCode +
 *   certificate comparison decides, and the reason says out loud that the
 *   evidence is weaker.
 *
 * The digest is read from the DEVICE, never from [Record.sha256] on both sides
 * — comparing the cache against itself would pass unconditionally, which is the
 * hollow shape of this check and the one the guard mutates for.
 *
 * Everything short of that keeps the file. A declined dialog, a failure, a
 * missing record, a file that no longer hashes to what was downloaded: all of
 * them are [Retention.Kept], with the reason, because the cost of keeping bytes
 * is disk and the cost of dropping them is the whole download again. Note which
 * way the fallbacks fail: every "cannot tell" ends in a keep, so even if the
 * platform someday stops handing over those bytes, the cost is disk, not a
 * 267 MB download.
 */
object ApkCache {

    private const val TAG = "Updater/ApkCache"

    /** Sidecar suffix. One line per fact, so reading it cannot fail halfway
     *  into a half-parsed record the way a JSON blob can. */
    private const val RECORD_SUFFIX = ".record"

    /** The module's own segment under no_backup. Structural, not policy: the
     *  DECLARED name ([BuildConfig.APK_CACHE_DIR]) lives inside it, so
     *  updater_apk_paths.xml can export this parent generically and the
     *  declaration stays the only place the cache is named. */
    private const val OWNER_SEGMENT = "updater"

    /** The cache directory, created on demand.
     *
     *  NOT cacheDir. See the class header — cacheDir is the bug. */
    fun dir(ctx: Context): File =
        File(File(ctx.noBackupFilesDir, OWNER_SEGMENT), BuildConfig.APK_CACHE_DIR).apply { mkdirs() }

    /** A cache slot named [name]. Callers name artifacts; this owns WHERE. */
    fun file(ctx: Context, name: String): File = File(dir(ctx), name)

    /**
     * Is [f] a file THIS cache owns?
     *
     * The install-result receiver deletes by a path that arrived in a broadcast
     * extra, so it must never delete something merely because it was named.
     * This is the check that used to read `f.parentFile != context.cacheDir`,
     * moved here so it follows the directory instead of silently ceasing to
     * match it — a comparison left pointing at cacheDir would have made every
     * reap a no-op, and a reap that stops happening has no symptom at all
     * beyond a cache that grows forever.
     */
    fun isOurs(ctx: Context, f: File): Boolean = runCatching {
        f.isFile && f.canonicalFile.parentFile == dir(ctx).canonicalFile
    }.getOrDefault(false)

    // ── the download record ──────────────────────────────────────────────

    /** What was downloaded, written beside it the moment it verified. */
    class Record(val pkg: String, val versionCode: Long, val sha256: String, val cert: String?,
                 /** #2038 the file's length when it verified (a 5th record line; null in a record an older build wrote). */
                 val size: Long? = null)

    /**
     * Record [apk]'s identity and digest, and bring the cache back under its
     * declared bound. Returns the record, or null when the file will not parse
     * as an APK (in which case nothing is deleted — an unidentifiable file is
     * kept and reported, never silently dropped).
     *
     * Called from the two download chokepoints, so every artifact that reaches
     * an installer has a record and every retention decision below has
     * something to compare against.
     */
    fun keep(ctx: Context, apk: File): Record? {
        if (!isOurs(ctx, apk)) {
            Log.w(TAG, "not recording ${apk.absolutePath}: outside ${dir(ctx)}")
            return null
        }
        val id = ApkIntegrity.identify(ctx, apk)
        if (id == null) {
            Log.w(TAG, "no record for ${apk.name}: its manifest will not parse, so nothing " +
                "here can ever prove it was installed — it is kept, not reaped")
            return null
        }
        val rec = Record(id.pkg, id.versionCode, ApkIntegrity.sha256(apk), archiveCert(ctx, apk), apk.length())
        runCatching { writeRecord(apk, rec) }
            .onFailure { Log.w(TAG, "could not write the record for ${apk.name}: ${it.message}") }
        Log.i(TAG, "cached ${apk.name}: ${rec.pkg} versionCode ${rec.versionCode} " +
            "sha256 ${rec.sha256.take(12)}… (${apk.length()} B)")
        pruneStale(ctx, rec.pkg, rec.versionCode, except = apk, sameCodeToo = true)
        evict(ctx)
        return rec
    }

    /**
     * #774 Drop every cached build of [pkg] OLDER than [versionCode] — called
     * when a newer one is cached ([keep]) or installed (the receiver's success).
     * An older build of the same package can never be installed over a newer
     * one, so it is pure disk; the cache is keyed pkg + versionCode + sha256 and
     * this is the "stale" half of that key. Never touches [except], never a
     * file without a record (nothing can prove what it is).
     *
     * #789 [sameCodeToo]: a fresh download IS the published build, so another
     * build at the SAME versionCode (a constant-versionCode fork's previous
     * build) is just as stale. Only [keep] may say so — the receiver's success
     * path must not, or it would drop a same-code build not yet installed.
     */
    fun pruneStale(ctx: Context, pkg: String, versionCode: Long, except: File? = null,
                   sameCodeToo: Boolean = false): List<String> =
        entries(ctx).filter { e ->
            e.file != except && e.record != null && e.record.pkg == pkg &&
                (e.record.versionCode < versionCode || (sameCodeToo && e.record.versionCode == versionCode))
        }.mapNotNull { e ->
            drop(e.file)
            if (e.file.exists()) null else e.file.name.also {
                Log.i(TAG, "pruned stale $it: $pkg versionCode ${e.record?.versionCode} < $versionCode")
            }
        }

    /**
     * #789 Is [e] already behind the device — its bytes ARE what is installed,
     * or the device runs a strictly newer versionCode? The sha256 is THE
     * identity: the installed APK's own digest against the cached artifact's
     * (the record's, else the file's) — never the cache compared with itself.
     *
     * versionCode alone used to decide (`installed >= cached`), and the forks
     * (camera, vault, termux, dialer, matrix, notes, office, the rootfs lib)
     * keep a CONSTANT versionCode across builds: every new build read as landed
     * the moment it was cached, so it was never actionable, never installed,
     * and the Store looped "would download and install" for 24 rounds.
     *
     * Only when the installed bytes cannot be read (a split install) does the
     * versionCode decide — the weaker evidence, as [decide] says out loud.
     * Unknown is false: the cache is kept.
     */
    fun landed(ctx: Context, e: Entry, pkg: String): Boolean {
        val p = e.record?.pkg ?: pkg
        val code = installedInfo(ctx, p)?.let { versionCodeOf(it) } ?: return false
        e.record?.let { if (code > it.versionCode) return true }
        val installed = installedSha256(ctx, p)
            ?: return e.record?.let { code >= it.versionCode } ?: false
        val cached = e.record?.sha256 ?: runCatching { ApkIntegrity.sha256(e.file) }.getOrNull()
        return installed.equals(cached, ignoreCase = true)
    }

    // ── #774 the last stage outcome, per package ─────────────────────────

    /** Stage names a note can carry — the Store row's own vocabulary. */
    const val STAGE_DOWNLOAD = "download"
    const val STAGE_INSTALL = "install"

    /** Why the last Download or Install of [pkg] did not finish. Persisted, so
     *  a cancel from the system install sheet still reads as "cancelled" on the
     *  row after the process is gone — the receiver that learns it outlives
     *  nothing else. Never a URL or a token: callers pass their own sentence. */
    class Note(val stage: String, val message: String, val at: Long)

    private fun notes(ctx: Context) =
        ctx.getSharedPreferences("updater_apk_cache_notes", Context.MODE_PRIVATE)

    fun note(ctx: Context, pkg: String, stage: String, message: String) {
        if (pkg.isBlank()) return
        notes(ctx).edit().putString(pkg, "$stage\n${System.currentTimeMillis()}\n$message").apply()
    }

    fun noteOf(ctx: Context, pkg: String): Note? = runCatching {
        val parts = notes(ctx).getString(pkg, null)?.split('\n', limit = 3) ?: return null
        val at = parts[1].toLong()
        // A download failure written by an OLDER build of this app says nothing about this one: it stayed on the row for ever.
        if (parts[0] == STAGE_DOWNLOAD && at < ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime) return null
        Note(parts[0], parts[2], at)
    }.getOrNull()

    fun clearNote(ctx: Context, pkg: String) {
        if (pkg.isNotBlank()) notes(ctx).edit().remove(pkg).apply()
    }

    /** #906 What PackageInstaller last said about [pkg]'s session, as a sentence
     *  ("PENDING_USER_ACTION - ..."). Kept apart from [note]: a pending prompt is
     *  not a failure and must not hold the unattended pass off the app. Read by
     *  the Store row so a handover that goes quiet still names its last status. */
    fun installerStatus(ctx: Context, pkg: String, text: String) {
        if (pkg.isBlank()) return
        notes(ctx).edit().putString("status:$pkg", "${System.currentTimeMillis()}\n$text").apply()
    }

    fun installerStatusOf(ctx: Context, pkg: String): String? = runCatching {
        notes(ctx).getString("status:$pkg", null)?.substringAfter('\n')
    }.getOrNull()

    /**
     * #2149 P4 The terminal answer of PackageInstaller's last session for [pkg]: its STATUS_* code and Android's own message, with the time. Kept apart from
     * [installerStatus] (a sentence for a waiting row) and [note] (a failure sentence): this is the raw result Cloud Store REPORTS as the Install stage of a phone
     * host. A later success overwrites a failure, so the stored result is always the latest one.
     */
    fun installerResult(ctx: Context, pkg: String, status: Int, message: String) {
        if (pkg.isBlank()) return
        notes(ctx).edit().putString("result:$pkg", "${System.currentTimeMillis()}\n$status\n${message.replace('\n', ' ').take(300)}").apply()
    }

    /** (unix seconds, status, message) of the last installer result of [pkg], or null. */
    fun installerResultOf(ctx: Context, pkg: String): Triple<Long, Int, String>? = runCatching {
        val p = notes(ctx).getString("result:$pkg", null)?.split('\n', limit = 3) ?: return null
        Triple(p[0].toLong() / 1000, p[1].toInt(), p[2])
    }.getOrNull()

    fun clearInstallerStatus(ctx: Context, pkg: String) {
        if (pkg.isNotBlank()) notes(ctx).edit().remove("status:$pkg").apply()
    }

    /** The record written by [keep], or null when there is none. */
    fun record(apk: File): Record? = runCatching {
        val lines = recordFile(apk).readLines()
        if (lines.size < 3) return null
        Record(lines[0], lines[1].toLong(), lines[2], lines.getOrNull(3)?.ifBlank { null },
            lines.getOrNull(4)?.trim()?.toLongOrNull())
    }.getOrNull()

    /** The sidecar [keep] writes: one fact per line (pkg, versionCode, sha256, cert, size). */
    fun writeRecord(apk: File, rec: Record) {
        recordFile(apk).writeText(listOf(rec.pkg, rec.versionCode.toString(), rec.sha256, rec.cert ?: "",
            rec.size?.toString() ?: "").joinToString("\n"))
    }

    /** Drop [apk] and its record. For bytes already KNOWN BAD (a failed digest,
     *  a stale downgrade, the wrong package) — the callers that already deleted
     *  those, now also dropping the sidecar so it cannot outlive its file. */
    fun drop(apk: File) {
        apk.delete()
        recordFile(apk).delete()
        File(apk.parentFile, apk.name + ".part").delete()
    }

    private fun recordFile(apk: File) = File(apk.parentFile, apk.name + RECORD_SUFFIX)

    // ── retention ────────────────────────────────────────────────────────

    /** The outcome of a retention decision, with the reason either way. Never a
     *  bare Boolean: "it was not deleted" and "it was not deleted BECAUSE the
     *  install is not actually on the device" are different facts, and only one
     *  of them is worth telling somebody. */
    sealed class Retention(val reason: String) {
        class Reaped(val name: String, val freedBytes: Long, reason: String) : Retention(reason)
        class Kept(reason: String) : Retention(reason)
    }

    /**
     * The retention DECISION, taken without touching a byte. [Decision.proof]
     * non-null means the install is proven and the file is free to go; null
     * means keep, and [Decision.reason] says why either way.
     *
     * Separate from [reapIfInstalled] so the Store can tell the user what a
     * clear WOULD free before they tap it, using this exact rule rather than a
     * second, looser copy of it.
     */
    class Decision(val proof: String?, val reason: String)

    fun decide(ctx: Context, apk: File): Decision {
        fun keep(why: String) = Decision(null, why)
        if (!isOurs(ctx, apk))
            return keep("${apk.name} is not a file this cache owns — nothing touched")
        val rec = record(apk)
            ?: return keep("${apk.name} has no download record, so nothing can be " +
                "compared against what is installed — kept")
        val onDisk = runCatching { ApkIntegrity.sha256(apk) }.getOrNull()
        if (onDisk != rec.sha256)
            return keep("${apk.name} no longer hashes to the artifact that was " +
                "downloaded (${onDisk?.take(12) ?: "unreadable"}… vs ${rec.sha256.take(12)}…) — " +
                "kept, and NOT treated as installed")
        val installed = installedInfo(ctx, rec.pkg)
            ?: return keep("${rec.pkg} is not installed on this device, whatever the " +
                "installer reported — ${apk.name} kept for the retry")
        val code = versionCodeOf(installed)
        if (code != rec.versionCode)
            return keep("${rec.pkg} is installed at versionCode $code, not the cached " +
                "${rec.versionCode} — something else installed it, so ${apk.name} is kept")
        // THE RULE. Hash the APK the device is actually running and compare it to
        // the artifact that was downloaded. Read from the INSTALLED PACKAGE —
        // passing rec.sha256 in here would be the cache agreeing with itself.
        val installedSha = installedSha256(ctx, rec.pkg)
        if (installedSha != null) {
            if (installedSha != rec.sha256)
                return keep("${rec.pkg} at versionCode $code is installed from DIFFERENT bytes " +
                    "than the cached artifact (installed ${installedSha.take(12)}… vs cached " +
                    "${rec.sha256.take(12)}…) — ${apk.name} kept, because a matching versionCode " +
                    "is not a matching build")
            return Decision("the installed package's own APK hashes to ${rec.sha256.take(12)}…, " +
                "byte-for-byte the artifact that was downloaded",
                "${apk.name} is redundant: ${rec.pkg} versionCode $code is installed from exactly " +
                    "these bytes")
        }
        val installedCert = certOf(installed)
        if (rec.cert != null && installedCert != null && rec.cert != installedCert)
            return keep("${rec.pkg} at versionCode $code is signed by a DIFFERENT " +
                "certificate than the cached artifact — ${apk.name} kept, and this is worth " +
                "looking at")
        val weaker = "the installed APK's own bytes could not be read (split install, or the " +
            "path would not open), so this rests on " +
            (if (rec.cert != null && installedCert != null)
                "package, versionCode and signing certificate matching"
             else "package and versionCode matching only") +
            " — weaker evidence than a digest, said out loud"
        return Decision(weaker, "${apk.name} looks redundant on weaker evidence: $weaker")
    }

    /**
     * sha256 of the APK Android is ACTUALLY running for [pkg], or null when
     * those bytes cannot be read — which is a "cannot tell", never a match.
     *
     * `ApplicationInfo.sourceDir` is the platform's own path to the installed
     * `base.apk`. `/data/app` refuses to be LISTED but still allows traversal to
     * a name you were given, and `base.apk` is world-readable, so this needs no
     * root. A split install has no single file to compare against a single
     * downloaded APK, so it returns null rather than hashing the base alone.
     */
    fun installedSha256(ctx: Context, pkg: String): String? = runCatching {
        val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
        if (!ai.splitSourceDirs.isNullOrEmpty()) return null
        val f = File(ai.sourceDir ?: return null)
        if (!f.isFile || !f.canRead()) return null
        // #789 [landed] asks on every row repaint; an install rewrites the
        // path, mtime or size, so those key the memo and a stale digest
        // cannot survive a reinstall.
        val key = "${f.path}|${f.lastModified()}|${f.length()}"
        installedShaMemo[pkg]?.takeIf { it.first == key }?.second
            ?: ApkIntegrity.sha256(f).also { installedShaMemo[pkg] = key to it }
    }.getOrNull()

    private val installedShaMemo = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

    /**
     * Delete [apk] IF AND ONLY IF the cached artifact is provably the thing now
     * installed. See the class header for exactly what "provably" covers.
     *
     * Best-effort about deleting, strict about deciding: a failed delete costs
     * disk, a wrong decision costs the user a download.
     */
    fun reapIfInstalled(ctx: Context, apk: File): Retention {
        val d = decide(ctx, apk)
        val proof = d.proof ?: return Retention.Kept(d.reason)
        val rec = record(apk) ?: return Retention.Kept(d.reason)
        val size = apk.length()
        drop(apk)
        val gone = !apk.exists()
        val why = "${rec.pkg} versionCode ${rec.versionCode}: $proof, and ${apk.name} still " +
            "hashed to the bytes that were downloaded"
        Log.i(TAG, (if (gone) "reaped" else "could not delete") + " ${apk.name} " +
            "(${size / 1_000_000} MB) — $why")
        return if (gone) Retention.Reaped(apk.name, size, why)
        else Retention.Kept("${apk.name} could not be deleted (filesystem said no) — $why")
    }

    // ── listing, eviction, manual clear ──────────────────────────────────

    /** One cached artifact as the Store shows it. [record] null = unverified:
     *  a `.part`, or a file whose sidecar is gone. */
    class Entry(val file: File, val record: Record?, val bytes: Long, val modifiedAt: Long) {
        val partial: Boolean get() = file.name.endsWith(".part")
    }

    fun entry(f: File): Entry = Entry(f, record(f), f.length(), f.lastModified())

    fun entries(ctx: Context): List<Entry> =
        (dir(ctx).listFiles() ?: emptyArray())
            .filter { it.isFile && !it.name.endsWith(RECORD_SUFFIX) }
            .map { entry(it) }
            .sortedBy { it.file.name }

    fun totalBytes(ctx: Context): Long = entries(ctx).sumOf { it.bytes }

    /** What one eviction pass did. [unverified] is the part that must never be
     *  silent: files nobody could vouch for, deleted only because the bound
     *  left no choice. */
    class Eviction(val freedBytes: Long, val deleted: List<String>, val unverified: List<String>)

    // ── #812 the bound, from the device's REAL free storage ───────────────

    /** Bytes the cache volume really has free (StatFs). A seam so a test can
     *  stand in for a 40 GB-free phone or a full one. */
    @Volatile
    var freeBytes: (Context) -> Long = { c ->
        runCatching { android.os.StatFs(dir(c).path).availableBytes }.getOrElse { dir(c).usableSpace }
    }

    /** Has [e]'s package landed (its bytes are installed, or the device runs
     *  newer)? A seam over [landed] so the eviction rule is testable without
     *  a PackageManager. */
    @Volatile
    var isLanded: (Context, Entry) -> Boolean = { c, e -> e.record != null && landed(c, e, e.record.pkg) }

    /**
     * The cache bound, DERIVED: what the volume has free plus what the cache
     * already holds, minus the declared reserve, clamped to the declared
     * [min, max]. It used to be the fixed 1073 MB max_bytes alone — on a phone
     * with ~40 GB free the Store said "no room" and evicted its own pending
     * downloads (#812/#808).
     */
    fun boundOf(free: Long, cached: Long,
                min: Long = BuildConfig.APK_CACHE_MIN_BYTES,
                max: Long = BuildConfig.APK_CACHE_MAX_BYTES,
                reserve: Long = BuildConfig.APK_CACHE_RESERVE_BYTES): Long =
        (free + cached - reserve).coerceIn(min, maxOf(min, max))

    /** The live bound. A seam so a test can hold the cache to kilobytes. */
    @Volatile
    var boundFor: (Context) -> Long = { c -> boundOf(freeBytes(c), totalBytes(c)) }

    fun bound(ctx: Context): Long = boundFor(ctx)

    /** Bytes a download may still write: real free storage less the declared
     *  reserve, and never past the derived bound. */
    fun roomOf(free: Long, cached: Long, reserve: Long = BuildConfig.APK_CACHE_RESERVE_BYTES,
               bound: Long = boundOf(free, cached)): Long =
        minOf(free - reserve, bound - cached).coerceAtLeast(0)

    fun room(ctx: Context): Long { val f = freeBytes(ctx); val t = totalBytes(ctx); return roomOf(f, t) }

    /** The numbers behind a "no room", for the progress line and /api/store/auto. */
    fun roomText(ctx: Context): String {
        val f = freeBytes(ctx); val t = totalBytes(ctx)
        return "${mb(roomOf(f, t))} MB usable — ${mb(f)} MB free on the device, " +
            "${mb(BuildConfig.APK_CACHE_RESERVE_BYTES)} MB kept in reserve, cache ${mb(t)} of ${mb(boundOf(f, t))} MB"
    }

    private fun mb(b: Long) = b / 1_000_000

    /**
     * Bring the cache under its derived [bound], by the declared
     * [BuildConfig.APK_CACHE_EVICT] policy — taking ONLY what can never be
     * needed again:
     *
     *  - SUPERSEDED: its package also has a NEWER cached build;
     *  - LANDED: its bytes are installed (or the device runs newer).
     *
     * #812 NEVER a pending entry (downloaded, not yet installed) and never an
     * unverified one (a `.part` is what resume exists for): evicting those is
     * how the Store re-downloaded the same APKs in a loop while 77 updates
     * waited. A cache still over its bound after that stays over it, says so,
     * and the downloaders' [room] check is what stops new bytes coming in.
     */
    fun evict(ctx: Context): Eviction {
        val max = bound(ctx)
        var total = totalBytes(ctx)
        if (total <= max) return Eviction(0, emptyList(), emptyList())
        val all = entries(ctx)
        val newestByPkg = all.mapNotNull { it.record }
            .groupBy { it.pkg }.mapValues { (_, v) -> v.maxOf { it.versionCode } }
        fun superseded(e: Entry) =
            e.record != null && (newestByPkg[e.record.pkg] ?: 0L) > e.record.versionCode
        if (BuildConfig.APK_CACHE_EVICT != "superseded-then-oldest")
            Log.w(TAG, "unknown eviction policy '${BuildConfig.APK_CACHE_EVICT}' declared in " +
                "build.json::release.apk_cache — superseded, then landed oldest-first, and saying so")
        val order = all.filter { !it.partial && it.record != null }
            .map { it to if (superseded(it)) 0 else if (isLanded(ctx, it)) 1 else -1 }
            .filter { it.second >= 0 }
            .sortedWith(compareBy<Pair<Entry, Int>>({ it.second }, { it.first.modifiedAt }))
        val freed = ArrayList<String>()
        var bytes = 0L
        for ((e, rank) in order) {
            if (total <= max) break
            val why = if (rank == 0) "superseded by a newer cached build of ${e.record?.pkg}" else "already installed"
            val size = e.bytes
            drop(e.file)
            if (e.file.exists()) continue
            total -= size; bytes += size
            freed += e.file.name
            Log.w(TAG, "evicted ${e.file.name} (${size / 1_000_000} MB, $why) — the cache was " +
                "over its ${max / 1_000_000} MB bound")
        }
        if (total > max) Log.i(TAG, "cache ${total / 1_000_000} MB stays over its ${max / 1_000_000} MB " +
            "bound: the rest is pending install or a resumable partial, and is never evicted")
        return Eviction(bytes, freed, emptyList())
    }

    // ── #2038 the purge: what an installed or superseded APK may still cost ──

    /**
     * #2038 the purge plan, decided without touching a byte. The cache kept every
     * download "until the device proves it installed" and only evicted above a
     * bound derived from free storage (1 to 8 GiB), so on a phone with room the
     * APKs of every installed update stayed: about 1.5 GB of Cloud Me's Data
     * (no_backup/updater/apk-cache). The rule now, in this order:
     *
     *  1. a `.part` whose finished file is cached with a record: the leftover of
     *     a download that completed. Any other `.part` is resume state, kept;
     *  2. CORRUPT: the file's length differs from the length its record
     *     verified, or [unparseable] says it is an `.apk` nothing can identify;
     *  3. INSTALLED: [landed] (its bytes are installed, or the device runs a
     *     newer versionCode);
     *  4. SUPERSEDED: its package also has a NEWER cached build;
     *  5. at most ONE pending build per package: of several at the same
     *     versionCode the most recent stays;
     *  6. the declared [bound] (release.apk_cache, derived within min_bytes and
     *     max_bytes) is enforced: while the cache is over it, the oldest pending
     *     build goes, except the most recent download of all (a single APK larger
     *     than the bound is still installable).
     *
     * An entry with no record that is not an `.apk` (a sidecar digest) or is too
     * new to judge is kept. Returns each file to delete with the reason.
     */
    fun purgePlan(entries: List<Entry>, bound: Long, landed: (Entry) -> Boolean,
                  unparseable: (Entry) -> Boolean = { false }): List<Pair<Entry, String>> {
        val out = LinkedHashMap<File, Pair<Entry, String>>()
        fun take(e: Entry, why: String) { if (e.file !in out) out[e.file] = e to why }
        val recorded = entries.filter { !it.partial && it.record != null }.map { it.file.name }.toSet()
        for (e in entries.filter { it.partial })
            if (e.file.name.removeSuffix(".part") in recorded) take(e, "the leftover .part of a download that finished")
        for (e in entries.filter { !it.partial }) {
            val rec = e.record
            if (rec?.size != null && rec.size != e.bytes)
                take(e, "corrupt: ${e.bytes} B on disk, ${rec.size} B when it verified")
            else if (rec == null && unparseable(e)) take(e, "corrupt: an .apk with no record whose manifest will not parse")
        }
        val live = entries.filter { !it.partial && it.record != null && it.file !in out }
        for (e in live) if (landed(e)) take(e, "installed: ${e.record!!.pkg} versionCode ${e.record.versionCode} is on the device (or a newer one)")
        // superseded against EVERY cached build of the package, the installed ones included (an old pending build whose newer build is
        // cached and already installed can never be installed again)
        val newestCode = live.groupBy { it.record!!.pkg }.mapValues { (_, v) -> v.maxOf { it.record!!.versionCode } }
        for (e in live) if (e.file !in out && e.record!!.versionCode < (newestCode[e.record.pkg] ?: Long.MIN_VALUE))
            take(e, "superseded by the cached ${e.record.pkg} versionCode ${newestCode[e.record.pkg]}")
        for ((pkg, builds) in live.filter { it.file !in out }.groupBy { it.record!!.pkg }) {
            val newest = builds.maxWithOrNull(compareBy<Entry>({ it.record!!.versionCode }, { it.modifiedAt }))!!
            for (e in builds) if (e !== newest) take(e, "a second pending copy of $pkg versionCode ${e.record!!.versionCode}: the most recent stays")
        }
        var total = entries.filter { it.file !in out }.sumOf { it.bytes }
        if (total > bound) {
            val left = entries.filter { !it.partial && it.record != null && it.file !in out }
            val latest = left.maxByOrNull { it.modifiedAt }
            for (e in left.sortedBy { it.modifiedAt }) {
                if (total <= bound) break
                if (e === latest) continue
                take(e, "over the declared bound of ${bound / 1_000_000} MB: the oldest pending build goes first"); total -= e.bytes
            }
        }
        return out.values.toList()
    }

    /** What one [purge] did: each deleted file with its reason, the bytes freed, the bytes left. */
    class Purge(val deleted: List<Pair<String, String>>, val freedBytes: Long, val leftBytes: Long)

    /** The last [purge] of this process, for a status line (null = none ran yet). */
    @Volatile var lastPurge: Purge? = null

    /**
     * #2038 run [purgePlan] over the cache and delete what it names, with each
     * file's record; also drops a record whose APK is gone. Called on every app
     * start ([com.diegonmarcos.superapp.updater.Updater.start], off the main
     * thread) and safe to call at any time.
     */
    fun purge(ctx: Context, now: Long = System.currentTimeMillis()): Purge {
        val d = dir(ctx)
        (d.listFiles() ?: emptyArray()).filter { it.name.endsWith(RECORD_SUFFIX) && !File(d, it.name.removeSuffix(RECORD_SUFFIX)).exists() }
            .forEach { it.delete() }
        val plan = purgePlan(entries(ctx), bound(ctx), { e -> isLanded(ctx, e) }) { e ->
            e.file.name.endsWith(".apk") && now - e.modifiedAt > PURGE_GRACE_MS && ApkIntegrity.identify(ctx, e.file) == null
        }
        val done = ArrayList<Pair<String, String>>(); var freed = 0L
        for ((e, why) in plan) {
            drop(e.file)
            if (e.file.exists()) continue
            freed += e.bytes; done += e.file.name to why
            Log.i(TAG, "purged ${e.file.name} (${e.bytes / 1_000_000} MB): $why")
        }
        return Purge(done, freed, totalBytes(ctx)).also { lastPurge = it }
    }

    /** An unrecorded `.apk` younger than this may be a download being renamed into place: it is not judged. */
    const val PURGE_GRACE_MS = 60 * 60 * 1000L

    /**
     * What a manual clear would do, measured off the files that are there now
     * and decided by [decide] — the SAME rule the reap uses, so the button
     * cannot promise one thing and do another. [redundantBytes] is free to take;
     * [keptBytes] is the only copy of something whose install is not proven, and
     * the Store has to say so before it takes it.
     */
    class Plan(val redundant: List<Entry>, val kept: List<Entry>) {
        val redundantBytes: Long get() = redundant.sumOf { it.bytes }
        val keptBytes: Long get() = kept.sumOf { it.bytes }
    }

    fun plan(ctx: Context): Plan {
        val (redundant, kept) = entries(ctx).partition { decide(ctx, it.file).proof != null }
        return Plan(redundant, kept)
    }

    /**
     * The safe half of the manual clear: drop every cached APK whose install is
     * PROVEN, and leave the rest alone. This is what the button does first, so a
     * tap can never be the thing that loses a download — #625 must not come back
     * through the manual door.
     */
    fun clearRedundant(ctx: Context): Eviction {
        var bytes = 0L
        val names = ArrayList<String>()
        for (e in plan(ctx).redundant) {
            val size = e.bytes
            val r = reapIfInstalled(ctx, e.file)
            if (r is Retention.Reaped) { bytes += size; names += e.file.name }
            else Log.i(TAG, "left ${e.file.name} in place: ${r.reason}")
        }
        Log.i(TAG, "cleared the provably-installed half of the apk cache: " +
            "${names.size} file(s), ${bytes / 1_000_000} MB")
        return Eviction(bytes, names, emptyList())
    }

    /** The user's own "clear cache". Deletes everything, reports what went.
     *  Reachable only after [clearRedundant] has already taken the free bytes
     *  and the user has been told, in counts and megabytes, that what is left is
     *  the only copy. */
    fun clear(ctx: Context): Eviction {
        val all = entries(ctx)
        var bytes = 0L
        val names = ArrayList<String>()
        val unverified = ArrayList<String>()
        for (e in all) {
            val size = e.bytes
            drop(e.file)
            if (e.file.exists()) continue
            bytes += size; names += e.file.name
            if (e.record == null) unverified += e.file.name
        }
        Log.i(TAG, "cleared the apk cache on request: ${names.size} file(s), ${bytes / 1_000_000} MB")
        return Eviction(bytes, names, unverified)
    }

    // ── platform facts ───────────────────────────────────────────────────

    private fun installedInfo(ctx: Context, pkg: String): PackageInfo? = runCatching {
        ctx.packageManager.getPackageInfo(pkg, signingFlags())
    }.getOrNull() ?: runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.getOrNull()

    private fun versionCodeOf(pi: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode
        else @Suppress("DEPRECATION") pi.versionCode.toLong()

    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES

    /** sha256 of the first signing certificate, or null when this API level or
     *  this file will not give one up. Null is "cannot tell", and the caller
     *  says so rather than reading it as a match. */
    private fun certOf(pi: PackageInfo): String? = runCatching {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
            pi.signingInfo?.apkContentsSigners
        else @Suppress("DEPRECATION") pi.signatures
        sigs?.firstOrNull()?.toByteArray()?.let { hex(MessageDigest.getInstance("SHA-256").digest(it)) }
    }.getOrNull()

    private fun archiveCert(ctx: Context, apk: File): String? = runCatching {
        @Suppress("DEPRECATION")
        ctx.packageManager.getPackageArchiveInfo(apk.absolutePath, signingFlags())?.let { certOf(it) }
    }.getOrNull()

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
