package com.diegonmarcos.superapp.fleetendpoints

/**
 * #1693 THE APP CREDENTIALS CONTRACT: a token, password or key that an app used to ask for on its own page is typed in Cloud
 * Account (App credentials) and the app reads it back here. Wire: `content://<account package>.accountdata`, method [METHOD],
 * `arg` = the credential id (a [CATALOG] id, or a prefixed one such as `git.host.<name>`); answer [KEY_OK] and the value under
 * [KEY_VALUE] ("" when nothing is filed yet). Default deny per credential: the caller needs the grant [grant] (`cred.<id>`,
 * revocable in Cloud Account's Secrets) on top of the fleet signature permission the provider checks first. The value rides
 * only this answer: nothing here logs one, and [Credential.toString] hides it. Pure over the JVM, so both ends and the tests share it.
 */
object AppCredentialsContract {
    const val ACCOUNT_PACKAGE = FleetEndpointsContract.ACCOUNT_PACKAGE
    const val AUTHORITY = FleetEndpointsContract.AUTHORITY
    const val METHOD = "app_credential"
    const val KEY_OK = FleetEndpointsContract.KEY_OK
    const val KEY_ERROR = FleetEndpointsContract.KEY_ERROR
    const val KEY_VALUE = "value"
    /** The provider name Cloud Account's sign-in pages and state answer to for app credentials (page `credentials`). */
    const val PROVIDER = "credentials"
    const val PAGE = "credentials"
    const val GRANT_PREFIX = "cred."
    const val MAX_VALUE = 16 * 1024

    /**
     * One credential an app may ask Cloud Account for. [id] ends with `.` when it is a prefix (`git.host.` + a host name);
     * [packages] are the apps granted it by default (seeded once, revocable); [secret] hides the field on the page.
     */
    data class Entry(val id: String, val label: String, val hint: String, val packages: List<String>, val secret: Boolean = true) {
        val prefix: Boolean get() = id.endsWith(".")
    }

    const val PKG_SUPERAPP = "com.diegonmarcos.superapp"
    const val PKG_DRIVE = "com.diegonmarcos.clouddrive"
    const val PKG_TASKS = "com.diegonmarcos.cloudagenda"
    const val PKG_C3 = "com.diegonmarcos.cloudc3"
    const val PKG_ME = "com.diegonmarcos.cloudme"
    const val PKG_BROWSER = "com.diegonmarcos.cloudbrowser"
    const val PKG_MAIL = "com.diegonmarcos.comms.mail"
    const val PKG_WEBSERVER = "com.diegonmarcos.cloudwebserver"
    const val PKG_STORE = "com.diegonmarcos.cloudstore"
    const val PKG_CHAT = "com.diegonmarcos.comms.chat"   // #2163 Cloud Chat signs itself in again from the same Mattermost login
    const val PKG_SUPERINTEL = "com.diegonmarcos.cloudsuperintel"   // #2083 Cloud SI's Topics reads the Mattermost channels with the same login

    const val PKG_MYTERMINAL = "com.diegonmarcos.ide"
    /** #2363 this phone's own my-konsole engine token (the vault's per-phone `myk.engine_token.<phone>` lands under this id). */
    const val ENGINE_TOKEN = "myk.engine_token"

