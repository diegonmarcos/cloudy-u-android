// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.keylogger

import helium314.keyboard.settings.KbTab
import helium314.keyboard.settings.SettingsDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * #1991 Keylogger: the 7-day purge boundary, encryption at rest (no plaintext on disk), local-only (no network / log / export
 * code), the visible labelled entry with its Clear now action, and the nav parity (Home + Keylogger present, nothing dropped).
 * Fixtures are obvious fakes; no test prints an entry. Mutations: .github/workflows/keyboard-suggestions-mutation.yml.
 */
class KeyloggerTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A software AES-256-GCM sealer standing in for the Keystore key (the JVM has no AndroidKeyStore). Same blob layout: IV + ciphertext. */
    private class SoftAes(val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()) : KeylogCipher {
        override fun encrypt(plain: ByteArray): ByteArray {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            return iv + c.doFinal(plain)
        }
        override fun decrypt(blob: ByteArray): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob.copyOfRange(0, 12)))
            return c.doFinal(blob, 12, blob.size - 12)
        }
    }

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L
    private fun store(c: KeylogCipher = SoftAes()) = KeylogStore(File(tmp.root, "keylogger/log.bin"), c)
    private fun e(ageMs: Long, text: String = "fake-text") = KeylogEntry(now - ageMs, "com.example.fakeapp", text)

    private fun root() = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "ac_cloud-keyboard/build.json").isFile }
    private val kbMain get() = File(root(), "ab_cloud-libs-shared/libs/keyboard/src/main/java/helium314/keyboard")

    // ── 7-day rolling retention ─────────────────────────────────────────

    @Test fun retentionIsExactlySevenDays() {
        assertEquals(7, KeylogPolicy.RETENTION_DAYS)
        assertEquals(7 * day, KeylogPolicy.RETENTION_MS)
    }

    @Test fun purgeBoundaryIsExactlySevenDays() {
        assertFalse("a millisecond short of 7 days is kept", KeylogPolicy.expired(now - (7 * day - 1), now))
        assertTrue("exactly 7 days is purged", KeylogPolicy.expired(now - 7 * day, now))
        assertTrue("older is purged", KeylogPolicy.expired(now - 7 * day - 1, now))
        assertFalse(KeylogPolicy.expired(now, now))
    }

    @Test fun storePurgesAtTheBoundaryOnLoad() {
        val s = store()
        s.append(listOf(e(7 * day - 1, "kept-edge"), e(7 * day, "gone-exact"), e(7 * day + 1, "gone-older"), e(0, "kept-new")), now)
        val live = s.load(now)
        assertEquals(listOf("kept-new", "kept-edge"), live.map { it.text }) // newest first
        // one millisecond later the edge entry has reached 7 days and goes
        assertEquals(listOf("kept-new"), s.load(now + 1).map { it.text })
        assertEquals(0, s.load(now + 8 * day).size)
    }

    @Test fun purgeActuallyRemovesTheRecordsFromTheFile() {
        val s = store()
        s.append(listOf(e(0), e(1000)), now)
        val f = File(tmp.root, "keylogger/log.bin")
        assertTrue(f.length() > 0)
        assertEquals(0, s.purge(now + 7 * day - 2000)) // both still inside the window
        assertEquals(2, s.purge(now + 7 * day))        // both reach 7 days (the second one 1 s later)
        assertFalse("an emptied log leaves no file", f.exists())
    }

    /** The number of sealed records physically in the file (no decrypting, no purge). */
    private fun records(f: File): Int {
        if (!f.isFile) return 0
        var n = 0
        java.io.DataInputStream(f.inputStream().buffered()).use { i -> while (i.available() > 0) { i.skipBytes(i.readInt()); n++ } }
        return n
    }

    @Test fun appendRidesThePurge() {
        val f = File(tmp.root, "keylogger/log.bin")
        val s = store()
        s.append(listOf(KeylogEntry(now, "com.example.fakeapp", "first")), now)
        assertEquals(1, records(f))
        // 8 days later a new entry is appended and the append itself purges the expired one: no load, no page open needed
        s.append(listOf(KeylogEntry(now + 8 * day, "com.example.fakeapp", "second")), now + 8 * day)
        assertEquals(1, records(f))
    }

    @Test fun clearNowEmptiesEverything() {
        val s = store()
        s.append(listOf(e(0), e(1000)), now)
        assertEquals(2, s.count(now))
        s.clear()
        assertEquals(0, s.count(now))
        assertFalse(File(tmp.root, "keylogger/log.bin").exists())
    }

    // ── encryption at rest ──────────────────────────────────────────────

    @Test fun nothingOnDiskIsPlaintext() {
        val secretText = "zq-fake-secret-7731-pw"
        val s = store()
        s.append(listOf(KeylogEntry(now, "com.example.fakeapp", secretText)), now)
        val raw = File(tmp.root, "keylogger/log.bin").readBytes()
        assertTrue(raw.isNotEmpty())
        fun has(b: ByteArray) = String(raw, Charsets.ISO_8859_1).contains(String(b, Charsets.ISO_8859_1))
        assertFalse("the text is on disk in clear", has(secretText.toByteArray()))
        assertFalse("the text is on disk as UTF-16", has(secretText.toByteArray(Charsets.UTF_16LE)))
        assertFalse("the app name is on disk in clear", has("com.example.fakeapp".toByteArray()))
        assertFalse("a fragment of the text is on disk in clear", has("secret".toByteArray()))
        // and the sealed record opens only with its key
        assertEquals(secretText, s.load(now).single().text)
        assertEquals(0, KeylogStore(File(tmp.root, "keylogger/log.bin"), SoftAes()).load(now).size) // another key reads nothing
    }

    @Test fun everyRecordHasItsOwnIv() {
        val s = store()
        s.append(listOf(KeylogEntry(now, "p", "same"), KeylogEntry(now, "p", "same")), now)
        val raw = File(tmp.root, "keylogger/log.bin").readBytes()
        // two identical plaintexts must not give two identical sealed records
        val half = raw.size / 2
        assertNotEquals(raw.copyOfRange(4, half).toList(), raw.copyOfRange(half + 4, raw.size).toList())
    }

    @Test fun theProductionKeyIsAKeystoreAesGcmKey() {
        val c = File(kbMain, "latin/keylogger/KeystoreCipher.kt").readText()
        assertTrue(c.contains("KeyStore.getInstance(\"AndroidKeyStore\")"))
        assertTrue(c.contains("KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, \"AndroidKeyStore\")"))
        assertEquals("encrypt and decrypt both use AES-GCM", 2, Regex(Regex.escape("Cipher.getInstance(\"AES/GCM/NoPadding\")")).findAll(c).count())
        assertTrue(c.contains(".setKeySize(256)"))
        assertTrue(c.contains("BLOCK_MODE_GCM"))
        assertFalse("a fresh IV per record: no caller-chosen IV", c.contains("setRandomizedEncryptionRequired(false)"))
        val store = File(kbMain, "latin/keylogger/Keylogger.kt").readText()
        assertTrue("the live store is sealed by the Keystore cipher", store.contains("KeylogStore(File(ctx.applicationContext.filesDir, FILE), KeystoreCipher())"))
    }

    // ── local only: no network, no log, no export ───────────────────────

    /** Code only: comments and string literals removed, so a sentence that says "never uploaded" is not a finding. */
    private fun code(f: File) = f.readText().replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("(?m)//.*$"), "").replace(Regex("\"(\\\\.|[^\"\\\\])*\""), "\"\"")

    private fun keyloggerFiles() = File(kbMain, "latin/keylogger").walkTopDown().filter { it.extension == "kt" }.toList() +
        File(kbMain, "settings/screens/KeyloggerScreen.kt")

    @Test fun noNetworkLogOrExportCodeInTheKeylogger() {
        val forbidden = listOf("java.net", "javax.net", "okhttp", "HttpURLConnection", "URLConnection", "retrofit", "ktor", "WebSocket", "Socket",
            "android.util.Log", "Log.", "println", "System.out", "System.err", "printStackTrace", "Timber", "Logcat",
            "Intent", "ACTION_SEND", "FileProvider", "ContentResolver", "ContentProvider", "DownloadManager", "WorkManager", "JobScheduler",
            "SharedPreferences.Editor.putString", "ClipboardManager", "setPrimaryClip", "BackupManager", "DropBox", "Firebase", "Analytics")
        keyloggerFiles().forEach { f ->
            val c = code(f)
            forbidden.forEach { assertFalse("${f.name} must not contain $it (local only)", c.contains(it)) }
        }
        assertTrue(keyloggerFiles().size >= 4)
    }

    @Test fun nothingOutsideTheFeatureTouchesTheKeylogStore() {
        val allowed = setOf("latin/RichInputConnection.java", "latin/LatinIME.java", "settings/screens/KeyloggerScreen.kt")
        val users = kbMain.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .filter { !it.path.contains("/latin/keylogger/") }
            .filter { it.readText().contains("latin.keylogger") }
            .map { it.relativeTo(kbMain).path }.toSet()
        assertEquals(allowed, users)
        // the app module reaches it only through the page composable
        val app = File(root(), "ac_cloud-keyboard/app/src/main/java")
        app.walkTopDown().filter { it.extension == "kt" }.forEach { assertFalse(it.name, it.readText().contains("latin.keylogger")) }
    }

    @Test fun theAppIsNotBackedUpAndTheLogIsNotInAnyBackupRule() {
        val manifest = File(root(), "ac_cloud-keyboard/app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertFalse(manifest.contains("android:allowBackup=\"true\""))
    }

    // ── visible, labelled, clearable ────────────────────────────────────

    @Test fun thePageIsVisibleLabelledAndClearable() {
        val page = File(kbMain, "settings/screens/KeyloggerScreen.kt").readText()
        assertTrue(page.contains("Text(\"Keylogger\""))
        assertTrue(page.contains("Text(\"Clear now\")"))
        assertTrue(page.contains("Keylogger.clearNow(ctx)"))
        assertTrue(page.contains("KeylogPolicy.RETENTION_DAYS"))
        assertTrue(page.contains("encrypted on this phone"))
        assertTrue(page.contains("Text(\"Record typing\""))
        assertTrue(Keylogger_DEFAULT_ENABLED_IS_ON)
    }
    private val Keylogger_DEFAULT_ENABLED_IS_ON get() = File(kbMain, "latin/keylogger/Keylogger.kt").readText().contains("const val DEFAULT_ENABLED = true")

    @Test fun everyCommittedTextIsRecordedFromTheInputConnection() {
        val ric = File(kbMain, "latin/RichInputConnection.java").readText()
        val body = ric.substring(ric.indexOf("public void commitText("), ric.indexOf("public CharSequence getSelectedText("))
        assertTrue(body.contains("Keylogger.record(mParent, text, mParent.getCurrentInputEditorInfo())"))
        assertTrue(File(kbMain, "latin/LatinIME.java").readText().contains("Keylogger.INSTANCE.purgeNow(this)"))
    }

    // ── bursts become entries ───────────────────────────────────────────

    @Test fun aBurstInOneAppIsOneEntryAndAnAppSwitchSplitsIt() {
        val b = KeylogBuffer()
        assertTrue(b.add("hello ", "a.app", 1000).isEmpty())
        assertTrue(b.add("world", "a.app", 2000).isEmpty())
        val out = b.add("x", "b.app", 3000)
        assertEquals(listOf(KeylogEntry(1000, "a.app", "hello world")), out)
        assertEquals(listOf(KeylogEntry(3000, "b.app", "x")), b.drain())
        assertTrue(b.isEmpty())
        // a long pause splits too
        val c = KeylogBuffer(); c.add("one", "a.app", 0)
        assertEquals(1, c.add("two", "a.app", KeylogBuffer.GAP_MS + 1).size)
    }

    // ── nav parity: Home + Keylogger present, nothing dropped ───────────

    @Test fun homeAndKeyloggerAreDeclaredAndNothingWasDropped() {
        assertEquals("home", KbTab.entries.first().id)
        assertEquals(listOf("home", "keyboard", "handwrite", "writer", "grabber", "mediaboards", "textboards"), KbTab.entries.map { it.id })
        assertEquals(SettingsDestination.hostRoute("kb.home"), KbTab.HOME.route)
        assertEquals(listOf("clipboard", "keylogger"), KbTab.TEXTBOARDS.pages.map { it.id })
        assertEquals(SettingsDestination.Clipboard, KbTab.TEXTBOARDS.pages.first().route)
        val ui = File(root(), "ac_cloud-keyboard/build.json").readText()
        assertTrue(ui.contains("\"bottom_nav\": [\"home\", \"keyboard\", \"handwrite\", \"writer\", \"grabber\", \"mediaboards\", \"textboards\"]"))
        assertTrue(ui.contains("{\"id\": \"keylogger\", \"label\": \"Keylogger\""))
        assertTrue(ui.contains("{\"id\": \"home\", \"label\": \"Home\", \"icon\": \"home\""))
        // Home is the Configs home page: the host draws the Configs rows
        val app = File(root(), "ac_cloud-keyboard/app/src/main/java/com/diegonmarcos/cloudkeyboard")
        assertTrue(File(app, "App.kt").readText().contains("if (id == \"kb.home\") KeyboardHomePage()"))
        assertTrue(File(app, "KeyboardChrome.kt").readText().contains("KeyboardConfigsTabBody(dark = true)"))
        assertTrue(File(app, "App.kt").readText().contains("KeyloggerPage()"))
    }
}
