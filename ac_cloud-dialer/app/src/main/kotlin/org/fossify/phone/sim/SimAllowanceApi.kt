package org.fossify.phone.sim

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import com.diegonmarcos.superapp.devtools.AppDebugServer
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/**
 * #2032 the per-SIM data allowance (plan size) for the fleet: `sim/allowances` and `sim/allowance-set` on the fleet IPC door
 * (<pkg>.fleet, FleetTokenProvider: signature permission CONSTELLATION_DATA, re-checked by FleetIpc.serve, so only a
 * constellation-signed app can ask). The SuperApp's Data Usage page reads the plan here for its Estimations table and writes
 * the owner's plan-size field through `allowance-set`, so there is ONE store: this app's [SimManualStore] (field
 * `dataAllowance`, the very value Configs > SIM shows and edits). Nothing else is exposed: no PIN, no PUK, no number, no ICCID
 * (the key is opaque to the caller, which matches on subscription id).
 *
 * Pure parts ([json], [set]) are unit tested in SimAllowanceApiTest; the provider only wires them to the real stores.
 */
object SimAllowanceApi {
    const val GROUP = "sim"
    const val FIELD = "dataAllowance"
    const val UNLIMITED = "unlimited"

    /** Reads and writes the manual fields of one SIM key (the real one is [SimManualStore]). */
    interface Store {
        fun load(key: String): SimManual
        fun save(key: String, id: String, value: String): Boolean
    }

    /** The key the caller sees: a hash of [SimFields.key] (which holds the ICCID), so no ICCID leaves this app. */
    fun opaque(storeKey: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(storeKey.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    /** True when [text] says the plan has no cap. */
    fun unlimited(text: String): Boolean = text.trim().equals(UNLIMITED, ignoreCase = true) || text.trim() == "∞"

    /** The day the cycle that began on [start] ends (the next renewal day, clamped to the month's length; the 1st when unknown). */
    fun cycleEnd(start: LocalDate, renewal: String): LocalDate {
        val day = SimUsage.renewalDay(renewal) ?: 1
        val ym = java.time.YearMonth.from(start).plusMonths(1)
        return ym.atDay(minOf(day, ym.lengthOfMonth()))
    }

    /** One SIM as the caller sees it: slot, subscription, carrier, eSIM flag, the plan text and bytes, the plan cycle. */
    fun json(cards: List<SimCard>, store: Store, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): JSONObject {
        val arr = JSONArray()
        for (c in cards) {
            val key = SimFields.key(c)
            val m = store.load(key)
            val text = m.dataAllowance.trim()
            val start = SimUsage.cycleStart(today, m.renewalDate)
            val next = cycleEnd(start, m.renewalDate)
            arr.put(JSONObject()
                .put("key", opaque(key))
                .put("slot", c.slot)
                .put("subscriptionId", c.subscriptionId ?: JSONObject.NULL)
                .put("carrier", c.carrier ?: c.displayName ?: "")
                .put("embedded", c.embedded)
                .put("active", c.active)
                .put("allowance", text)
                .put("allowanceBytes", if (unlimited(text)) JSONObject.NULL else SimUsage.allowanceBytes(text) ?: JSONObject.NULL)
                .put("unlimited", unlimited(text))
                .put("renewal", m.renewalDate)
                .put("cycleStartMs", start.atStartOfDay(zone).toInstant().toEpochMilli())
                .put("cycleEndMs", next.atStartOfDay(zone).toInstant().toEpochMilli()))
        }
        return JSONObject().put("v", 1).put("sims", arr)
    }

    /**
     * Writes the plan of [key]: blank clears it, "unlimited" marks no cap, else a size ("20 GB", "500MB", a bare 20 = GB).
     * Refused (null error text returned as a reason) when the key is not one of this phone's SIMs or the size does not parse.
     */
    fun set(cards: List<SimCard>, store: Store, key: String, value: String): JSONObject {
        val v = value.trim()
        val storeKey = cards.map { SimFields.key(it) }.firstOrNull { opaque(it) == key }
        val why = when {
            storeKey == null -> "unknown SIM key"
            v.isNotEmpty() && !unlimited(v) && SimUsage.allowanceBytes(v) == null -> "not a size: use 20 GB, 500 MB or unlimited"
            !store.save(storeKey!!, FIELD, if (unlimited(v)) UNLIMITED else v) -> "the SIM store refused the field"
            else -> null
        }
        return JSONObject().put("ok", why == null).put("key", key).apply { if (why != null) put("error", why) else put("allowance", store.load(storeKey!!).dataAllowance) }
    }
}

/** Registers [SimAllowanceApi] on the fleet IPC door, from a provider's onCreate so the route exists before any call. Not exported. */
class SimAllowanceApiProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext ?: return false
        runCatching {
            AppDebugServer.route(SimAllowanceApi.GROUP, listOf(
                AppDebugServer.Op("allowances", "", "#2032 every SIM / eSIM of this phone: slot, subscription id, carrier, eSIM flag, the data allowance (text, bytes, unlimited) and the plan cycle"),
                AppDebugServer.Op("allowance-set", "key=<a key from allowances>&value=<20 GB | 500 MB | unlimited | empty to clear>", "#2032 writes one SIM's data allowance into Configs > SIM's store (the one store)"),
            )) { op, q ->
                val cards = runCatching { SimReader(app).cards() }.getOrDefault(emptyList())
                val store = storeOf(app) ?: return@route """{"error":"the SIM field schema is not available"}"""
                when (op) {
                    "allowances" -> SimAllowanceApi.json(cards, store, LocalDate.now()).toString()
                    "allowance-set" -> SimAllowanceApi.set(cards, store, q["key"].orEmpty(), q["value"].orEmpty()).toString()
                    else -> null
                }
            }
        }
        return true
    }

    private fun storeOf(ctx: Context): SimAllowanceApi.Store? {
        val s = SimSchema.load(ctx)?.let { SimManualStore(ctx, it) } ?: return null
        return object : SimAllowanceApi.Store {
            override fun load(key: String) = s.load(key)
            override fun save(key: String, id: String, value: String) = s.save(key, id, value)
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
