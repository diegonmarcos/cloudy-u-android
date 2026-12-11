package com.diegonmarcos.cloudaccount.alerts

/**
 * #2091 P9 the alert outbox declaration, in source (NOT baked as BuildConfig base64: the runtime-data guard bans new baked data).
 * build.json::ui.fleet_alert stays the documented copy; test-fleet-alert-2091.sh (F4) pins the two equal, and F1 pins the codes and the path
 * to the server's (cloudy-u-containers infra-api_c3-public-api build.json#fleet_alert).
 */
object AlertDecl {
    val declared = AlertOutbox.Decl(
        service = "c3-public-api",
        path = "/fleet/alert",
        codes = setOf("bundle_stale", "write_back_needed", "token_mismatch", "sync_failed", "drive_unreachable", "vault_unreadable"),
        backoffS = listOf(30, 120, 600, 3600),
        maxQueue = 50,
        ttlS = 86400,
    )
}
