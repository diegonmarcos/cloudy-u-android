package com.diegonmarcos.cloudinbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.fleet.platform.FleetClock
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement

/*
 * #2498 voice calls between two phones on the mesh. The signalling is Matrix's (m.call.*, version 1) in a direct room, sealed like
 * any other event when the room is encrypted; the sound is WebRTC behind [CallMedia]. There is no ICE server, STUN or TURN: the two
 * phones offer their own addresses only, so a call connects when both are on the mesh (or on one network).
 */

private const val LIFETIME_MS = 60_000L
private const val CONNECT_MS = 30_000L
private const val NEVER = Long.MAX_VALUE
private const val NO_MICROPHONE = "A call needs the microphone: grant it on the Permissions page, then try again."

/** One address a phone offers, as Matrix carries it. */
data class Candidate(val sdp: String, val mid: String, val line: Int)

enum class Link { CONNECTED, FAILED }

/** The voice link of one call. */
interface CallMedia {
    suspend fun offer(): String
    suspend fun answer(offer: String): String
    suspend fun accept(answer: String)
    fun add(candidate: Candidate)
    fun mute(on: Boolean)
    fun speaker(on: Boolean)
    fun close()
}

/** This device's end of a call. None on the web. */
interface CallDoor {
    /** Whether the microphone may be used; when it may not, the person is taken to where it is granted. */
    suspend fun microphone(): Boolean
    fun open(candidate: (Candidate) -> Unit, link: (Link) -> Unit): CallMedia

    /** Rings for an incoming call and keeps a live one running in the foreground; null ends both. */
    fun show(call: Call?)
}

/** One m.call event of a direct room. [mine]: sent by this account; [age]: how old the server said it was, in ms. */
data class CallEvent(val room: String, val id: String, val type: String, val mine: Boolean, val age: Long, val content: JsonElement)

/** The account the calls are signalled through. */
interface CallLine {
    suspend fun sync()
    fun callEvents(): List<CallEvent>
    suspend fun sendEvent(roomId: String, type: String, content: String)
    fun roomName(roomId: String): String
}

enum class CallPhase(val label: String) { DIALING("Calling"), RINGING("Incoming call"), CONNECTING("Connecting"), CONNECTED("In call") }

data class Call(
    val id: String,
    val room: String,
    val name: String,
    val incoming: Boolean,
    val phase: CallPhase,
    val muted: Boolean = false,
    val speaker: Boolean = false,
)

private fun randomId(): String = (1..16).map { "abcdefghijklmnopqrstuvwxyz0123456789"[Random.nextInt(36)] }.joinToString("")

