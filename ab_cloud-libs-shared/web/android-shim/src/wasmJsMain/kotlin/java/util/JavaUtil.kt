package java.util

import com.diegonmarcos.fleet.platform.FleetClock

/*
 * #2216 S3 the java.util names first-party screen files import, for the browser. Collections are Kotlin's own (the same classes the JVM aliases), Locale
 * carries the language tag (the fleet's base language is English, #299; Locale.getDefault() is the browser's), UUID is random (crypto) or parsed, Date is an
 * epoch millisecond.
 */
typealias ArrayList<E> = kotlin.collections.ArrayList<E>
typealias HashMap<K, V> = kotlin.collections.HashMap<K, V>
typealias LinkedHashMap<K, V> = kotlin.collections.LinkedHashMap<K, V>
typealias HashSet<E> = kotlin.collections.HashSet<E>
typealias LinkedHashSet<E> = kotlin.collections.LinkedHashSet<E>

@JsFun("() => (navigator.language || 'en-US')")
private external fun browserLanguage(): String

class Locale(val language: String, val country: String = "", val variant: String = "") {
    fun getLanguage(): String = language
    fun getCountry(): String = country
    fun toLanguageTag(): String = if (language.isEmpty()) "und" else listOf(language, country).filter { it.isNotEmpty() }.joinToString("-")
    override fun toString(): String = listOf(language, country).filter { it.isNotEmpty() }.joinToString("_")
    override fun equals(other: Any?): Boolean = other is Locale && other.language == language && other.country == country && other.variant == variant
    override fun hashCode(): Int = toString().hashCode()

    companion object {
        val ROOT = Locale("")
        val ENGLISH = Locale("en")
        val US = Locale("en", "US")
        val UK = Locale("en", "GB")
        val GERMAN = Locale("de")
        val FRENCH = Locale("fr")
        fun getDefault(): Locale = forLanguageTag(browserLanguage())
        fun forLanguageTag(tag: String): Locale = tag.split('-', '_').let { Locale(it.getOrElse(0) { "" }.lowercase(), it.getOrElse(1) { "" }.uppercase()) }
    }
}

@JsFun("() => crypto.randomUUID()")
private external fun randomUuid(): String

class UUID private constructor(private val text: String) : Comparable<UUID> {
    override fun toString(): String = text
    override fun equals(other: Any?): Boolean = other is UUID && other.text == text
    override fun hashCode(): Int = text.hashCode()
    override fun compareTo(other: UUID): Int = text.compareTo(other.text)

    companion object {
        private val SHAPE = Regex("^[0-9a-fA-F]{1,8}-[0-9a-fA-F]{1,4}-[0-9a-fA-F]{1,4}-[0-9a-fA-F]{1,4}-[0-9a-fA-F]{1,12}$")
        fun randomUUID(): UUID = UUID(randomUuid())
        fun fromString(name: String): UUID {
            require(SHAPE.matches(name)) { "Invalid UUID string: $name" }
            val p = name.split('-'); val w = intArrayOf(8, 4, 4, 4, 12)
            return UUID(p.mapIndexed { i, s -> s.lowercase().padStart(w[i], '0') }.joinToString("-"))
        }
    }
}

class Date(val time: Long = FleetClock.nowMs()) : Comparable<Date> {
    fun getTime(): Long = time
    fun before(o: Date): Boolean = time < o.time
    fun after(o: Date): Boolean = time > o.time
    override fun compareTo(other: Date): Int = time.compareTo(other.time)
    override fun equals(other: Any?): Boolean = other is Date && other.time == time
    override fun hashCode(): Int = time.hashCode()
}
