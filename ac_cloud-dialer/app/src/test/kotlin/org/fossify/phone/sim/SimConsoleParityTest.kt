package org.fossify.phone.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2102 field parity: the new console loses nothing of the previous SIM detail page (Detected rows, every declared field, usage, gestures). */
class SimConsoleParityTest {
    /** The Detected rows of the previous detail page, verbatim. */
    private val previousDetected = listOf(
        "Status", "Slot", "Type", "Carrier", "Display name", "MCC / MNC", "Country", "Number", "ICCID", "Subscription id", "EID",
        "Roaming", "Defaults", "Network type", "Signal",
    )
    private val previousGroups = listOf("line", "plan", "owner", "provider", "secrets", "notes")
    private val previousFields = listOf(
        "lineType", "number", "dataAllowance", "minutes", "sms", "roamingPlan", "monthlyPrice", "renewalDate", "plan", "planNotes",
        "ownerName", "ownerEmail", "provider", "providerSite", "providerPhone", "providerWhatsapp", "pin", "puk", "notes",
    )
    private val card = SimCard(0, 1, "Acme", "SIM 1", "214", "07", "es", "+34600000001", "89340711000012345", false, false, true, true, true, "LTE", 3)

    @Test fun everyPreviousDetectedRowIsStillThere() {
        assertEquals(previousDetected, SimFields.detected(card, SimManual()).map { it.label })
    }

    @Test fun everyDeclaredFieldAndGroupIsInASection() {
        for (active in listOf(true, false)) {
            val sections = SimConsole.sections(simSchema, active)
            assertEquals(previousGroups, simSchema.groups.map { it.id })
            assertTrue(previousGroups.all { g -> sections.any { it.id == g } })
            assertEquals(previousFields.sorted(), sections.flatMap { it.fieldIds }.sorted())
            assertTrue(sections.any { it.kind == SimConsole.DETECTED })
        }
        val titles = SimConsole.sections(simSchema, true).map { it.title }
        for (t in listOf("Detected", "Radio / Network", "Data / IP", "Line", "Plan", "Line owner", "Provider", "PIN & PUK", "Notes", "Usage")) assertTrue(t, t in titles)
    }

    @Test fun usageIsKeptForActiveProfilesAndLiveCardsOnlyForActiveOnes() {
        assertTrue(SimConsole.sections(simSchema, true).any { it.kind == SimConsole.USAGE })
        assertFalse(SimConsole.sections(simSchema, false).any { it.kind == SimConsole.USAGE })
    }

    @Test fun theGesturesOfThePreviousPageAreStillActions() {
        for (a in listOf("copy", "edit", "save", "cancel", "reveal", "copy-secret", "edit-secret")) assertTrue(a, a in SimConsole.ACTIONS)
        assertTrue("request-grant" in SimConsole.ACTIONS)
    }

    @Test fun secretsAreStillOnlyPinAndPuk() {
        assertEquals(setOf("pin", "puk"), simSchema.secretIds)
        assertEquals("PIN & PUK", SimConsole.title(simSchema.groups.first { it.id == "secrets" }))
    }

    @Test fun oneTabPerSimAfterTheAllPage() {
        val b = card.copy(slot = 1, subscriptionId = 2, displayName = "Work", iccid = "2")
        val off = card.copy(slot = -1, subscriptionId = null, active = false, embedded = true, displayName = "Travel", iccid = "3")
        val pages = SimTabs.pages("sims", "All", listOf(off, b, card))
        assertEquals(listOf("sims", "sim:" + SimFields.key(card), "sim:" + SimFields.key(b), "sim:" + SimFields.key(off)), pages.map { it.id })
        assertEquals("SIM 1 · SIM 1", pages[1].label)
        assertEquals("SIM 2 · Work", pages[2].label)
        assertEquals(SimFields.key(b), SimTabs.keyOf(pages[2].id))
        assertEquals(null, SimTabs.keyOf("sims"))
    }

    @Test fun everyNaStatesItsReason() {
        val none = SimPerms(phoneState = false, phoneNumbers = false, location = false)
        val some = SimPerms(phoneState = true, phoneNumbers = true, location = false)
        for (p in listOf(none, some)) for (r in SimLiveRows.radio(SimLive(), p) + SimLiveRows.data(SimLive(), p)) {
            if (r.heading) continue
            assertFalse("${r.label}: ${r.value}", r.value.startsWith("n/a") && !r.value.matches(Regex("n/a \\(.{8,}\\)")))
        }
        val rows = SimLiveRows.radio(SimLive(), some).associate { it.label to it.value }
        assertTrue(rows["Band"]!!.contains("Location"))
        assertTrue(SimLiveRows.radio(SimLive(), none).first { it.label == "RAT" }.value.contains("Phone state"))
    }

    @Test fun liveRowsCoverTheRequestedDataPoints() {
        val labels = (SimLiveRows.radio(SimLive(), SimPerms(true, true, true)) + SimLiveRows.data(SimLive(), SimPerms(true, true, true))).map { it.label }
        for (l in listOf("RAT", "NR mode", "Band", "PCI", "Cell id", "RSRP", "RSRQ", "SINR", "RSSI", "Signal", "ASU", "Timing advance", "Operator", "Operator numeric",
            "SIM operator", "Roaming", "Data state", "Data activity", "APN", "Interface", "IPv4", "IPv6", "DNS", "MTU", "Downlink estimate", "Uplink estimate", "Metered",
            "VoLTE setting", "VoWiFi setting", "IMS network up", "IMS registration")) assertTrue(l, l in labels)
    }

    @Test fun signalBarAndQuality() {
        assertEquals(1f, SimLiveRows.barFraction(4, null), 0f)
        assertEquals(0f, SimLiveRows.barFraction(null, null), 0f)
        assertEquals("Excellent", SimLiveRows.quality(-75)); assertEquals("Very poor", SimLiveRows.quality(-120))
        assertEquals("12.5 Mbit/s", SimLiveRows.kbps(12500))
    }
}
