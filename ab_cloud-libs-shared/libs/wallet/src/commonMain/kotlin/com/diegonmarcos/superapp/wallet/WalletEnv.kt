package com.diegonmarcos.superapp.wallet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap

/** The wallet's key/value store: Android the SharedPreferences `wallet_store` it always wrote, the browser localStorage. */
interface WalletPrefs {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun getInt(key: String): Int
    fun putInt(key: String, value: Int)
    fun clear()
}

/** #2490 everything the shared wallet screens ask of the device; WalletAndroidEnv and the web page implement it. */
interface WalletEnv {
    val prefs: WalletPrefs
    /** assets/wallet.json of the app, the one declaration of the mock records. */
    val walletJson: String
    /** #2514 libs:vcard's declaration of the two VCards. */
    val vcardsJson: String get() = ""
    val versionName: String
    val packageName: String

    /** assets/wallet/<name>.webp decoded no larger than needed for [targetWidth] px. */
    suspend fun image(name: String, targetWidth: Int): ImageBitmap?

    @Composable
    fun QrImage(payload: String, description: String, modifier: Modifier, ink: QrInk = QrInk())

    /** A picture the user chose, by its file path; null when there is none. */
    suspend fun localImage(path: String): ImageBitmap?

    /** The served manifest of personal/qrcodes: null while it is being read, [Served] with no text when it is not served. */
    @Composable
    fun qrManifest(): State<Served?>

    /** The platform's Back, where it has one ([hasSystemBack]). */
    val hasSystemBack: Boolean

    @Composable
    fun BackHandler(onBack: () -> Unit)

    fun openUrl(url: String)
    /** #2528 hands a PDF to another app; null where the device cannot, and the caller saves it instead. */
    fun sharePdf(name: String, bytes: ByteArray): String? = null
    fun openMap(place: String)
    fun openMe()
    fun toast(message: String)

    /** A file picker for [mime]; [onPicked] receives the file's name and text. Returns the launcher. */
    @Composable
    fun rememberTextPicker(mime: String, onPicked: (name: String, text: String) -> Unit): () -> Unit

    /** The served vCard contact (personal/qrcodes), null while it is not served. */
    @Composable
    fun contact(): State<QrcodesContact?>

    /** The served private half of the pay cards, null while it is not served. */
    @Composable
    fun payDetails(): State<Map<String, PayDetails.Private>?>

    /** The Config tab's sections that depend on the platform (mail connector, updates). */
    @Composable
    fun PlatformConfig(host: WalletHost?, onImported: () -> Unit)
}

val LocalWalletEnv = staticCompositionLocalOf<WalletEnv> { error("no WalletEnv: the host provides it around WalletScreen") }
