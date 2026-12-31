package com.diegonmarcos.cloudsearch.kg

/** One installed app of the index: what PackageManager says about it, read on this phone. */
data class PhoneApp(val pkg: String, val label: String, val version: String, val code: Long, val system: Boolean, val installer: String)

/** The permissions it asks for (and whether each is granted) and the components it declares. */
data class PhoneDetail(
    val app: PhoneApp,
    val permissions: List<Permission>,
    val activities: List<String>,
    val services: List<String>,
    val receivers: List<String>,
    val providers: List<String>,
) {
    data class Permission(val name: String, val granted: Boolean)
}

/** The installed apps index (Phone > Apps): every package PackageManager lists, filtered and sorted here; nothing is stored or sent. */
object PhoneApps {
    /** The apps whose label or package contains [q] (case-insensitive); system apps only when [system]; by label. */
    fun filter(all: List<PhoneApp>, q: String, system: Boolean): List<PhoneApp> {
        val t = q.trim().lowercase()
        return all.filter { (system || !it.system) && (t.isEmpty() || it.label.lowercase().contains(t) || it.pkg.lowercase().contains(t)) }
            .sortedWith(compareBy({ it.label.lowercase() }, { it.pkg }))
    }

    /** The permission's own name without the common `android.permission.` prefix, as the detail lists it. */
    fun shortName(permission: String): String = permission.removePrefix("android.permission.")

    /** Granted permissions first, then the rest, each group by name. */
    fun orderedPermissions(p: List<PhoneDetail.Permission>): List<PhoneDetail.Permission> =
        p.sortedWith(compareBy({ !it.granted }, { it.name }))
}
