package com.diegonmarcos.fleet.terminalweb

import com.diegonmarcos.fleet.terminalpages.runTerminalWeb

// nix is the one thing the browser cannot run: it needs the phone's processes and its own store
private val NIX = listOf("nix", "nix-build", "nix-channel", "nix-collect-garbage", "nix-env", "nix-instantiate", "nix-shell", "nix-store", "nix-on-droid")

fun main() = runTerminalWeb(NIX.associateWith { "$it: nix itself needs the phone: its store and builds run in the Android app." })
