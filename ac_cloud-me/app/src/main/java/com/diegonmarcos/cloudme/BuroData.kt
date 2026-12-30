package com.diegonmarcos.cloudme

import android.content.Context

/**
 * The runtime source of the owner's personal Buro data, kept apart from the UI so the screens are
 * pure rendering and the whole fetch path is unit-testable (see [BuroSourceTest]).
 *
 * #1557 github-login-direct: the public apk ships NOTHING personal (guard test-no-bundled-secrets).
 * Each private cloud-me-pvt-* repo's GitHub Action bakes a per-domain, ed25519-signed SQLite pack and
 * publishes it as a PRIVATE release asset. With the user's own GitHub login (device flow, no client
 * secret on device — reuses libs:gh's login), the app downloads the latest asset, verifies the
 * signature (libs:fleet-data-client [com.diegonmarcos.superapp.fleetdata.Ed25519Check]), keeps a
 * last-known-good copy, and for me-secrets decrypts on-device with a Keystore key. Access is gated
 * entirely by GitHub: only the owner's login (or a granted collaborator) can read; anyone else who
 * signs in sees [BuroState.NoAccess]. #1561: the live loader is [BuroPackLoader] (installed by [App]); it reads with the sign-in Cloud Me
 * already holds (no GitHub App, no client id) and verifies against the key pinned in build.json (buro.pack_verify_key). The default
 * [source] below is only the signed-out fallback a test or a build without the loader sees; nothing fabricates data.
 */
sealed interface BuroState {
    /** No GitHub session yet — show "Sign in with GitHub". */
    object SignedOut : BuroState
    object Loading : BuroState
    /** Signed in, but the login cannot read the owner's private packs. */
    data class NoAccess(val reason: String) : BuroState
    /** The pack is here. [note] says where it came from when that is not the plain online copy (#2172: [fromRepo] = read from the cloned repo through Cloud Drive's door; else the online copy with the reason the repo was not used). [json] is the decrypted (for secrets) dataset text. [fromCache] = last-known-good. */
    data class Ready(val json: String, val fromCache: Boolean, val datasets: Map<String, String> = emptyMap(), val note: String = "", val fromRepo: Boolean = false) : BuroState
    data class Error(val message: String) : BuroState
}

/** Loads one named pack (me-secrets, me-iddd, me-financial, me-portfolio, me-configs, me-events). */
fun interface BuroSource {
    fun load(ctx: Context, pack: String): BuroState
}

object BuroData {
    /** Shown while no GitHub sign-in is available: Buro reads the private packs with the sign-in Cloud Me already holds (Profile > Connect). */
    const val PENDING = "Sign in with GitHub (Profile > Connect) to read your private Buro data."

    /** Swappable so a live loader (libs:gh + libs:fleet-data-client) or a test fake can replace the default. */
    @Volatile var source: BuroSource = BuroSource { _, _ -> BuroState.SignedOut }

    /** The phone's own X25519 key for sealed packs (me-secrets), installed by [BuroDeviceKey]. Null when this phone cannot hold one; a sealed pack then stays [BuroState.NoAccess]. */
    @Volatile var deviceKey: DeviceKey? = null

    /** The public half of [deviceKey] (base64 raw X25519), what a bake seals to. */
    @Volatile var devicePublicKey: String? = null

    fun load(ctx: Context, pack: String): BuroState = runCatching { source.load(ctx, pack) }
        .getOrElse { BuroState.Error(it.message ?: "load failed") }
}
