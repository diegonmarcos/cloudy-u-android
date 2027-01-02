package com.diegonmarcos.superapp.wallet

import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.toArgb
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The phone's side of the wallet: assets, the SharedPreferences it always wrote, the fleet datasets, intents. [personal] is a newer
 * copy of personal/qrcodes the app can fetch itself (blocking; null = none): once it answers, it wins over the fleet dataset.
 */
class WalletAndroidEnv(private val ctx: Context, private val personal: (() -> String?)? = null) : WalletEnv {
    private val store = ctx.applicationContext.getSharedPreferences("wallet_store", Context.MODE_PRIVATE)

    override val prefs: WalletPrefs = object : WalletPrefs {
        override fun getString(key: String): String? = store.getString(key, null)
        override fun putString(key: String, value: String) { store.edit().putString(key, value).apply() }
        override fun getInt(key: String): Int = store.getInt(key, 0)
        override fun putInt(key: String, value: Int) { store.edit().putInt(key, value).apply() }
        override fun clear() { store.edit().clear().apply() }
    }

    override val vcardsJson: String by lazy { com.diegonmarcos.superapp.vcard.vcardDeclaration(ctx) }
    override val walletJson: String by lazy {
        runCatching { ctx.assets.open("wallet.json").bufferedReader().use { it.readText() } }.getOrDefault("{}")
    }

    private val info get() = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
    override val versionName: String get() = info?.versionName ?: "—"
    override val packageName: String get() = ctx.packageName

    override suspend fun image(name: String, targetWidth: Int): ImageBitmap? =
        withContext(Dispatchers.IO) { WalletImages.load(ctx, name, targetWidth) }

    @Composable
    override fun QrImage(payload: String, description: String, modifier: Modifier, ink: QrInk) {
        BoxWithConstraints(modifier) {
            val size = if (constraints.hasBoundedWidth && constraints.maxWidth > 0) constraints.maxWidth else QR_PX
            val bitmap = remember(payload, size, ink) { qrBitmap(payload, size, ink) }
            if (bitmap != null) Image(bitmap, contentDescription = description, modifier = Modifier.fillMaxSize())
        }
    }

    private fun qrBitmap(payload: String, size: Int, ink: QrInk): ImageBitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to if (ink.high) ErrorCorrectionLevel.H else ErrorCorrectionLevel.L,
            EncodeHintType.MARGIN to ink.margin,
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size, hints)
        val pixels = IntArray(size * size) {
            val x = it % size
            val y = it / size
            if (matrix[x, y]) ink.at((x + y).toFloat() / (size * 2)).toArgb() else android.graphics.Color.WHITE
        }
        Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
    }.getOrNull()

    override suspend fun localImage(path: String): ImageBitmap? = withContext(Dispatchers.IO) {
        if (path.isBlank()) null else runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
    }

    @Composable
    override fun qrManifest(): State<Served?> = produceState<Served?>(null, ctx, personal) {
        value = withContext(Dispatchers.IO) { Served(QrcodesData.manifestText(ctx)) }
        var own = false
        launch {
            withContext(Dispatchers.IO) { personal?.invoke() }?.let { own = true; value = Served(it) }
        }
        FleetData.observe(ctx, QrcodesData.DATASET) { it }.collect { text -> if (text != null && !own) value = Served(text) }
    }

    override val hasSystemBack = true

    @Composable
    override fun BackHandler(onBack: () -> Unit) = androidx.activity.compose.BackHandler(onBack = onBack)

    private fun view(uri: Uri) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) } }
    override fun openUrl(url: String) = view(Uri.parse(url))
    /** Through Downloads (Android 10 on): its content URI is readable by the app the chooser picks, with no provider of our own. */
    override fun sharePdf(name: String, bytes: ByteArray): String? = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) null else runCatching {
        val values = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, "application/pdf") }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        "Saved $name to Downloads"
    }.getOrNull()

    override fun openMap(place: String) = view(Uri.parse("geo:0,0?q=${Uri.encode(place)}"))

    /**
     * The Home grid's "Me" tile leaves this app: cloud-me owns the personal-administration surface the wallet deliberately does not.
     * Package comes from build.json (ui.me_app_package), not a literal. Not installed is the ordinary case, not an error.
     */
    override fun openMe() {
        val launch = BuildConfig.UI_ME_APP_PACKAGE.takeIf { it.isNotBlank() }?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(launch) }
        } else {
            toast("Cloud Me is not installed")
        }
    }

    override fun toast(message: String) { Toast.makeText(ctx, message, Toast.LENGTH_LONG).show() }

    @Composable
    override fun rememberTextPicker(mime: String, onPicked: (name: String, text: String) -> Unit): () -> Unit {
        fun deliver(uri: Uri?) {
            if (uri == null) return
            val text = runCatching { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            onPicked(uri.lastPathSegment.orEmpty(), text)
        }
        val any = rememberLauncherForActivityResult(ActivityResultContracts.GetContent(), ::deliver)
        val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), ::deliver)
        return { if (mime == "*/*") any.launch(mime) else document.launch(arrayOf(mime, "text/plain", "*/*")) }
    }

    @Composable
    override fun contact(): State<QrcodesContact?> = QrcodesData.live(ctx)   // #1562 async: the served contact replaces the plain card

    @Composable
    override fun payDetails(): State<Map<String, PayDetails.Private>?> = produceState<Map<String, PayDetails.Private>?>(null, ctx) {
        FleetData.observe(ctx, PayDetails.DATASET) { PayDetails.parse(it) }.collect { served -> if (served != null) value = served }
    }

    @Composable
    override fun PlatformConfig(host: WalletHost?, onImported: () -> Unit) {
        MailConnectorSection(onImported = onImported)
        Spacer(modifier = Modifier.height(8.dp))
        ConfigSection(title = "Update") {
            ConfigAction(label = "Check for updates", sublabel = "Downloads and installs the latest build from GHCR") { host?.onCheckForUpdates() }
        }
    }

    private companion object { const val QR_PX = 480 }
}