    /** Grows with each migrated app (each batch adds its entries and a seed version in AccountVault). */
    val CATALOG: List<Entry> = listOf(
        Entry("git.github_token", "GitHub token", "personal access token for the in-app Git page (repo scope); Cloud Me hands it to Cloud Drive to clone the private cloud-me repos", listOf(PKG_DRIVE, "com.diegonmarcos.cloudkgstore", PKG_ME)),
        // #2140 the scoped GitHub READ credential Cloud Store's Repos / Commits / Actions use (authenticated quota, run logs): a fine-grained read-only token; the classic repo-scope token above is never handed to Store.
        Entry(AppProfileContract.GITHUB_STORE_ID, "GitHub read token for Cloud Store", "fine-grained, read-only token (contents, actions, metadata) for Cloud Store's Repos, Commits and Actions tabs; never the classic repo-scope token", listOf(PKG_STORE)),
        // #2091 P3 the private-repo keys Cloud Me fetches (from the vault bundle) and hands to Cloud Drive, which clones every cloud-me repo with them.
        Entry("git.deploy_key", "Repo deploy key", "the private half of the deploy key of the private cloud-me repos (PEM / OpenSSH), filed from the vault bundle; Cloud Me hands it to Cloud Drive", listOf(PKG_ME)),
        Entry("git.ssh_key", "Owner ssh key for the repos", "the owner's ssh private key for git over ssh (PEM / OpenSSH), the fallback when no token or deploy key is filed; Cloud Me hands it to Cloud Drive", listOf(PKG_ME)),
        Entry("git.host.", "Self-hosted git host token", "one per host: id git.host.<host id>; token or password for that host", listOf(PKG_DRIVE)),
        Entry("git.repo.", "Per-repository sync token", "one per synced repository: id git.repo.<repo>; the https token or password", listOf(PKG_DRIVE)),
        Entry("git.ssh.", "Per-repository ssh passphrase", "one per synced repository: id git.ssh.<repo>; the key's passphrase", listOf(PKG_DRIVE)),
        Entry("tasks.caldav_password", "Cloud Tasks CalDAV password", "the password for the CalDAV server set up in Cloud Tasks > Configs", listOf(PKG_TASKS)),
        Entry("tasks.jmap_secret", "Cloud Tasks mail agent secret", "the JMAP bearer token or Authelia session of the mail agent (Cloud Tasks > Settings > Agent)", listOf(PKG_TASKS)),
        Entry("mattermost.login", "Mattermost email or username", "the account that signs in to the Mattermost server (SuperApp > Chat, Cloud SI > Topics)", listOf(PKG_SUPERAPP, PKG_SUPERINTEL, PKG_CHAT), secret = false),
        Entry("mattermost.password", "Mattermost password", "the password of that Mattermost account", listOf(PKG_SUPERAPP, PKG_SUPERINTEL, PKG_CHAT)),
        Entry("dagu.token", "Dagu bearer token", "the Authelia bearer token of the Dagu server (SuperApp > C3 > Dagu, Cloud C3)", listOf(PKG_SUPERAPP, PKG_C3)),
        // #1798 the TLS-443 relay's key: the wstunnel server's upgrade-path secret, filed from the vault bundle, never typed on the phone.
        Entry("mesh.relay_key", "TLS-443 relay key", "the wstunnel server's upgrade-path secret (WSTUNNEL_PATH_PREFIX): the SuperApp's Cloud Mesh fallback when a network blocks WireGuard UDP", listOf(PKG_SUPERAPP)),
        Entry("me.buro_backup_passphrase", "Cloud Me Buro backup passphrase", "encrypts and decrypts the Buro backup bundle (Cloud Me > Buro > Import / Export)", listOf(PKG_ME)),
        // #1835 the fleet bearer token the mesh API / MCP and every member authenticate with: owned by Cloud C3 Webserver, filed from the vault (SUPERAPP_FLEET_TOKEN), never typed.
        Entry("fleet.mesh_token", "Fleet mesh token", "the on-device mesh's bearer token (vault key SUPERAPP_FLEET_TOKEN): Cloud C3 Webserver takes it from here", listOf(PKG_WEBSERVER)),
        // #2092 the fleet bearer the public edge accepts (FLEET_BEARER / AUTHELIA_BEARER_TOKEN): Cloud SI reads the C3 Bot feed (c3-public-api) with it, no Mattermost account.
        Entry("fleet.bearer", "Fleet bearer token", "the bearer token the fleet's public edge accepts (Cloud SI > Topics reads the C3 Bot feed with it)", listOf(PKG_SUPERINTEL)),
        // #2092/#2103 this device's push-wake topic on the fleet's own ntfy (an unguessable 64-hex value minted in CI, delivered from the vault bundle, never typed): Cloud SI holds the subscription.
        Entry("ntfy.wake_topic", "Push wake topic", "this device's own topic on the fleet's ntfy (vault key C3BOT_WAKE_TOPIC_<DEVICE>): Cloud SI > Topics is woken there when the C3 Bot writes, no Firebase", listOf(PKG_SUPERINTEL)),
        Entry(ENGINE_TOKEN, "Terminal engine token", "this phone's own token of the my-konsole terminal engine (vault key MYK_ENGINE_TOKEN_<PHONE>): Cloud My Terminal files it in Termux, never typed", listOf(PKG_MYTERMINAL)),
        // The YouTube Music device grant runs in Cloud Account; Cloud Browser's Music page takes the client and the tokens it filed.
        Entry("music.ytmusic.client_id", "YouTube Music client id", "the TVs and Limited Input OAuth client id (Google Cloud console)", listOf(PKG_BROWSER), secret = false),
        Entry("music.ytmusic.client_secret", "YouTube Music client secret", "the secret of that OAuth client", listOf(PKG_BROWSER)),
        Entry("music.ytmusic.access", "YouTube Music access token", "filed by Connect (device grant) in Cloud Account", listOf(PKG_BROWSER)),
        Entry("music.ytmusic.refresh", "YouTube Music refresh token", "filed by Connect (device grant) in Cloud Account", listOf(PKG_BROWSER)),
        Entry("music.ytmusic.expires", "YouTube Music token expiry", "epoch milliseconds, 0 = never; filed by Connect", listOf(PKG_BROWSER), secret = false),
        // Cloud Mail's secrets (it types none): a mailbox password / API token per address, and the gateway token.
        Entry("mail.password.", "Mailbox password", "one per mailbox: id mail.password.<address> (letters, digits, _ and - only: other characters become _, lower case)", listOf(PKG_MAIL)),
        Entry("mail.token.", "Mailbox API token", "one per JMAP-token mailbox: id mail.token.<address> (same spelling as the password)", listOf(PKG_MAIL)),
        Entry("mail.oauth.", "Mail OAuth token", "filed by a Mail sign-in run in Cloud Account (App credentials > Mail sign-ins): mail.oauth.<address>.access|refresh|expires", listOf(PKG_MAIL)),
        Entry("mail.gateway_token", "Mail gateway token", "the bearer token of Cloud Mail > Account > Authentication", listOf(PKG_MAIL)),
        // The Spotify (code + PKCE) and Deezer (implicit) sign-ins run in Cloud Account; Cloud Browser takes the client and the tokens they filed.
        Entry("music.spotify.client_id", "Spotify client id", "the app's client id (developer.spotify.com; redirect http://127.0.0.1:8765/callback)", listOf(PKG_BROWSER), secret = false),
        Entry("music.spotify.access", "Spotify access token", "filed by the Spotify sign-in in Cloud Account", listOf(PKG_BROWSER)),
        Entry("music.spotify.refresh", "Spotify refresh token", "filed by the Spotify sign-in in Cloud Account", listOf(PKG_BROWSER)),
        Entry("music.spotify.expires", "Spotify token expiry", "epoch milliseconds, 0 = never", listOf(PKG_BROWSER), secret = false),
        Entry("music.deezer.client_id", "Deezer app id", "the app id (developers.deezer.com; redirect http://127.0.0.1:8765/callback)", listOf(PKG_BROWSER), secret = false),
        Entry("music.deezer.access", "Deezer access token", "filed by the Deezer sign-in in Cloud Account", listOf(PKG_BROWSER)),
        Entry("music.deezer.expires", "Deezer token expiry", "epoch milliseconds, 0 = never", listOf(PKG_BROWSER), secret = false),
        // #2074 the SuperApp's Wi-Fi > Network > Link share block: a normal app cannot read a saved Wi-Fi passphrase, so the owner files it once per network.
        Entry("wifi.psk.", "Wi-Fi passphrase", "one per network: id wifi.psk.<ssid> (letters, digits, _ and - only: other characters in the SSID become _); the passphrase the SuperApp shows and puts in the join QR", listOf(PKG_SUPERAPP)),
    )

