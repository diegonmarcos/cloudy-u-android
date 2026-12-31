package com.diegonmarcos.cloudinbox

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule

/** #2498 one call's voice over WebRTC. No ICE server is configured: only the phone's own addresses, the mesh one among them. */
internal class WebRtcMedia(context: Context, private val candidate: (Candidate) -> Unit, private val link: (Link) -> Unit) : CallMedia {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        ).build()
    private val device = JavaAudioDeviceModule.builder(context.applicationContext).createAudioDeviceModule()
    private val factory: PeerConnectionFactory
    private val peer: PeerConnection
    private val voice: AudioTrack
    private var closed = false

    init {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions())
        factory = PeerConnectionFactory.builder().setAudioDeviceModule(device).createPeerConnectionFactory()
        val config = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            // The mesh tunnel can come up during a call.
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        peer = factory.createPeerConnection(config, Events()) ?: throw ApiError(-1, "the phone refused to open a call")
        voice = factory.createAudioTrack("voice", factory.createAudioSource(MediaConstraints()))
        peer.addTrack(voice, listOf("call"))
        audio.requestAudioFocus(focus)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
    }

    private inner class Events : PeerConnection.Observer {
        override fun onIceCandidate(found: IceCandidate) = candidate(Candidate(found.sdp, found.sdpMid, found.sdpMLineIndex))
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            if (state == PeerConnection.PeerConnectionState.CONNECTED) link(Link.CONNECTED)
            if (state == PeerConnection.PeerConnectionState.FAILED) link(Link.FAILED)
        }

        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onIceCandidatesRemoved(removed: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    /** One SDP step of the library, which answers through callbacks. */
    private suspend fun step(start: (SdpObserver) -> Unit): SessionDescription? = suspendCoroutine { done ->
        start(object : SdpObserver {
            override fun onCreateSuccess(made: SessionDescription) = done.resume(made)
            override fun onSetSuccess() = done.resume(null)
            override fun onCreateFailure(why: String?) = done.resumeWithException(ApiError(-1, "the call description was refused"))
            override fun onSetFailure(why: String?) = done.resumeWithException(ApiError(-1, "the call description was refused"))
        })
    }

    private suspend fun local(create: (SdpObserver) -> Unit): String {
        val made = step(create) ?: throw ApiError(-1, "no call description was made")
        step { peer.setLocalDescription(it, made) }
        return made.description
    }

    private suspend fun remote(type: SessionDescription.Type, sdp: String) {
        step { peer.setRemoteDescription(it, SessionDescription(type, sdp)) }
    }

    override suspend fun offer(): String = local { peer.createOffer(it, MediaConstraints()) }

    override suspend fun answer(offer: String): String {
        remote(SessionDescription.Type.OFFER, offer)
        return local { peer.createAnswer(it, MediaConstraints()) }
    }

    override suspend fun accept(answer: String) = remote(SessionDescription.Type.ANSWER, answer)

    override fun add(candidate: Candidate) {
        peer.addIceCandidate(IceCandidate(candidate.mid, candidate.line, candidate.sdp))
    }

    override fun mute(on: Boolean) {
        voice.setEnabled(!on)
    }

    @Suppress("DEPRECATION")
    override fun speaker(on: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            audio.isSpeakerphoneOn = on
        } else if (on) {
            audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { audio.setCommunicationDevice(it) }
        } else {
            audio.clearCommunicationDevice()
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        speaker(false)
        peer.dispose()
        factory.dispose()
        device.release()
        audio.mode = AudioManager.MODE_NORMAL
        audio.abandonAudioFocusRequest(focus)
    }
}
