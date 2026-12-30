package com.diegonmarcos.superapp.wallet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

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

    /** Parse the `contact` block of a served manifest text; null when it is not there or malformed. */
    fun parse(text: String): QrcodesContact? = runCatching {
        val root    = Json.parseToJsonElement(text).jsonObject
        val contact = root.getValue("contact").jsonObject
        val links   = root["links"] as? JsonObject
        val addr    = contact["address"] as? JsonObject ?: JsonObject(emptyMap())

        fun linkValue(id: String): String = (links?.get(id) as? JsonObject)?.text("value").orEmpty()

        QrcodesContact(
            displayName = contact.text("displayName")
                .ifBlank { (contact.text("given") + " " + contact.text("family")).trim() },
            email       = contact.text("email"),
            tel         = contact.text("tel"),
            street      = addr.text("street"),
            city        = addr.text("city"),
            region      = addr.text("region"),
            country     = addr.text("country"),
            landingUrl  = linkValue("landpage"),
            linktreeUrl = linkValue("linktree"),
            telegramUrl = linkValue("telegram"),
            whatsappUrl = linkValue("whatsapp"),
            socials     = linkValue("socials"),
            birthday    = contact.text("birthday"),
        )
    }.getOrNull()
}
