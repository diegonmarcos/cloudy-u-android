package com.diegonmarcos.superapp.settings

import com.diegonmarcos.superapp.crash.SafeEncryptedPrefs
import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences

/**
 * Persisted user-imported configs (WG private keys, mail URLs, SSH key,
 * authelia token …). Stored in EncryptedSharedPreferences — AES-256-GCM
 * at rest, key in Android Keystore (hardware-backed on most phones).
 *
 * One blob (`configs_json`) holds the full pasted JSON. Per-field
 * consumers (JmapPrefs, the future libs:net WG module, ssh-agent for
 * vault clone) parse what they need lazily; this class doesn't impose a
 * schema beyond "valid JSON".
 */
class ConfigsPrefs(context: Context) {
    private val appContext: Context = context.applicationContext ?: context
    private val prefs by lazy {
        factory?.let { return@lazy it(context) }
        SafeEncryptedPrefs.prefs(context, "import_configs")
    }

    /** #2091 P3 Writes this app's own blob only, never routed (what Cloud Me's provider and the migration write). */
    fun putLocalJson(v: String) { prefs.edit().putString(K_JSON, v).apply() }

    /** #867 This app's own blob, without the read-through to Cloud Account. */
    val localJson: String
        get() = prefs.getString(K_JSON, "") ?: ""

    /** The blob; while this app's own is empty and the host allows it, Cloud Account's (AccountData.configsOrRemote). */
    var json: String
        // #2091 P3 once Cloud Me owns the stores (VaultOwnerRouting), Cloud Account reads the blob from Cloud Me; the local copy stays as the safety net
        get() = com.diegonmarcos.superapp.profile.VaultOwnerRouting.backend(appContext)?.read(com.diegonmarcos.superapp.profile.VaultOwnerRouting.WHAT_JSON)
            ?: com.diegonmarcos.superapp.profile.AccountData.configsOrRemote(appContext, localJson)
        set(v) {
            putLocalJson(v)
            com.diegonmarcos.superapp.profile.VaultOwnerRouting.backend(appContext)?.write(com.diegonmarcos.superapp.profile.VaultOwnerRouting.WHAT_JSON, v)
        }

    /**
     * The Authelia bearer, read from / written into the SAME blob at the SAME
     * path the importers already use (`auth.authelia_token` — see
     * build.json::ui.import_schema and ProfileFragment.extractToken).
     *
     * A read-modify-write of the one blob rather than a second preference key,
     * so there is exactly one place a bearer can live on this device and
     * [clear] still erases it. It is a credential: never logged, never put in
     * the profile sync document (ProfileSync.ALLOWED_PROFILE_KEYS enforces
     * that), never shown back in the UI once stored.
     *
     * A BEARER WITHOUT AN IDENTITY IS TREATED AS ABSENT. Authelia issues
     * tokens per account and the fleet has several, so a lone token cannot say
     * whose access it carries — which is the state that makes a refused
     * request unattributable. This getter therefore returns "" unless
     * [autheliaEmail] is present and looks like an address; the pairing is an
     * invariant of reading, not a convention the UI is trusted to keep. That
     * also closes the import path: a config blob pasted straight into [json]
     * with a token and no address does not become a usable credential.
     */
    val autheliaToken: String
        get() = credential()?.second ?: ""

    /** The address the stored bearer belongs to, or "" if there is no
     *  complete credential. Shown in the UI so the configured identity is
     *  visible at a glance. Not a secret — but see [autheliaToken]: without
     *  this, the token does not count as stored. */
    val autheliaEmail: String
        get() = credential()?.first ?: ""

    /** Both halves, or neither. The single definition of "a credential is
     *  present", used by every reader so none of them can disagree. */
    private fun credential(): Pair<String, String>? {
        val auth = runCatching {
            org.json.JSONObject(json.ifBlank { "{}" }).optJSONObject(SECTION_AUTH)
        }.getOrNull() ?: return null
        val email = auth.optString(K_AUTHELIA_EMAIL).trim()
        val token = auth.optString(K_AUTHELIA_TOKEN).trim()
        if (token.isBlank() || !EMAIL_PATTERN.matches(email)) return null
        return email to token
    }

    /**
     * The ONE writer. Refuses partial writes, so the orphan state this rule
     * exists to prevent cannot be created through it.
     *
     * @return null on success, or the reason it was refused — the caller
     *         shows that verbatim rather than failing silently.
     */
    fun setAutheliaCredential(email: String, token: String): String? {
        val address = email.trim()
        val bearer = token.trim()
        if (bearer.isBlank()) return "Paste the bearer token."
        if (address.isBlank()) return "A bearer token must say which account it belongs to."
        if (!EMAIL_PATTERN.matches(address)) return "\"$address\" is not an email address."
        writeAuth(address, bearer)
        return null
    }

    /**
     * A token stored with no usable address — what a pre-pairing install, or a
     * config blob imported without an identity, leaves behind.
     *
     * Deliberately NOT auto-adopted and NOT deleted: guessing the owner
     * defeats the point of recording it, and deleting a working credential to
     * satisfy a new invariant would take away the access needed to fix it. The
     * UI reports this state and offers [adoptOrphanToken].
     */
    fun hasOrphanToken(): Boolean = credential() == null && rawToken().isNotBlank()

