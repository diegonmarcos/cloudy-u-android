package com.diegonmarcos.clocktools

/** A city the world clock can add, with its coordinates for the day bar (#1667). */
data class ClockPlace(val name: String, val subtitle: String, val zone: String, val lat: Double, val lon: Double, val capital: Boolean)

/**
 * The cities and zones the world clock offers. [fold] is the platform's canonical decomposition (#2490: java.text.Normalizer
 * on the phone, String.normalize in the browser), so a search drops accents on both.
 */
class ClockCatalogue(val places: List<ClockPlace>, val zones: List<String>, private val decompose: (String) -> String) {
    private val byZone: Map<String, ClockPlace> by lazy { places.groupBy { it.zone }.mapValues { (z, ps) -> pin(z, ps) } }

    /** The place a zone is drawn at: one named like the zone's last part, else its capital, else any. */
    fun at(zone: String): ClockPlace? = byZone[zone]

    fun search(query: String): List<ClockPlace> {
        val q = fold(query.trim())
        return places.filter { q.isEmpty() || q in fold(it.name) || q in fold(it.subtitle) || q in fold(it.zone) }
            .sortedWith(compareBy({ !it.capital }, { it.name }))
    }

    fun searchZones(query: String): List<String> {
        val q = query.trim().lowercase()
        return zones.filter { q.isEmpty() || q in it.lowercase().replace('_', ' ') || q in it.lowercase() }
    }

    private fun pin(zone: String, ps: List<ClockPlace>): ClockPlace {
        val named = fold(ClockLogic.city(zone))
        return ps.firstOrNull { fold(it.name).startsWith(named) } ?: ps.firstOrNull { it.capital } ?: ps.first()
    }

    private fun fold(s: String) = decompose(s).replace(Regex("\\p{M}+"), "").lowercase()
}
