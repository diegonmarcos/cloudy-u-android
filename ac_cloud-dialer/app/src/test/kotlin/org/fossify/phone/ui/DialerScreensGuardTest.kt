package org.fossify.phone.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2102 one design language on Home, Keypad and the SIM pages: the action buttons are the shared round button, colours come from the theme tokens
 * (ThemeColors), no monospace, no raw Material buttons.
 */
class DialerScreensGuardTest {
    private val k = "src/main/kotlin/org/fossify/phone/"
    private fun text(rel: String) = File(k + rel).readText()
    private val screens = listOf("nav/KeypadPage.kt", "nav/WhatsAppBlock.kt", "sim/SimQrCard.kt", "sim/SimConsolePage.kt", "sim/SimConsoleUi.kt", "perms/DialerAskActivity.kt", "ui/DialerRoundButton.kt")

    @Test fun noHardCodedColours() {
        for (f in screens.filter { it != "sim/SimConsoleUi.kt" }) {   // SimConsoleUi holds the status-chip palette (SimUi.chipColor), not a screen surface
            val t = text(f)
            assertTrue("$f has a hard-coded colour", !Regex("Color\\(0x|Color\\.(Red|Green|Blue|Gray|Black|Yellow|Cyan|Magenta)|parseColor").containsMatchIn(t))
        }
        // the one allowed literal: a QR is printed black on white so it scans
        assertTrue(text("sim/SimQrCard.kt").lines().filter { "Color.White" in it }.all { "QrSlot" in it || "background(Color.White)" in it })
    }

    @Test fun noMonospace() {
        for (f in screens) assertTrue("$f uses a monospace font", !Regex("Monospace|mono\\s*=\\s*true").containsMatchIn(text(f)))
    }

    @Test fun actionsAreTheSharedRoundButton() {
        val wa = text("nav/WhatsAppBlock.kt")
        for (label in listOf("WhatsApp", "Share", "Copy link", "Shortcut", "Save", "Paste", "Clear", "SMS")) assertTrue("round button $label", "DialerRoundButton(" in wa && "\"$label\"" in wa)
        val qr = text("sim/SimQrCard.kt")
        for (label in listOf("Share", "Copy vCard", "Save image")) assertTrue("round button $label", "\"$label\"" in qr && "DialerRoundButton(" in qr)
        for (f in listOf("nav/KeypadPage.kt", "nav/WhatsAppBlock.kt", "sim/SimQrCard.kt"))
            assertTrue("$f uses a raw Material button", !Regex("(?<![A-Za-z])(Button|OutlinedButton|TextButton|IconButton|FilledTonalButton)\\(").containsMatchIn(text(f)))
        val pad = text("nav/KeypadPage.kt")
        assertTrue("the keypad draws its own call / chat / sms circles again", listOf("Icons.Filled.Call", "Icons.Filled.Chat", "Icons.Filled.Sms").none { it in pad })
        assertTrue(text("ui/DialerRoundButton.kt").contains("c.tabStrip") && text("ui/DialerRoundButton.kt").contains("c.accent"))
    }

    @Test fun theKeypadHasADigitsDisplayWithTheCountryChipAndTheSpeedDialAction() {
        val pad = text("nav/KeypadPage.kt")
        assertTrue("TAG_DISPLAY" in pad && "WaCountryChip(" in pad && "Backspace" in pad && "\"Speed dial\"" in pad)
        assertTrue("Full dialpad floating link is back", "TextButton" !in pad)
    }

    @Test fun theCountryDefaultNeverNamesGb() {
        val wa = text("nav/WhatsAppBlock.kt")
        assertTrue("simCountryIso" in wa && "networkCountryIso" in wa && "pickIso" in wa)
        assertTrue("\"GB\"" !in wa)
    }

    @Test fun homeAndKeypadShareOneWhatsAppComponent() {
        assertTrue(text("nav/KeypadPage.kt").contains("WhatsAppBlock(") && text("fragments/HomeFragment.kt").contains("WhatsAppBlock("))
        assertTrue(text("fragments/HomeFragment.kt").contains("SimQrCards("))
    }
}
