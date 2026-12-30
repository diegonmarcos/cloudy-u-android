package com.diegonmarcos.fleet.terminalweb

import com.diegonmarcos.fleet.terminalpages.runTerminalWeb

fun main() = runTerminalWeb(PHONE_COMMANDS.associateWith { "$it: Termux packages need the phone: they install into the Android app." })
