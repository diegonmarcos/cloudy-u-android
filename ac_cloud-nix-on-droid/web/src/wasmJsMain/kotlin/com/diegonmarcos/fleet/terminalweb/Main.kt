package com.diegonmarcos.fleet.terminalweb

import com.diegonmarcos.fleet.terminalpages.runTerminalWeb

fun main() = runTerminalWeb(PHONE_COMMANDS.associateWith { "$it: nix itself needs the phone: its store and builds run in the Android app." })
