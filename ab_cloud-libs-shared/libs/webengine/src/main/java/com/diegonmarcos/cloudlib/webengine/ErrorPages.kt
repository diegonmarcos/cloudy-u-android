package com.diegonmarcos.cloudlib.webengine

/** #2359 the fleet's two hand-written error pages, moved here unchanged from the SuperApp's WebPageFragment and Cloud Browser. */
object ErrorPages {
    /** The blank-page replacement. Names the host, the likely cause and the one thing the user can do about it. */
    fun loadError(host: String, detail: String?, publicHost: Boolean): String = """
        <html><head><meta name="viewport" content="width=device-width,initial-scale=1"></head>
        <body style="margin:0;padding:24px;background:#12101a;color:#e9d8fd;
                     font-family:monospace;line-height:1.6">
          <h3 style="margin:0 0 12px">Could not load $host</h3>
          <p style="color:#b9a8d0;margin:0 0 12px">${detail.orEmpty()}</p>
          <p style="color:#b9a8d0;margin:0">${if (publicHost)
              "You look to be offline, or the site did not answer. Pull down to try again."
          else
              """This page is served on the WireGuard
          mesh only — it answers nothing at the public edge. Check the tunnel is
          up (Configs &rarr; WireGuard) and reopen."""}</p>
        </body></html>
    """.trimIndent()

    /** The page shown when a tab keeps killing its renderer: never a blank or black view. */
    fun rendererStopped(host: String): String =
        "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><body style='font-family:sans-serif;background:#1A0033;color:#fff;padding:24px'>" +
            "<h2>This page keeps stopping</h2><p>The page on <b>" + host.replace("<", "").replace("&", "") +
            "</b> made the browser's renderer stop several times in a minute, so it was not loaded again.</p><p>Pull down or use Reload to try once more.</p>"
}
