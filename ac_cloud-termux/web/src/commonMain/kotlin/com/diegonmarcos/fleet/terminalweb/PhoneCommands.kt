package com.diegonmarcos.fleet.terminalweb

/** #2490 the Termux commands the web shell cannot run: they install into the phone's userland. */
val PHONE_COMMANDS = listOf("apt", "apt-get", "dpkg", "pkg", "termux-change-repo", "termux-setup-storage")
