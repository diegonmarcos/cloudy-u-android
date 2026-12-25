package com.diegonmarcos.superapp.profile

import android.content.Context
import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import com.diegonmarcos.superapp.settings.AccountVault
import org.json.JSONObject

/**
 * #1807 the vault-to-Cloud-Account delivery of app credentials. The vault repo (Shared/configs/delivery/manifest.json) seals the values it
 * already holds in an encrypted bundle whose plaintext carries `delivery.appcred.<credential id>`; [AccountVault.importBundle] hands that
 * section here. Only catalogue ids are filed (through [AppCredentialsStore]); nothing is created or rotated. A value already held is KEPT
 * (a manual paste is the override), never replaced. A value is never logged and never put in an [Outcome].
 * First entry: `mesh.relay_key` (#1798).
 * #2363 `myk.engine_token.<phone>` is one value per phone: only this phone's is filed (as [AppCredentialsContract.ENGINE_TOKEN]), the
 * vault's value replaces an older one (that is how a rotation lands), and every other phone's is dropped. Pure over two seams so the JVM suite drives it with a fake store.
 */
object DeliveryImport {
    const val SECTION = "delivery"
    const val APPCRED = "appcred"

    enum class Outcome { FILED, KEPT_MANUAL, UNKNOWN_ID, INVALID, REFUSED, OTHER_DEVICE }

    private const val PER_PHONE = AppCredentialsContract.ENGINE_TOKEN + "."

    /** The vault's spelling of this phone ([device] is Cloud Account's device id; [aliases] its declared renames). "" = unknown. */
    fun phone(device: String, aliases: Map<String, String>): String = (aliases[device] ?: device).replace('-', '_')

    // #2092 P8 up to 4096: the fleet bearer is a signed JWT of about 720 characters, which the former 512 cap refused as INVALID.
    private val SHAPE = Regex("^\\S{8,4096}$")

    fun import(delivery: JSONObject?, held: (String) -> String, file: (String, String) -> Boolean, phone: String = ""): Map<String, Outcome> {
        val ac = delivery?.optJSONObject(APPCRED) ?: return emptyMap()
        val out = LinkedHashMap<String, Outcome>()
        for (id in ac.keys().asSequence().toList()) {
            val v = (ac.opt(id) as? String)?.trim().orEmpty()
            val perPhone = id.startsWith(PER_PHONE)
            val target = if (perPhone) AppCredentialsContract.ENGINE_TOKEN else id
            out[id] = when {
                perPhone && (phone.isBlank() || id != PER_PHONE + phone) -> Outcome.OTHER_DEVICE
                AppCredentialsContract.entry(target) == null -> Outcome.UNKNOWN_ID
                !SHAPE.matches(v) -> Outcome.INVALID
                held(target).isNotBlank() && (!perPhone || held(target) == v) -> Outcome.KEPT_MANUAL
                file(target, v) -> Outcome.FILED
                else -> Outcome.REFUSED
            }
        }
        return out
    }

    /** The import hook: files the delivered credentials into Cloud Account's own vault. Never throws. */
    fun land(ctx: Context, bundle: JSONObject): Map<String, Outcome> = runCatching {
        val vault = AccountVault(ctx)
        import(bundle.optJSONObject(SECTION), { AppCredentialsStore.get(vault, it) }, { id, v -> AppCredentialsStore.put(vault, id, v) },
            phone(AccountDevice.id(ctx), AccountDevice.aliases()))
    }.getOrDefault(emptyMap())
}
