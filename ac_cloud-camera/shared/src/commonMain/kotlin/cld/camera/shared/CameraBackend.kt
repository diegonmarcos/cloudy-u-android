package cld.camera.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap

/** What the camera in front of the page can do; a zero range means the control does not exist on it. */
data class CameraCaps(val zoomMin: Float = 0f, val zoomMax: Float = 0f, val torch: Boolean = false, val exposureMin: Float = 0f, val exposureMax: Float = 0f)

/** A finished recording or picture. */
data class Shot(val bytes: ByteArray, val mime: String)

/** The capture seam of the shared screens. The browser's is getUserMedia and MediaRecorder; the APK captures through CameraX. */
interface CameraBackend {
    /** Opens the camera; an empty answer is success, otherwise why it failed. */
    suspend fun start(front: Boolean, audio: Boolean): String
    fun stop()

    @Composable
    fun Preview(modifier: Modifier, grid: Boolean, mirror: Boolean)

    fun caps(): CameraCaps
    fun apply(constraint: String, value: Float)
    suspend fun photo(quality: Float, mirror: Boolean): Shot?
    fun startRecording(bitsPerSecond: Int): Boolean
    suspend fun stopRecording(): Shot?

    /** The text of a barcode in view; null when there is none, or an explanation starting with "!" when this platform cannot scan. */
    suspend fun scan(): String?

    fun decode(bytes: ByteArray): ImageBitmap?
}
