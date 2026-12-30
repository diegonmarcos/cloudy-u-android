package cld.camera.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetFile
import com.diegonmarcos.fleet.platform.PickedFile

private const val DIR = "captures"

/** The settings and the gallery, kept by the platform (a browser: localStorage and its private file system). */
class CameraState(private val platform: AppPlatform) {
    private val kv = platform.kv("camera")
    val actions = platform.actions
    var front by mutableStateOf(kv.getBoolean("front", false))
        private set
    var grid by mutableStateOf(kv.getBoolean("grid", false))
        private set
    var mirror by mutableStateOf(kv.getBoolean("mirror", true))
        private set
    var audio by mutableStateOf(kv.getBoolean("audio", true))
        private set
    var timer by mutableStateOf(kv.getInt("timer", 0))
        private set
    var quality by mutableStateOf(kv.getInt("quality", 92))
        private set
    var videoMbps by mutableStateOf(kv.getInt("video_mbps", 8))
        private set
    var preview by mutableStateOf(kv.getBoolean("preview_after", false))
        private set
    val captures = mutableStateListOf<FleetFile>()

    fun flip() { front = !front; kv.putBoolean("front", front) }
    fun toggleGrid() { grid = !grid; kv.putBoolean("grid", grid) }
    fun toggleMirror() { mirror = !mirror; kv.putBoolean("mirror", mirror) }
    fun toggleAudio() { audio = !audio; kv.putBoolean("audio", audio) }
    fun togglePreview() { preview = !preview; kv.putBoolean("preview_after", preview) }
    fun cycleTimer() { timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 }; kv.putInt("timer", timer) }
    fun cycleQuality() { quality = when (quality) { 92 -> 100; 100 -> 80; else -> 92 }; kv.putInt("quality", quality) }
    fun cycleVideo() { videoMbps = when (videoMbps) { 8 -> 16; 16 -> 3; else -> 8 }; kv.putInt("video_mbps", videoMbps) }

    suspend fun reload() {
        val found = platform.files.list(DIR).filter { !it.directory }.sortedByDescending { it.path.substringAfterLast('/') }
        captures.clear()
        captures.addAll(found)
    }

    suspend fun save(shot: Shot): String {
        val video = shot.mime.startsWith("video")
        val ext = if (!video) "jpg" else if ("mp4" in shot.mime) "mp4" else "webm"
        val name = (if (video) "VID_" else "IMG_") + FleetClock.compactStamp(FleetClock.nowMs()) + "_" + (FleetClock.nowMs() % 1000) + "." + ext
        platform.files.write("$DIR/$name", shot.bytes)
        reload()
        return name
    }

    suspend fun read(name: String): ByteArray? = platform.files.read("$DIR/$name")

    suspend fun delete(name: String) {
        platform.files.delete("$DIR/$name")
        reload()
    }

    suspend fun download(name: String) {
        val bytes = read(name) ?: return
        val mime = if (name.endsWith(".jpg")) "image/jpeg" else if (name.endsWith(".mp4")) "video/mp4" else "video/webm"
        platform.files.export(PickedFile(name, mime, bytes))
    }
}
