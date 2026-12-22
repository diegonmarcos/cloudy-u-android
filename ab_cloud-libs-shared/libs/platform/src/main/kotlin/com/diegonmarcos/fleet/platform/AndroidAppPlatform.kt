package com.diegonmarcos.fleet.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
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
 * Cloud C3's HttpURLConnection client moved unchanged (C3HttpAndroid, #2207: same timeouts, the app's name as user agent); stores are SharedPreferences;
 * files live under the app's files dir; actions are Intents; device features ask the real API and answer Unavailable with the missing grant's name
 * (the app declares its grants in build.json::perms, libs:perms asks for them).
 */
class AndroidAppPlatform(
    private val activity: ComponentActivity,
    override val docs: AppDocs,
    private val userAgent: String = activity.packageName,
) : AppPlatform {
    private val app: Context = activity.applicationContext
    override val target = PlatformTarget.ANDROID

    override val http: FleetHttpEngine = object : FleetHttpEngine {
        override suspend fun send(request: FleetRequest): FleetReply = withContext(Dispatchers.IO) {
            val c = URL(request.url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 6_000; c.readTimeout = 8_000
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

    private class Prefs(ctx: Context, name: String) : SecureStore {
        private val p = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)
        override fun getString(key: String): String? = p.all[key]?.toString()
        override fun putString(key: String, value: String) { p.edit().putString(key, value).apply() }
        override fun remove(key: String) { p.edit().remove(key).apply() }
        override fun keys(): Set<String> = p.all.keys.toSet()
    }

    override fun kv(name: String): KvStore = Prefs(app, name)

    /** The app sandbox's private preference file `<name>.secure` (MODE_PRIVATE: no other app can read it). */
    override fun secure(name: String): SecureStore = Prefs(app, "$name.secure")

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

    private fun granted(p: String) = ContextCompat.checkSelfPermission(app, p) == PackageManager.PERMISSION_GRANTED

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

    override val geo: Geo = object : Geo {
        @SuppressLint("MissingPermission")
        override suspend fun current(): Availability<GeoFix> {
            if (!granted(Manifest.permission.ACCESS_FINE_LOCATION) && !granted(Manifest.permission.ACCESS_COARSE_LOCATION))
                return Availability.Unavailable("Missing permission Location")
            val lm = app.getSystemService(LocationManager::class.java) ?: return Availability.Unavailable("this phone has no location service")
            val provider = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).firstOrNull { lm.isProviderEnabled(it) }
                ?: return Availability.Unavailable("location is off")
            val loc: Location? = if (Build.VERSION.SDK_INT >= 30) withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    val cancel = CancellationSignal()
                    cont.invokeOnCancellation { cancel.cancel() }
                    lm.getCurrentLocation(provider, cancel, app.mainExecutor) { cont.resume(it) }
                }
            } else lm.getLastKnownLocation(provider)
            return loc?.let { Availability.Available(GeoFix(it.latitude, it.longitude, it.accuracy.toDouble(), it.time)) } ?: Availability.Unavailable("no location fix")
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

    override val notifications: Notifications = object : Notifications {
        private val channel = "fleet-platform"

        @SuppressLint("MissingPermission")
        override suspend fun show(id: Int, title: String, text: String): Availability<Unit> {
            val nm = NotificationManagerCompat.from(app)
            if (!nm.areNotificationsEnabled()) return Availability.Unavailable("Missing permission Notifications")
            if (Build.VERSION.SDK_INT >= 26) app.getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(NotificationChannel(channel, "App", NotificationManager.IMPORTANCE_DEFAULT))
            nm.notify(id, NotificationCompat.Builder(app, channel).setSmallIcon(app.applicationInfo.icon).setContentTitle(title).setContentText(text).build())
            return Availability.Available(Unit)
        }
    }

    override fun <T : Any> device(feature: DeviceFeature, engine: () -> T): DeviceOnly<T> = DeviceOnly(feature, engine())
}
