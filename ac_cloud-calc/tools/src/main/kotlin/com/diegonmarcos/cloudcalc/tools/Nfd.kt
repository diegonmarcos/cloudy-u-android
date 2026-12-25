package com.diegonmarcos.cloudcalc.tools

import java.text.Normalizer

/** Canonical decomposition, so a search can drop accents. The browser twin is src/wasmJsMain. */
internal fun nfd(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)
