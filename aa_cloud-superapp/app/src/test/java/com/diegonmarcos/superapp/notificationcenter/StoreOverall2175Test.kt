package com.diegonmarcos.superapp.notificationcenter

import com.diegonmarcos.superapp.appstore.JobBoard
import com.diegonmarcos.superapp.appstore.StoreProgressCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2175 P1 the Store card's graphics are drawn from the card's own fields: overall download, overall install, status. */
class StoreOverall2175Test {
    private val MB = 1_000_000L

    private fun fields(rows: JobBoard, pending: Int = 0, running: Boolean = false) =
        StoreProgressCard.fields(rows.rows(), rows.overall(), emptyMap(), emptyList(), pendingN = pending, running = running)

    @Test fun `the three graphics come from the fields of a 15 app run`() {
        val b = JobBoard()
        (1..15).forEach { b.plan("p$it", "App$it", 10 * MB) }
        (1..5).forEach { b.download("p$it", 10 * MB, 10 * MB); b.settle("p$it"); b.phase("p$it", JobBoard.Phase.INSTALLING); b.done("p$it") }
        b.download("p6", 5 * MB, 10 * MB)
        val g = CardGraphic.storeOverall(fields(b).map { it.first to it.second }) as CardGraphic.Stack
        assertEquals("store", g.tag)
        val bars = g.items.map { it as CardGraphic.Bar }
        assertEquals(listOf("store", "store-install", "store-status"), bars.map { it.tag })
        // (i) 55 of 150 MB over ALL 15 apps, (ii) 5 of 15 installed, (iii) Updating
        assertEquals(55f / 150f, bars[0].segments.single().frac, 0.001f)
        assertEquals("55.0 MB downloaded", bars[0].left); assertEquals("95.0 MB left of 150.0 MB", bars[0].right)
        assertEquals(5f / 15f, bars[1].segments.single().frac, 0.001f)
        assertEquals("5 of 15 installed", bars[1].left); assertEquals("10 left", bars[1].right)
        assertEquals("Updating", bars[2].right)
        assertEquals(CardGraphic.AMBER, bars[2].segments.single().color)
        assertEquals(g, CardGraphic.decode(CardGraphic.encode(g)))   // the Notify card reads it back from the notification
    }

    @Test fun `idle the card keeps its status bar - Up to date green, Updates waiting grey`() {
        val up = CardGraphic.storeOverall(fields(JobBoard()).map { it.first to it.second }) as CardGraphic.Bar
        assertEquals("Up to date", up.right); assertEquals(CardGraphic.GREEN, up.segments.single().color)
        val wait = CardGraphic.storeOverall(fields(JobBoard(), pending = 13).map { it.first to it.second }) as CardGraphic.Bar
        assertEquals("Updates waiting", wait.right); assertEquals(CardGraphic.GREY, wait.segments.single().color)
    }

    @Test fun `a Store older than the card still gets its download bar from the Download field alone`() {
        val g = CardGraphic.storeOverall(listOf("Download" to "12 MB of 40 MB (12582912/41943040 B)"))
        assertNotNull(g); assertTrue(g is CardGraphic.Bar)
    }

    @Test fun `the collapsed card keeps the download bar and the status, the install bar is for the expanded card`() {
        val b = JobBoard().apply { plan("a", "A", 10 * MB) }
        val g = CardGraphic.storeOverall(fields(b).map { it.first to it.second }) as CardGraphic.Stack
        assertEquals(3, CardGraphicNotif.stackItems(g, collapsed = false).size)
        assertEquals(listOf("store", "store-status"), CardGraphicNotif.stackItems(g, collapsed = true).map { it.tag })
    }
}