    /** Attach an address to an existing unidentified token, making it usable
     *  again. Same validation as [setAutheliaCredential]; same return. */
    fun adoptOrphanToken(email: String): String? =
        setAutheliaCredential(email, rawToken())

    /** Remove BOTH halves. Clearing one and keeping the other would leave
     *  exactly the orphan this class refuses to produce. */
    fun clearAutheliaCredential() {
        val root = runCatching { org.json.JSONObject(json.ifBlank { "{}" }) }
            .getOrDefault(org.json.JSONObject())
        val auth = root.optJSONObject(SECTION_AUTH) ?: org.json.JSONObject()
        auth.remove(K_AUTHELIA_TOKEN)
        auth.remove(K_AUTHELIA_EMAIL)
        if (auth.length() == 0) root.remove(SECTION_AUTH) else root.put(SECTION_AUTH, auth)
        json = root.toString()
    }

    /** The stored token ignoring the pairing rule — only for detecting and
     *  repairing the orphan state above. Private so no consumer can use an
     *  unattributed bearer by accident. */
    private fun rawToken(): String = runCatching {
        org.json.JSONObject(json.ifBlank { "{}" })
            .optJSONObject(SECTION_AUTH)?.optString(K_AUTHELIA_TOKEN).orEmpty()
    }.getOrDefault("")

    /** Read-modify-write of the one blob. A malformed existing blob must not
     *  make the credential unstorable, so an unparseable blob is replaced by a
     *  fresh object rather than throwing out to the UI. */
    private fun writeAuth(email: String, token: String) {
        val root = runCatching { org.json.JSONObject(json.ifBlank { "{}" }) }
            .getOrDefault(org.json.JSONObject())
        val auth = root.optJSONObject(SECTION_AUTH) ?: org.json.JSONObject()
        auth.put(K_AUTHELIA_TOKEN, token)
        auth.put(K_AUTHELIA_EMAIL, email)
        root.put(SECTION_AUTH, auth)
        json = root.toString()
    }

    /** One value of the blob at `section.key` ("" when absent). The vault
     *  cockpit (#570) compares the device against the vault through this. */
    fun secret(section: String, key: String): String = runCatching {
        org.json.JSONObject(json.ifBlank { "{}" }).optJSONObject(section)?.optString(key).orEmpty()
    }.getOrDefault("")

    /** Read-modify-write of one value at `section.key` — the same blob and
     *  the same paths build.json::ui.import_schema declares, so a vault apply
     *  and a pasted import land in one place. */
    fun putSecret(section: String, key: String, value: String) {
        val root = runCatching { org.json.JSONObject(json.ifBlank { "{}" }) }
            .getOrDefault(org.json.JSONObject())
        val sec = root.optJSONObject(section) ?: org.json.JSONObject()
        sec.put(key, value)
        root.put(section, sec)
        json = root.toString()
    }

    /**
     * #874 THE ACCOUNT VAULT'S OTHER SECTIONS live in this same encrypted file (`import_configs`, one
     * keystore key), next to the connections blob above: no second silo. [text]/[putText] read and write
     * one of them as JSON text (`data_json`, `app_configs_json`, `grants_json`); [AccountVault] is the
     * typed face. Never logged.
     */
    fun text(key: String): String =
        (if (key == K_GRANTS) com.diegonmarcos.superapp.profile.VaultOwnerRouting.backend(appContext)?.read(com.diegonmarcos.superapp.profile.VaultOwnerRouting.WHAT_GRANTS) else null)
            ?: localText(key)
    fun putText(key: String, value: String) {
        putLocalText(key, value)
        if (key == K_GRANTS) com.diegonmarcos.superapp.profile.VaultOwnerRouting.backend(appContext)?.write(com.diegonmarcos.superapp.profile.VaultOwnerRouting.WHAT_GRANTS, value)
    }

    /** #2091 P3 One section of THIS app's own file, never routed to Cloud Me (what the migration exports and what the safety net holds). */
    fun localText(key: String): String = prefs.getString(key, "") ?: ""
    fun putLocalText(key: String, value: String) { prefs.edit().putString(key, value).apply() }

    fun clear() { prefs.edit().clear().apply() }

    companion object {
        /** The JVM suite's seam: plain prefs where the Android Keystore does not exist. null on a phone. */
        @Volatile var factory: ((Context) -> android.content.SharedPreferences)? = null

        private const val K_JSON = "configs_json"
        /** #874 the sections beside the connections blob (K_JSON): Data, Configs, Secrets (grants). */
        const val K_DATA = "data_json"
        const val K_APP_CONFIGS = "app_configs_json"
        const val K_GRANTS = "grants_json"
        /** #1103 the Autocomplete document (IDs, Addresses, URLs, Secrets) synced from cloud-me-api, served to the keyboard. */
        const val K_AUTOCOMPLETE = "autocomplete_json"
        private const val SECTION_AUTH = "auth"
        private const val K_AUTHELIA_TOKEN = "authelia_token"
        private const val K_AUTHELIA_EMAIL = "authelia_email"

        /** Shape check only. "Is this a real account" is Authelia's answer to
         *  give, not this app's — but free text like "asdf" satisfies the
         *  letter of the pairing rule and none of its purpose. */
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s.]+\\.[^@\\s]+$")
    }
}
