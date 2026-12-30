package com.diegonmarcos.superapp.wallet

import kotlin.random.Random

/** #2489 the declared mock identity: the seed and the holder's name (wallet.json `mock`). */
data class MockHolder(val seed: Int, val surnames: String, val given: String)

/**
 * #2489 every number, date, address, MRZ and other field of an ID document is random mock data generated from the declared seed: the
 * same seed and document id always give the same document. Numbers start with zeros so none can be taken for a real one.
 */
object MockDocument {
    private val cities = listOf("VILA EXEMPLO", "PUEBLO FICTICIO", "CIDADE AMOSTRA", "VILLA MUESTRA")
    private val streets = listOf("RUA DO EXEMPLO", "CALLE DE LA MUESTRA", "AVENIDA FICTICIA", "PLAZA DE PRUEBA")
    private const val LETTERS = "ABCDEFGHJKLMNPQRSTVWXYZ"

    private fun two(n: Int) = n.toString().padStart(2, '0')
    private fun Random.digits(n: Int) = (1..n).joinToString("") { nextInt(10).toString() }
    private fun Random.date(years: IntRange) =
        "${two(nextInt(1, 29))}/${two(nextInt(1, 13))}/${nextInt(years.first, years.last + 1)}"

    fun number(kind: String, random: Random): String = with(random) {
        when (kind) {
            "id_dni", "id_driving_es", "id_boat_es" -> "0000${digits(4)}${LETTERS.random(this)}"
            "id_nie" -> "X000${digits(4)}${LETTERS.random(this)}"
            "id_tsi" -> "BAES0000${digits(7)}"
            "id_passport_es" -> "XXX00${digits(4)}"
            "id_passport_br" -> "FX00${digits(4)}"
            "id_cin_br", "id_cpf_br" -> "000.${digits(3)}.${digits(3)}-00"
            "id_driving_br" -> "000000${digits(5)}"
            "doc_birth_es" -> "000${digits(1)}/${date(1970..2000).takeLast(4)}"
            else -> "000000 01 00 ${digits(4)} 0 000000 000 0000000 ${digits(2)}"
        }
    }

    fun fields(kind: String, id: String, holder: MockHolder): Map<String, String> {
        val random = Random(holder.seed * 31 + id.hashCode())
        val number = number(kind, random)
        val birth = random.date(1970..2000)
        val issue = random.date(2020..2025)
        val expiry = issue.dropLast(4) + (issue.takeLast(4).toInt() + 10)
        val city = cities.random(random)
        val address = "${streets.random(random)} ${random.nextInt(1, 200)}, $city"
        val country = if (kind.endsWith("_br")) "BRA" else "ESP"
        val name = "${holder.surnames}, ${holder.given}"
        return linkedMapOf(
            "surnames" to holder.surnames,
            "given" to holder.given,
            "name" to "${holder.given} ${holder.surnames}",
            "holder" to name,
            "number" to number,
            "sex" to if (random.nextBoolean()) "M" else "X",
            "nationality" to if (country == "BRA") "BRASILEIRA" else "ESPAÑOLA",
            "birth" to birth,
            "birthplace" to city,
            "issue" to issue,
            "expiry" to expiry,
            "address" to address,
            "parents" to "PROGENITOR UNO / PROGENITOR DOS",
            "authority" to "MOCK ${random.digits(4)}",
            "support" to "CAA000${random.digits(3)}",
            "category" to if (kind == "id_boat_es") "PNB" else "B",
            "health" to "00${random.digits(10)}",
            "signature" to "${holder.given} ${holder.surnames.substringBefore(' ')}",
            "mrz1" to "P<$country${holder.surnames.replace(' ', '<')}<<${holder.given}".padEnd(44, '<').take(44),
            "mrz2" to "${number.filter { it.isLetterOrDigit() }.take(9).padEnd(9, '<')}0$country".padEnd(44, '<').take(44),
        )
    }

    /** The list line of one document, in the shape each kind's entry had (name, dates, class, registry). */
    fun tagline(kind: String, fields: Map<String, String>): String {
        fun f(key: String) = fields.getValue(key)
        val parts = when (kind) {
            "id_cin_br" -> listOf("Nasc. ${f("birth")}", "Vál. INDEFINIDA")
            "id_cpf_br" -> listOf("Nasc. ${f("birth")}", "Emissão ${f("issue")}")
            "id_boat_es" -> listOf("Exp. ${f("expiry")}", f("category"))
            "id_driving_es", "id_driving_br" -> listOf("Nasc. ${f("birth")}", "Exp. ${f("expiry")}", f("category"))
            "id_tsi" -> listOf("NUSS: ${f("health")}", "Comunidad de Madrid")
            "id_dni", "id_nie" -> listOf("Vál. ${f("expiry")}")
            "doc_birth_es" -> listOf("Registro Civil", f("birthplace"), f("birth"))
            "doc_birth_br" -> listOf("1º Cartório de Registro Civil", f("birthplace"), f("birth"))
            else -> listOf("Nasc. ${f("birth")}", "Vál. ${f("expiry")}")
        }
        return (if (kind.startsWith("doc_")) parts else listOf(f("holder")) + parts).joinToString(" · ")
    }
}