/** The one call of this install: at most one at a time, and a second caller is told this phone is busy. */
class Calls(
    private val door: CallDoor,
    private val scope: CoroutineScope,
    private val every: Long = 1_000L,
    private val now: () -> Long = FleetClock::nowMs,
    private val newId: () -> String = ::randomId,
) {
    var line: () -> CallLine? = { null }
    var call by mutableStateOf<Call?>(null)
        private set
    var problem by mutableStateOf("")

    private val party = newId()
    private val turn = Mutex()
    private var media: CallMedia? = null
    private var offer = ""
    private var partner = ""
    private var deadline = NEVER
    private var watching: Job? = null
    private val remote = mutableListOf<Pair<String, Candidate>>()
    private val local = Channel<Candidate>(Channel.UNLIMITED)
    private val seen = mutableSetOf<String>()

    private fun set(next: Call?) {
        call = next
        door.show(next)
    }

    /** Calls the other member of [room]. */
    suspend fun start(room: String, name: String) = turn.withLock {
        if (call != null) return@withLock
        problem = ""
        if (!door.microphone()) {
            problem = NO_MICROPHONE
            return@withLock
        }
        val id = newId()
        set(Call(id, room, name, incoming = false, phase = CallPhase.DIALING))
        deadline = now() + LIFETIME_MS
        guarded {
            val sdp = open(id).offer()
            send(room, id, "m.call.invite", "lifetime" to LIFETIME_MS, "offer" to mapOf("type" to "offer", "sdp" to sdp))
        }
        watch()
    }

    suspend fun answer() = turn.withLock {
        val c = call?.takeIf { it.phase == CallPhase.RINGING } ?: return@withLock
        if (!door.microphone()) {
            problem = NO_MICROPHONE
            return@withLock
        }
        set(c.copy(phase = CallPhase.CONNECTING))
        deadline = now() + CONNECT_MS
        guarded {
            val link = open(c.id)
            val sdp = link.answer(offer)
            send(c.room, c.id, "m.call.answer", "answer" to mapOf("type" to "answer", "sdp" to sdp))
            addHeld(link)
        }
    }

    /** Ends the call, or declines one that still rings. */
    suspend fun hangup() = turn.withLock {
        val c = call ?: return@withLock
        over(c, if (c.phase == CallPhase.RINGING) "m.call.reject" else "m.call.hangup", "user_hangup")
    }

    fun mute() {
        val c = call ?: return
        media?.mute(!c.muted)
        set(c.copy(muted = !c.muted))
    }

    fun speaker() {
        val c = call ?: return
        media?.speaker(!c.speaker)
        set(c.copy(speaker = !c.speaker))
    }

    /** Reads what the last sync brought. */
    suspend fun take() = turn.withLock {
        val events = line()?.callEvents().orEmpty().filter { seen.add(it.room + " " + it.content["party_id"].str + " " + it.type + " " + it.content) }
        val ended = events.filter { it.type == "m.call.hangup" || it.type == "m.call.reject" || it.type == "m.call.answer" }
            .map { it.content["call_id"].str }.toSet()
        events.forEach { handle(it, ended) }
    }

    /** A push said something arrived: look now, not at the next turn. */
    fun wake() {
        scope.launch {
            sync()
            take()
        }
    }

    /** One turn of a live call: the addresses found since, what the other side sent, and the time limits. */
    internal suspend fun tick() {
        turn.withLock { sendCandidates() }
        sync()
        take()
        turn.withLock {
            val c = call ?: return@withLock
            if (now() <= deadline) return@withLock
            if (c.phase == CallPhase.DIALING) {
                problem = c.name + " did not answer."
                over(c, "m.call.hangup", "invite_timeout")
            } else if (c.phase == CallPhase.RINGING) {
                end()
            } else {
                failed(c)
            }
        }
    }

    private suspend fun sync() {
        try {
            line()?.sync()
        } catch (e: ApiError) {
            // The list's own refresh shows what is wrong with the server; a live call goes on over its own link.
            if (call?.phase != CallPhase.CONNECTED) problem = e.message.orEmpty()
        }
    }

    private fun watch() {
        if (watching?.isActive == true) return
        watching = scope.launch {
            while (call != null) {
                delay(every)
                tick()
            }
        }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: ApiError) {
            problem = "The call failed: " + e.message.orEmpty()
            end()
        }
    }

    private fun open(id: String): CallMedia = door.open(
        { if (call?.id == id) local.trySend(it) },
        { state -> scope.launch { turn.withLock { linked(id, state) } } },
    ).also { media = it }

    private suspend fun linked(id: String, state: Link) {
        val c = call?.takeIf { it.id == id } ?: return
        if (state == Link.CONNECTED) {
            deadline = NEVER
            set(c.copy(phase = CallPhase.CONNECTED))
        } else {
            failed(c)
        }
    }

    private suspend fun failed(c: Call) {
        problem = "The call did not connect: both phones must be on the mesh."
        over(c, "m.call.hangup", "ice_failed")
    }

    /** Ends here first, then tells the other side. */
    private suspend fun over(c: Call, type: String, reason: String) {
        end()
        tell(c.room, c.id, type, reason)
    }

    private suspend fun tell(room: String, id: String, type: String, reason: String) {
        try {
            if (type == "m.call.reject") send(room, id, type) else send(room, id, type, "reason" to reason)
        } catch (e: ApiError) {
            problem = "The other side was not told the call ended: " + e.message.orEmpty()
        }
    }

    private fun end() {
        media?.close()
        media = null
        partner = ""
        offer = ""
        deadline = NEVER
        remote.clear()
        while (local.tryReceive().isSuccess) Unit
        set(null)
    }

    private suspend fun send(room: String, id: String, type: String, vararg more: Pair<String, Any?>) {
        val line = line() ?: throw ApiError(-1, "no Matrix account")
        line.sendEvent(room, type, json("call_id" to id, "party_id" to party, "version" to "1", *more))
    }

    private suspend fun sendCandidates() {
        val c = call ?: return
        val found = generateSequence { local.tryReceive().getOrNull() }.toList()
        if (found.isEmpty()) return
        guarded {
            send(c.room, c.id, "m.call.candidates", "candidates" to found.map { mapOf("candidate" to it.sdp, "sdpMid" to it.mid, "sdpMLineIndex" to it.line) })
        }
    }

    private fun addHeld(link: CallMedia) {
        remote.filter { it.first == partner }.forEach { link.add(it.second) }
        remote.clear()
    }

    private fun ring(e: CallEvent, id: String) {
        partner = e.content["party_id"].str
        offer = e.content["offer"]["sdp"].str
        deadline = now() + e.content["lifetime"].long - e.age
        problem = ""
        set(Call(id, e.room, line()?.roomName(e.room).orEmpty(), incoming = true, phase = CallPhase.RINGING))
        watch()
    }

    private suspend fun handle(e: CallEvent, ended: Set<String>) {
        val id = e.content["call_id"].str
        val from = e.content["party_id"].str
        if (from == party || id.isEmpty()) return
        val c = call
        when (e.type) {
            "m.call.invite" -> {
                // This account calling from another device, an invite that ran out, or a call that is already over.
                if (e.mine || e.age >= e.content["lifetime"].long || id in ended || c?.id == id) return
                if (c == null) {
                    ring(e, id)
                } else if (c.phase == CallPhase.DIALING && c.room == e.room && id < c.id) {
                    // Both called at once: the call with the smaller id is the one kept, on both sides.
                    over(c, "m.call.hangup", "replaced")
                    ring(e, id)
                } else {
                    tell(e.room, id, "m.call.reject", "user_busy")
                }
            }
            "m.call.candidates" -> if (c?.id == id) {
                val found = e.content["candidates"].arr.map { Candidate(it["candidate"].str, it["sdpMid"].str, it["sdpMLineIndex"].long.toInt()) }
                val link = media
                if (link != null && from == partner && c.phase != CallPhase.DIALING) found.forEach { link.add(it) }
                else found.forEach { remote.add(from to it) }
            }
            "m.call.answer" -> if (c?.id == id) {
                if (c.incoming) {
                    if (e.mine && c.phase == CallPhase.RINGING) end()
                } else if (c.phase == CallPhase.DIALING) {
                    val link = media ?: return
                    partner = from
                    set(c.copy(phase = CallPhase.CONNECTING))
                    deadline = now() + CONNECT_MS
                    guarded {
                        link.accept(e.content["answer"]["sdp"].str)
                        send(c.room, id, "m.call.select_answer", "selected_party_id" to from)
                        addHeld(link)
                    }
                }
            }
            "m.call.select_answer" -> if (c?.id == id && c.incoming && e.content["selected_party_id"].str != party) end()
            "m.call.hangup", "m.call.reject" -> if (c?.id == id) {
                val theirs = if (c.incoming) from == partner || e.mine else partner.isEmpty() || from == partner
                if (!theirs) return
                if (e.type == "m.call.reject" && !c.incoming) problem = c.name + " declined."
                end()
            }
        }
    }
}
