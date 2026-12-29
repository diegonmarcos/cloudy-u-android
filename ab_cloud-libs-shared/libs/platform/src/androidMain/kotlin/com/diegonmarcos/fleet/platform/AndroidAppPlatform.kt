package com.diegonmarcos.fleet.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import com.diegonmarcos.superapp.core.FleetAlerts
import com.diegonmarcos.superapp.locationclient.NavLocationClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * #2216 S4 the Android implementation of every seam of [AppPlatform], built by the app's Activity: `AndroidAppPlatform(this, docs)`. The HTTP engine is
 * Cloud C3's HttpURLConnection client moved unchanged (C3HttpAndroid, #2207: same timeouts, the app's name as user agent); stores are the app's OWN
 * SharedPreferences, handed in by the app ([AndroidStores]: every store stays declared in the fleet manifest where the app opens it, and a screen that
 * moves to this seam keeps the file it always wrote); files live under the app's files dir; actions are Intents; location is Cloud Nav's
 * (libs:location-client: only Cloud Nav starts a fix); an alert goes through FleetAlerts (libs:core, the SuperApp's Alerts group); the web pane is
 * libs:web-core's CloudWeb; the camera and user verification ask the real API and answer Unavailable with the reason.
 */
class AndroidAppPlatform(
    private val activity: ComponentActivity,
    override val docs: AppDocs,
    private val stores: AndroidStores,
    private val userAgent: String = activity.packageName,
) : AppPlatform {
    private val app: Context = activity.applicationContext
    override val target = PlatformTarget.ANDROID

    override val http: FleetHttpEngine = object : FleetHttpEngine {
        override suspend fun send(request: FleetRequest): FleetReply = withContext(Dispatchers.IO) {
            val c = URL(request.url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = request.timeoutMs ?: 6_000; c.readTimeout = request.timeoutMs ?: 8_000
                c.requestMethod = request.method
                c.setRequestProperty("User-Agent", userAgent)
                request.bearer?.let { c.setRequestProperty("Authorization", "Bearer $it") }
                request.accept?.let { c.setRequestProperty("Accept", it) }
                request.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                request.body?.let { b ->
                    c.doOutput = true
                    request.contentType?.let { c.setRequestProperty("Content-Type", it) }
                    c.outputStream.use { it.write(b.encodeToByteArray()) }
                }
                val code = c.responseCode
                val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                FleetReply(code, text, c.headerFields.entries.filter { it.key != null }.associate { it.key!!.lowercase() to it.value.firstOrNull().orEmpty() })
            } catch (t: Throwable) {
                FleetReply(-1, t.javaClass.simpleName, emptyMap())
            } finally { c.disconnect() }
        }
    }

    override fun kv(name: String): KvStore = stores.kv(name)

    /** A secret: the host's store for it (a private preference file of the app sandbox, or EncryptedSharedPreferences). */
    override fun secure(name: String): SecureStore = stores.secure(name)

    private val dbs = HashMap<String, FleetDb>()
    override fun db(name: String): FleetDb = synchronized(dbs) { dbs.getOrPut(name) { AndroidFleetDb(app, name) } }

    override val files: FleetFiles = object : FleetFiles {
        private fun f(path: String) = File(app.filesDir, FleetPaths.safe(path))
        override suspend fun read(path: String): ByteArray? = withContext(Dispatchers.IO) { f(path).takeIf { it.isFile }?.readBytes() }
        override suspend fun write(path: String, bytes: ByteArray) = withContext(Dispatchers.IO) { f(path).apply { parentFile?.mkdirs() }.writeBytes(bytes) }
        override suspend fun delete(path: String): Boolean = withContext(Dispatchers.IO) { f(path).let { it.exists() && it.deleteRecursively() } }
        override suspend fun list(dir: String): List<FleetFile> = withContext(Dispatchers.IO) {
            val base = FleetPaths.safe(dir)
            (f(dir).listFiles() ?: emptyArray()).sortedBy { it.name }
                .map { FleetFile(if (base.isEmpty()) it.name else "$base/${it.name}", if (it.isFile) it.length() else 0, it.isDirectory) }
        }

        override suspend fun pick(mimes: List<String>): PickedFile? {
            val uri = launch(ActivityResultContracts.OpenDocument(), mimes.ifEmpty { listOf("*/*") }.toTypedArray()) ?: return null
            return withContext(Dispatchers.IO) {
                val r = app.contentResolver
                val name = r.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: uri.lastPathSegment.orEmpty()
                PickedFile(name, r.getType(uri) ?: "application/octet-stream", r.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0))
            }
        }

        /** The share sheet over a FileProvider uri when the app declares one (authority "<package>.fileprovider"), else as text when the file is text. */
        override suspend fun export(file: PickedFile): Boolean = withContext(Dispatchers.Main) {
            val out = File(app.cacheDir, "fleet-export/" + FleetPaths.safe(file.name)).apply { parentFile?.mkdirs(); writeBytes(file.bytes) }
            val uri = runCatching { FileProvider.getUriForFile(app, app.packageName + ".fileprovider", out) }.getOrNull()
            val send = Intent(Intent.ACTION_SEND).setType(file.mime)
            if (uri != null) send.putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            else if (file.mime.startsWith("text/")) send.putExtra(Intent.EXTRA_TEXT, file.bytes.decodeToString())
            else return@withContext false
            runCatching { activity.startActivity(Intent.createChooser(send, file.name)) }.isSuccess
        }
    }

    override val actions: PlatformActions = object : PlatformActions {
        private fun start(i: Intent, what: String): ActionResult =
            runCatching { activity.startActivity(i); ActionResult.Done }.getOrElse { ActionResult.Unavailable("no app on this phone can $what") }

        override fun openUrl(url: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "open $url")
        override fun share(text: String, title: String?) =
            start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).apply { title?.let { putExtra(Intent.EXTRA_SUBJECT, it) } }, title), "share")

        override fun copy(label: String, text: String): ActionResult {
            val cm = app.getSystemService(ClipboardManager::class.java) ?: return ActionResult.Unavailable("this phone has no clipboard service")
            cm.setPrimaryClip(ClipData.newPlainText(label, text)); return ActionResult.Done
        }

        /** The fleet's package rule: build.json::name "cloud-account" is com.diegonmarcos.cloudaccount (the separator dropped). */
        override fun openFleetApp(app: String, route: String?): ActionResult {
            val pkg = "com.diegonmarcos." + app.replace("-", "")
            val i = this@AndroidAppPlatform.app.packageManager.getLaunchIntentForPackage(pkg) ?: return ActionResult.Unavailable("$app is not installed")
            route?.let { i.putExtra("route", it) }
            return start(i, "open $app")
        }
    }

    private val keys = AtomicInteger()

    /** One activity result, registered on the registry for this call only (not tied to onCreate). */
    private suspend fun <I, O> launch(contract: androidx.activity.result.contract.ActivityResultContract<I, O>, input: I): O =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                var launcher: androidx.activity.result.ActivityResultLauncher<I>? = null
                launcher = activity.activityResultRegistry.register("fleet-platform-" + keys.incrementAndGet(), contract) { out ->
                    launcher?.unregister(); if (cont.isActive) cont.resume(out)
                }
                cont.invokeOnCancellation { launcher?.unregister() }
                launcher!!.launch(input)
            }
        }

    override val media: MediaCapture = object : MediaCapture {
        override suspend fun still(front: Boolean): Availability<Capture> {
            if (!app.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) return Availability.Unavailable("this phone has no camera")
            val bmp: Bitmap = launch(ActivityResultContracts.TakePicturePreview(), null) ?: return Availability.Unavailable("no picture was taken")
            val out = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            return Availability.Available(Capture(out.toByteArray(), bmp.width, bmp.height))
        }
    }

    /** Cloud Nav's last fix through libs:location-client (blocking IPC, so off the main thread); this app starts no location fix of its own. */
    override val geo: Geo = object : Geo {
        override suspend fun current(): Availability<GeoFix> = withContext(Dispatchers.IO) {
            when (val a = NavLocationClient.ask(app)) {
                is NavLocationClient.Answer.Ok -> Availability.Available(GeoFix(a.fix.lat, a.fix.lon, (a.fix.accuracyM ?: 0f).toDouble(), a.fix.timeMs))
                is NavLocationClient.Answer.Unavailable -> Availability.Unavailable(a.detail.ifEmpty { NavLocationClient.reasonLine(a.why) })
            }
        }
    }

    override val biometric: Biometric = object : Biometric {
        override suspend fun verify(reason: String): Availability<Boolean> {
            if (Build.VERSION.SDK_INT < 28) return Availability.Unavailable("user verification needs Android 9")
            return withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    val cancel = CancellationSignal()
                    cont.invokeOnCancellation { cancel.cancel() }
                    val prompt = android.hardware.biometrics.BiometricPrompt.Builder(activity).setTitle(reason)
                        .setNegativeButton(activity.getString(android.R.string.cancel), activity.mainExecutor) { _, _ -> if (cont.isActive) cont.resume(Availability.Available(false)) }
                        .build()
                    prompt.authenticate(cancel, activity.mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult) { if (cont.isActive) cont.resume(Availability.Available(true)) }
                        override fun onAuthenticationError(code: Int, msg: CharSequence) { if (cont.isActive) cont.resume(Availability.Unavailable(msg.toString())) }
                    })
                }
            }
        }
    }

    /** An alert of this app through FleetAlerts (libs:core): the SuperApp's Alerts group, or this app's own notification when the SuperApp is absent. */
    override val notifications: Notifications = object : Notifications {
        override suspend fun show(id: Int, title: String, text: String): Availability<Unit> = withContext(Dispatchers.IO) {
            when (FleetAlerts.raise(app, FleetAlerts.Alert(title = title, text = text, severity = FleetAlerts.INFO, dedupeKey = "platform:" + app.packageName + ":" + id))) {
                FleetAlerts.Delivery.SUPERAPP, FleetAlerts.Delivery.LOCAL -> Availability.Available(Unit)
                FleetAlerts.Delivery.DROPPED -> Availability.Unavailable("the alert was not delivered (notifications are off for this app)")
            }
        }
    }

    override fun <T : Any> device(feature: DeviceFeature, engine: () -> T): DeviceOnly<T> = DeviceOnly(feature, engine())
}
