package com.termux.terminal

// terminal-emulator (Apache 2.0, see ac_cloud-termux/LICENSE.md), one copy for both terminals and for wasm (#2490).

/** What [TerminalEmulator] asks of its host. The Android TerminalSessionClient extends it. */
interface TerminalEmulatorClient {
    fun onTerminalCursorStateChange(state: Boolean)
    fun getTerminalCursorStyle(): Int?
    fun logError(tag: String?, message: String?)
    fun logWarn(tag: String?, message: String?)
}
