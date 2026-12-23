package com.diegonmarcos.superapp.updater

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2237 the unattended updater is held on the emulator only, and only without the adb marker. */
class EmulatorHoldTest {
    @Test fun `an emulator without the marker is held`() {
        for (hw in listOf("ranchu", "goldfish")) assertTrue(hw, EmulatorHold.held(hw) { false })
    }

    @Test fun `an emulator with the marker updates`() {
        for (hw in listOf("ranchu", "goldfish")) assertFalse(hw, EmulatorHold.held(hw) { true })
    }

    @Test fun `every other hardware updates, marker or not`() {
        for (hw in listOf("qcom", "exynos2400", "mt6893", "waydroid_x86_64", "redroid", "android_x86_64", "cutf_cvm", ""))
            for (marker in listOf(false, true)) assertFalse("$hw marker=$marker", EmulatorHold.held(hw) { marker })
    }
}
