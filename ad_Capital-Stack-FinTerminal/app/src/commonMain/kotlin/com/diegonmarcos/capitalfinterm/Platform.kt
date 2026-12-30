package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.ui.fin.FinFontSet
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.KvStore

/* What the shared screens ask of the platform they run on. */

/** A data file the APK packs as an asset; on the web, one of the page's documents. */
expect fun platformAssetText(ctx: FleetContext, name: String): String

/** The last central-bank refresh saved on this device, null when there is none. */
expect fun platformCbCached(ctx: FleetContext): String?

/** Fetches the central-bank series from their sources; throws when none answers. */
expect fun platformCbRefresh(ctx: FleetContext, decl: CbDecl): CbSnapshot

/** What the page says when a refresh fails. */
expect fun platformCbFailNote(decl: CbDecl): String

/** The provider keys' store. */
expect fun platformSecretBox(ctx: FleetContext): SecretBox

/** The holdings list. */
expect fun platformHoldings(ctx: FleetContext): KvStore

/** A cache threads may share (the web has one thread). */
expect fun <K : Any, V : Any> platformCache(): MutableMap<K, V>

/** The terminal's fonts. */
expect fun platformFinFonts(): FinFontSet
