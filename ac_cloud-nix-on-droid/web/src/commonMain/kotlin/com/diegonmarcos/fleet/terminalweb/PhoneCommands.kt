package com.diegonmarcos.fleet.terminalweb

/** #2490 the nix commands, the one thing the web shell cannot run: they need the phone's processes and nix's own store. */
val PHONE_COMMANDS = listOf("nix", "nix-build", "nix-channel", "nix-collect-garbage", "nix-env", "nix-instantiate", "nix-on-droid", "nix-shell", "nix-store")
