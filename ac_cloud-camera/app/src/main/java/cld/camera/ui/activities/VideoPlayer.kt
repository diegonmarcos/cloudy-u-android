package cld.camera.ui.activities

import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import androidx.activity.OnBackPressedCallback
import cld.camera.shared.VideoChromeState
import cld.camera.shared.VideoControl
import cld.camera.shared.VideoEvents
import cld.camera.shared.videoChromeView
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import cld.camera.AutoFinishOnSleep
import cld.camera.R
import cld.camera.databinding.VideoPlayerBinding
import cld.camera.util.getParcelableExtra
import kotlin.concurrent.thread


class VideoPlayer : AppCompatActivity() {

    companion object {
        const val TAG = "VideoPlayer"
        const val IN_SECURE_MODE = "isInSecureMode"
        const val VIDEO_URI = "videoUri"
    }

    private lateinit var binding: VideoPlayerBinding

    private val autoFinisher = AutoFinishOnSleep(this)

    private var isSecureMode = false

    private val chrome = VideoChromeState()

    /** Back takes the controls down before it leaves the player. */
    private val hideControls = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = chrome.hide()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
        windowInsetsController.isAppearanceLightStatusBars = false
        windowInsetsController.isAppearanceLightNavigationBars = false
        windowInsetsController.show(WindowInsetsCompat.Type.systemBars())

        val intent = this.intent

        isSecureMode = intent.getBooleanExtra(IN_SECURE_MODE, false)

        if (isSecureMode) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            autoFinisher.start()
        }

        binding = VideoPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        supportActionBar?.let {
            it.setBackgroundDrawable(ColorDrawable(ContextCompat.getColor(this, R.color.appbar)))
            it.setDisplayShowTitleEnabled(false)
            it.setDisplayHomeAsUpEnabled(true)
        }

        val uri = getParcelableExtra<Uri>(intent, VIDEO_URI)!!

        val videoView = binding.videoPlayer

        // #2490 the controls and the shade are the shared VideoChrome, over the VideoView
        binding.root.addView(
            videoChromeView(
                this, chrome, VideoViewControl(videoView),
                getString(R.string.video_play), getString(R.string.video_pause),
                getString(R.string.video_rewind), getString(R.string.video_forward),
                ContextCompat.getColor(this, R.color.appbar),
                VideoEvents(
                    shown = {
                        showActionBar()
                        windowInsetsController.show(WindowInsetsCompat.Type.systemBars())
                        hideControls.isEnabled = true
                    },
                    hidden = {
                        hideActionBar()
                        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
                        hideControls.isEnabled = false
                    },
                ),
            )
        )
        onBackPressedDispatcher.addCallback(this, hideControls)

        supportActionBar?.setBackgroundDrawable(null)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars())
            chrome.topInset = systemBars.top
            chrome.bottomInset = systemBars.bottom
            insets
        }

        thread {
            var hasAudio = true
            try {
                MediaMetadataRetriever().use {
                    it.setDataSource(this, uri)
                    hasAudio = it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null
                }
            } catch (e: Exception) {
                Log.d(TAG, "", e)
            }

            mainExecutor.execute {
                if (lifecycle.currentState == Lifecycle.State.DESTROYED) {
                    return@execute
                }

                val audioFocus = if (hasAudio) AudioManager.AUDIOFOCUS_GAIN else AudioManager.AUDIOFOCUS_NONE
                videoView.setAudioFocusRequest(audioFocus)

                videoView.setOnPreparedListener { _ ->
                    if (lifecycle.currentState == Lifecycle.State.RESUMED) {
                        videoView.start()
                    }

                    showActionBar()
                    chrome.ready = true
                    chrome.show(0)
                }

                playVideo(videoView, uri)
            }
        }
    }

    // When the media service dies during setup, VideoView lets prepareAsync()'s
    // IllegalStateException escape instead of routing it to its error dialog
    internal fun playVideo(videoView: VideoView, uri: Uri) {
        try {
            videoView.setVideoURI(uri)
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Unable to play video", e)
            Toast.makeText(applicationContext, R.string.unable_to_play_video, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onResume() {
        super.onResume()
        showActionBar()
    }

    private fun hideActionBar() {
        supportActionBar?.hide()
        chrome.shaded = false
    }

    private fun showActionBar() {
        supportActionBar?.show()
        chrome.shaded = true
    }

    // The keys a media controller answers: a headset or a keyboard plays and pauses
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val video = binding.videoPlayer
        if (!chrome.ready) return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE ->
                if (video.isPlaying) video.pause() else video.start()
            KeyEvent.KEYCODE_MEDIA_PLAY -> video.start()
            KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_PAUSE -> video.pause()
            else -> return super.onKeyDown(keyCode, event)
        }
        chrome.show()
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isSecureMode) {
            this.autoFinisher.stop()
        }
    }
}

/** The VideoView as the shared controls see it. */
private class VideoViewControl(private val video: VideoView) : VideoControl {
    override val position get() = video.currentPosition
    override val duration get() = video.duration.coerceAtLeast(0)
    override val buffered get() = video.bufferPercentage
    override val playing get() = video.isPlaying
    override val canPause get() = video.canPause()
    override val canRewind get() = video.canSeekBackward()
    override val canForward get() = video.canSeekForward()
    override fun play() = video.start()
    override fun pause() = video.pause()
    override fun seekTo(ms: Int) = video.seekTo(ms)
}
