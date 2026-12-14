package com.diegonmarcos.superapp.wallet

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.diegonmarcos.superapp.fleetdata.FleetData
import org.json.JSONObject

/**
 * Canonical vCard contact, parsed from the served personal dataset `personal/qrcodes`
 * (#1562: tier 1, Cloud Account's encrypted private route; never an APK asset) `::contact` block. That file's own
 * description names itself the single source of truth ("NO vCard data
 * lives anywhere else; the .vcf files under src/public/ are generated
 * artifacts"), so the in-app Wallet vcard card and any future surface
 * that wants to mirror the QR-codes payload should read from here
 * rather than from [ProfilePrefs] (the editable settings layer).
 */
data class QrcodesContact(
    val displayName: String,
    val email:       String,
    val tel:         String,
    val street:      String,
    val city:        String,
    val region:      String,
    val country:     String,
    val landingUrl:  String,
    val linktreeUrl: String,
    val telegramUrl: String,
    val whatsappUrl: String,
    val socials:     String,
    val birthday:    String,
) {
    /** "City, Country" with empty-side trimming. */
    val cityCountry: String get() = listOf(city, country)
        .filter { it.isNotBlank() }
        .joinToString(", ")

    /** Multi-line full identity for the expanded-card view. Matches the
     *  field set the generated .vcf file ships (tel, email, address,
     *  every URL with its role, birthday, socials handle). Lines omit
     *  when their underlying field is blank so an unfilled contact
     *  doesn't print a row of empty bullets. */
    fun fullCardTagline(): String {
        val addr = listOf(street, cityCountry, country)
            .filter { it.isNotBlank() }
            .joinToString(", ")
        return listOf(
            tel,
            email,
            addr,
            linktreeUrl.removePrefix("https://"),
            telegramUrl.removePrefix("https://"),
            whatsappUrl.removePrefix("https://"),
            landingUrl.removePrefix("https://"),
            if (birthday.isNotBlank()) "BDAY $birthday" else "",
            if (socials.isNotBlank())  "Socials $socials" else "",
        ).filter { it.isNotBlank() }.joinToString("\n")
    }
}

object QrcodesData {
    /** The tier-1 dataset (served by Cloud Account; personal contact data, so no bundled seed exists). */
    const val DATASET = "personal/qrcodes"

    @Volatile private var cached: QrcodesContact? = null

    /** The served manifest text, or null while Cloud Account has not served it (not signed in, not installed, nothing synced yet): a loading state, never a crash. BLOCKS: a local file read; call off the main thread when you can. */
    fun manifestText(ctx: Context): String? = runCatching { FleetData.get(ctx, DATASET) { it } }.getOrNull()

    /** Parse the `contact` block of a served manifest text; null when it is not there or malformed. */
    fun parse(text: String): QrcodesContact? = runCatching {
        val root    = JSONObject(text)
        val contact = root.getJSONObject("contact")
        val links   = root.optJSONObject("links") ?: JSONObject()
        val addr    = contact.optJSONObject("address") ?: JSONObject()

        fun linkValue(id: String): String =
            links.optJSONObject(id)?.optString("value").orEmpty()

        QrcodesContact(
            displayName = contact.optString("displayName")
                .ifBlank { (contact.optString("given") + " " + contact.optString("family")).trim() },
            email       = contact.optString("email"),
            tel         = contact.optString("tel"),
            street      = addr.optString("street"),
            city        = addr.optString("city"),
            region      = addr.optString("region"),
            country     = addr.optString("country"),
            landingUrl  = linkValue("landpage"),
            linktreeUrl = linkValue("linktree"),
            telegramUrl = linkValue("telegram"),
            whatsappUrl = linkValue("whatsapp"),
            socials     = linkValue("socials"),
            birthday    = contact.optString("birthday"),
        )
    }.getOrNull()

    @Volatile private var missAt = 0L

    /**
     * Read + cache the contact block once served. Null while not served (callers already treat null as "no contact yet"). A miss is not retried
     * for 2 s, so a recomposing card does not hit the provider on every frame; [live] picks the dataset up the moment Cloud Account serves it.
     */
    fun contact(ctx: Context): QrcodesContact? {
        cached?.let { return it }
        if (System.currentTimeMillis() - missAt < 2_000L) return null
        return manifestText(ctx)?.let(::parse)?.also { cached = it } ?: run { missAt = System.currentTimeMillis(); null }
    }

    /** The async loading state: the contact now (null = not served yet), then again whenever Cloud Account serves or updates the dataset. */
    @Composable
    fun live(ctx: Context): State<QrcodesContact?> = produceState(contact(ctx), ctx) {
        FleetData.observe(ctx, DATASET) { parse(it) }.collect { c -> if (c != null) { cached = c; value = c } }
    }
}
