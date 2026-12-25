package com.diegonmarcos.cloudcalc.tools

/** Canonical decomposition, so a search can drop accents: the browser's String.normalize. */
internal fun nfd(s: String): String = js("s.normalize('NFD')")
