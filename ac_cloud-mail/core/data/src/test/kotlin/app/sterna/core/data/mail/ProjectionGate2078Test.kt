package app.sterna.core.data.mail

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * #2078 the 1 s projection keeps its clock and costs one core call when the store did not change. The core is a fake with a change
 * counter and a per-mailbox last-write seq; "Room" is the version each mailbox was last projected at.
 *
 * Planted defects that turn it red (test/mutations-2078.json): the gate always answers "changed" (`gate-always-changed`); the dirty
 * filter removed, so a changed store projects every mailbox (`gate-dirty-filter-removed`).
 */
class ProjectionGate2078Test {
    private class FakeCore : ProjectionGatePort {
        var seq = 0L
        val lastWrite = HashMap<String, Long>()
        val version = HashMap<String, Int>()
        var tokenCalls = 0
        var dirtyCalls = 0

        fun write(mailbox: String) {
            seq++
            lastWrite[mailbox] = seq
            version[mailbox] = (version[mailbox] ?: 0) + 1
        }

        override suspend fun changeToken(): Long { tokenCalls++; return seq }
        override suspend fun dirtyMailboxes(localAccountId: String, sinceSeq: Long): Pair<Set<String>, Long> {
            dirtyCalls++
            return lastWrite.filterValues { it > sinceSeq }.keys to seq
        }
    }

    private class FakeRoom { val projected = HashMap<String, Int>(); var calls = 0; var reconciles = 0 }

    private suspend fun tick(gate: ProjectionGate, core: FakeCore, room: FakeRoom, asked: List<String>, mismatch: (String) -> Boolean = { false }): ProjectionGate.Decision {
        val d = gate.decide("acc", asked)
        for (mb in d.project) {
            room.calls++
            if (mb in d.reconcile) room.reconciles++
            room.projected[mb] = core.version[mb] ?: 0
            gate.projected("acc", mb, d, mismatch(mb))
        }
        return d
    }

    private val boxes = listOf("inbox", "archive", "trash", "lbl")

    @Test fun `an unchanged store costs one core call and no Room call`() = runTest {
        val core = FakeCore(); val room = FakeRoom(); val gate = ProjectionGate(core)
        core.write("inbox"); core.write("archive")
        tick(gate, core, room, boxes) // the first tick projects every asked mailbox, reconciling
        assertEquals(boxes.size, room.calls)
        val calls = room.calls
        core.tokenCalls = 0; core.dirtyCalls = 0
        repeat(5) {
            val d = tick(gate, core, room, boxes)
            assertTrue(d.skipped)
        }
        assertEquals("Room is not touched by an idle tick", calls, room.calls)
        assertEquals("one change-token read per idle tick", 5, core.tokenCalls)
        assertEquals("and no dirty-mailbox read", 0, core.dirtyCalls)
    }

    @Test fun `one dirty mailbox projects only that mailbox, without the reconcile`() = runTest {
        val core = FakeCore(); val room = FakeRoom(); val gate = ProjectionGate(core)
        tick(gate, core, room, boxes)
        val calls = room.calls; val reconciles = room.reconciles
        core.write("archive")
        val d = tick(gate, core, room, boxes)
        assertEquals(listOf("archive"), d.project)
        assertEquals(calls + 1, room.calls)
        assertEquals("the 1 s path never reconciles", reconciles, room.reconciles)
        assertEquals(1, core.version["archive"])
        assertEquals(1, room.projected["archive"])
    }

    @Test fun `the reconcile runs once at start, on request, and once a minute while a mismatch persists`() = runTest {
        var now = 0L
        val core = FakeCore(); val room = FakeRoom(); val gate = ProjectionGate(core) { now }
        core.write("inbox")
        tick(gate, core, room, listOf("inbox")) { true } // a mismatch the reconcile could not heal
        assertEquals(1, room.reconciles)
        now += 30_000
        tick(gate, core, room, listOf("inbox")) { true }
        assertEquals("not again within the minute", 1, room.reconciles)
        now += 31_000
        tick(gate, core, room, listOf("inbox")) { true }
        assertEquals("the backstop after a minute", 2, room.reconciles)
        tick(gate, core, room, listOf("inbox")) // the mismatch healed at that reconcile: no more
        gate.requestReconcile("acc")
        tick(gate, core, room, listOf("inbox"))
        assertEquals("a sync pass that changed rows asks for it", 3, room.reconciles)
        gate.requestReconcileAll()
        tick(gate, core, room, listOf("inbox"))
        assertEquals("Check now and Start fetch ask for it in every account", 4, room.reconciles)
    }

    @Test fun `gated and ungated runs end in equal Room rows over random histories`() = runTest {
        for (seed in 1L..40L) {
            val r = Random(seed)
            val core = FakeCore(); val gated = FakeRoom(); val ungated = FakeRoom(); val gate = ProjectionGate(core)
            repeat(60) {
                repeat(r.nextInt(3)) { core.write(boxes[r.nextInt(boxes.size)]) }
                val asked = boxes.filter { r.nextInt(3) != 0 }.ifEmpty { listOf("inbox") }
                tick(gate, core, gated, asked)
                for (mb in asked) ungated.projected[mb] = core.version[mb] ?: 0 // the old way: every asked mailbox, every tick
                for (mb in asked) assertEquals("seed $seed, $mb", ungated.projected[mb], gated.projected[mb])
            }
        }
    }

    @Test fun `a mailbox asked for the first time is projected even when the store did not change`() = runTest {
        val core = FakeCore(); val room = FakeRoom(); val gate = ProjectionGate(core)
        core.write("inbox")
        tick(gate, core, room, listOf("inbox"))
        val d = tick(gate, core, room, listOf("inbox", "trash"))
        assertEquals(listOf("trash"), d.project)
    }
}
