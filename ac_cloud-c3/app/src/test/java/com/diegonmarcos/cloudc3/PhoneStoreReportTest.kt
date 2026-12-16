package com.diegonmarcos.cloudc3

import com.diegonmarcos.superapp.updater.report.PhoneStoreReport as R
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport.Job
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport.Remote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2149 P4 the ONE model Cloud Store reports with and Cloud C3 reads (libs:updater PhoneStoreReport): each stage is derived from the real sources
 * (the update check, the job board, the APK cache, PackageInstaller's result), Verify is the versionCode comparison, the JSON round-trips through the
 * API's shape, and parity names every difference between what the phone built and what the API holds.
 */
class PhoneStoreReportTest {
    private fun inp(over: R.Inputs.() -> R.Inputs = { this }) = R.Inputs("cloud-chat", "Cloud Chat", "com.diegonmarcos.cloudchat", installedCode = 119, installedName = "1.1.9").over()

    @Test fun `verify is the comparison installed versionCode equals built`() {
        assertEquals("ok", R.verifyOf(5, 5)); assertEquals("mismatch", R.verifyOf(5, 6)); assertEquals("unknown", R.verifyOf(5, null)); assertEquals("unknown", R.verifyOf(null, 6))
        assertEquals("ok", R.verifyOf(0, 0))
    }

    @Test fun `up to date app - fetch ok, nothing to download, installed, verify ok`() {
        val a = R.derive(inp { copy(remote = Remote.INSTALLED, checkedAt = 1000, remoteVersionName = "1.1.9", remoteSha12 = "abc", remoteBytes = 9_000_000) })
        assertEquals("ok", a.fetch.state); assertEquals("up to date", a.fetch.detail); assertEquals(1000L, a.fetch.at)
        assertEquals("none", a.download.state); assertEquals(9_000_000L, a.download.sizeBytes)
        assertEquals("installed", a.install.state); assertEquals("ok", a.verify.state); assertEquals(119L, a.builtVersionCode)
    }

    @Test fun `update available and not yet downloaded - built versionCode unknown so verify is unknown, never a guess`() {
        val a = R.derive(inp { copy(remote = Remote.UPDATE_AVAILABLE, checkedAt = 1000, remoteSha12 = "def", remoteBytes = 9_000_000) })
        assertEquals("update available", a.fetch.detail); assertEquals("none", a.download.state); assertEquals("none", a.install.state)
        assertNull(a.builtVersionCode); assertEquals("unknown", a.verify.state)
    }

    @Test fun `downloading shows percent, bytes and size from the engine job`() {
        val a = R.derive(inp { copy(remote = Remote.UPDATE_AVAILABLE, remoteBytes = 10_000_000, job = Job.DOWNLOADING, jobBytes = 4_000_000, jobTotal = 10_000_000, jobPercent = 40, jobCode = 120, jobStage = "downloading") })
        assertEquals("downloading", a.download.state); assertEquals(40, a.download.percent); assertEquals(4_000_000L, a.download.bytesDone); assertEquals(10_000_000L, a.download.bytesTotal)
        assertEquals(120L, a.builtVersionCode); assertEquals("mismatch", a.verify.state)
        assertEquals("downloading 40%  3.8 MB of 9.5 MB", R.downloadText(a.download))
    }

    @Test fun `a download of unknown size is not a percentage`() {
        val a = R.derive(inp { copy(job = Job.DOWNLOADING, jobBytes = 2_048, jobTotal = 0, jobPercent = -1) })
        assertEquals("downloading", a.download.state); assertEquals(0, a.download.percent); assertEquals("size unknown", a.download.detail)
        assertTrue(R.downloadText(a.download).contains("size unknown"))
    }

    @Test fun `queued, interrupted and failed downloads`() {
        assertEquals("queued", R.derive(inp { copy(job = Job.QUEUED) }).download.state)
        val w = R.derive(inp { copy(remote = Remote.UPDATE_AVAILABLE, remoteBytes = 10_000_000, partialBytes = 2_500_000) }).download
        assertEquals("waiting", w.state); assertEquals(25, w.percent)
        val f = R.derive(inp { copy(downloadNote = "could not download: HTTP 503", downloadNoteAt = 900) }).download
        assertEquals("failed", f.state); assertEquals("could not download: HTTP 503", f.detail)
    }

    @Test fun `cached apk is download cached and install ready, verify mismatch until it lands`() {
        val a = R.derive(inp { copy(remote = Remote.UPDATE_AVAILABLE, cachedCode = 120, cachedBytes = 9_000_000, cachedAt = 950) })
        assertEquals("cached", a.download.state); assertEquals(100, a.download.percent); assertEquals("ready", a.install.state)
        assertEquals("mismatch", a.verify.state); assertEquals(120L, a.verify.builtVersionCode); assertEquals(119L, a.verify.installedVersionCode)
    }

    @Test fun `install carries PackageInstaller's real status code and message`() {
        val pending = R.derive(inp { copy(cachedCode = 120, cachedBytes = 9, installerResult = R.InstallerResult(R.PENDING_USER_ACTION, "PENDING_USER_ACTION - confirm", 1100)) }).install
        assertEquals("handed_off", pending.state); assertEquals(-1, pending.resultCode)
        val failed = R.derive(inp { copy(cachedCode = 120, cachedBytes = 9, installerResult = R.InstallerResult(7, "INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match", 1200)) }).install
        assertEquals("failed", failed.state); assertEquals(7, failed.resultCode); assertTrue(failed.result!!.contains("signatures do not match"))
        assertTrue(R.installText(failed).contains("installer status 7"))
        val busy = R.derive(inp { copy(job = Job.INSTALLING, jobStage = "installing") }).install
        assertEquals("installing", busy.state)
        val note = R.derive(inp { copy(cachedCode = 120, cachedBytes = 9, installNote = "install did not finish", installNoteAt = 1300) }).install
        assertEquals("failed", note.state)
    }

    @Test fun `success lands - installed equals built, verify ok with the installer's time`() {
        val a = R.derive(inp { copy(installedCode = 120, installedName = "1.2.0", cachedCode = 120, installerResult = R.InstallerResult(R.SUCCESS, "", 1400)) })
        assertEquals("installed", a.install.state); assertEquals(1400L, a.install.at); assertEquals(0, a.install.resultCode)
        assertEquals("ok", a.verify.state); assertEquals(1400L, a.verify.at)
    }

    @Test fun `an old success result does not make a new update installed`() {
        val a = R.derive(inp { copy(cachedCode = 121, cachedBytes = 9, installerResult = R.InstallerResult(R.SUCCESS, "", 100)) })
        assertEquals("ready", a.install.state); assertEquals("mismatch", a.verify.state)
    }

    @Test fun `the check line is an error only when every answered check failed`() {
        val ok = R.derive(inp { copy(remote = Remote.INSTALLED, checkedAt = 10) }); val bad = R.derive(inp { copy(id = "b", remote = Remote.ERROR, remoteDetail = "HTTP 503", checkedAt = 20) })
        assertEquals("ok", R.checkOf(listOf(ok, bad), false).state); assertEquals("error", R.checkOf(listOf(bad), false).state)
        assertEquals("checking", R.checkOf(listOf(ok), true).state); assertEquals("unknown", R.checkOf(emptyList(), false).state)
        assertEquals(20L, R.checkOf(listOf(ok, bad), false).at); assertTrue(R.checkOf(listOf(ok, bad), false).detail!!.contains("HTTP 503"))
    }

    private fun report(vararg apps: R.App) = R.Report("samsung-a37", "SM-A376B", 2000, 600, R.checkOf(apps.toList(), false), apps.toList(), reporterVersion = "abc1234")

    @Test fun `json round trips through the API shape and parity is empty`() {
        val a = R.derive(inp { copy(remote = Remote.UPDATE_AVAILABLE, checkedAt = 1000, remoteBytes = 10_000_000, job = Job.DOWNLOADING, jobBytes = 4_000_000, jobTotal = 10_000_000, jobPercent = 40, jobCode = 120, jobStage = "downloading") })
        val b = R.derive(inp { copy(id = "cloud-mail", name = "Cloud Mail", pkg = "com.diegonmarcos.cloudmail", remote = Remote.INSTALLED, installedCode = 3, installedName = "0.3", checkedAt = 1000,
            installerResult = R.InstallerResult(7, "fail", 1) , installNote = "n", installNoteAt = 2) })
        val r = report(a, b)
        val text = R.toJson(r)
        assertTrue(text.contains("\"schema\":1")); assertTrue(text.contains("\"reporter\":\"cloud-store\"")); assertTrue(text.contains("\"percent\":40"))
        val back = R.parse(text)!!
        assertEquals(r.apps, back.apps); assertEquals(r.host, back.host); assertEquals(r.check, back.check)
        assertEquals(emptyList<String>(), R.parity(r, back))
    }

    @Test fun `parity names every difference`() {
        val a = R.derive(inp { copy(remote = Remote.INSTALLED, installedCode = 5) })
        val local = report(a, a.copy(id = "only-here", name = "x"))
        val remote = report(a.copy(download = a.download.copy(state = "downloading", percent = 7), verify = a.verify.copy(state = "mismatch")), a.copy(id = "only-there", name = "y"))
        val d = R.parity(local, remote)
        assertTrue(d.toString(), d.any { it.startsWith("only-here") }); assertTrue(d.any { it.startsWith("only-there") })
        assertTrue(d.any { it.contains("download: phone none, API downloading") }); assertTrue(d.any { it.contains("verify: phone ok, API mismatch") })
    }

    @Test fun `a server answer with stages and the age parses, an unrelated body does not`() {
        val answer = """{"schema":1,"host":"samsung-a37","reporter":"cloud-store","reporter_version":"abc","model":"SM-A376B","generated_at":2000,"heartbeat_s":600,
            "check":{"state":"ok","at":1000,"detail":null,"apps_checked":1},"received_at":2005,"age_s":12,"stale":false,
            "apps":[{"id":"cloud-chat","name":"Cloud Chat","pkg":"com.diegonmarcos.cloudchat","built":{"version_code":120,"version_name":null,"sha12":null,"size_bytes":9000000},
            "installed":{"version_code":119,"version_name":"1.1.9"},"fetch":{"state":"ok","at":1000,"detail":"update available"},
            "download":{"state":"downloading","percent":40,"bytes_done":3600000,"bytes_total":9000000,"size_bytes":9000000,"at":1010,"detail":null},
            "install":{"state":"none","at":null,"detail":null,"result_code":null,"result":null},"verify":{"state":"mismatch","installed_version_code":119,"built_version_code":120,"at":null},
            "stages":{"verify":{"state":"mismatch","reported":"mismatch","parity":true}}}]}"""
        val r = R.parse(answer)!!
        assertEquals(2005L, r.receivedAt); assertEquals(12L, r.ageS); assertFalse(r.stale)
        assertEquals(40, r.apps[0].download.percent); assertEquals(119L, r.apps[0].installedVersionCode); assertEquals(120L, r.apps[0].builtVersionCode); assertNull(r.apps[0].install.resultCode)
        assertNull(R.parse("{\"error\":\"x\"}")); assertNull(R.parse("not json")); assertNotNull(R.parse(answer))
    }

    @Test fun `the host is the declared one whose model prefix matches`() {
        val hosts = mapOf("samsung-s21plus" to listOf("SM-G996"), "samsung-a37" to listOf("SM-A37"))
        assertEquals("samsung-a37", R.hostOf("SM-A376B", hosts)); assertEquals("samsung-s21plus", R.hostOf("sm-g996b", hosts)); assertNull(R.hostOf("Pixel 8", hosts))
    }
}