    /** The name part of a prefixed id made safe: letters, digits, `_` and `-` only, at most 60. */
    fun slug(raw: String): String = raw.map { if (it.isLetterOrDigit() || it == '_' || it == '-') it else '_' }.joinToString("").take(60).ifBlank { "_" }

    fun validId(id: String?): Boolean = !id.isNullOrBlank() && id.length <= 96 && id.all { it.isLetterOrDigit() || it in "._-" } && !id.startsWith(".") && !id.contains("..")

    /** The catalogue entry an id belongs to (exact, or the prefix entry), or null: an unknown id is refused. */
    fun entry(id: String?): Entry? = if (!validId(id)) null else CATALOG.firstOrNull { if (it.prefix) id!!.startsWith(it.id) && id.length > it.id.length else it.id == id }

    fun grant(id: String) = GRANT_PREFIX + id
    /** The grant pattern that covers a whole prefix entry (`cred.git.host.*`). */
    fun grantPattern(e: Entry) = GRANT_PREFIX + (if (e.prefix) e.id + "*" else e.id)

    /** Where Cloud Account files it in its vault: one flat key, so a dot in a host name never nests. */
    fun vaultPath(id: String) = "appcred." + id.replace('.', '_')

    /** The grants a package is seeded with by default. */
    fun defaultGrants(pkg: String): List<String> = CATALOG.filter { pkg in it.packages }.map { grantPattern(it) }

    /** What an app shows when Cloud Account cannot answer: a sentence naming the fix, never a value. */
    fun refusal(error: String?): String = "Cloud Account did not hand over the credential: ${error.orEmpty().ifBlank { "no reason given" }}"
    fun missing(label: String) = "$label is not set: enter it in Cloud Account > App credentials"

    /** A read credential. [toString] never carries the value. */
    data class Credential(val id: String, val value: String, val line: String) {
        val present: Boolean get() = value.isNotBlank()
        override fun toString() = "Credential(id=$id, value=${if (present) "<redacted>" else "none"}, line=$line)"
    }
}
