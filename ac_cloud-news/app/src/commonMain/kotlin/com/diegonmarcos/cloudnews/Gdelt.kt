package com.diegonmarcos.cloudnews

import com.diegonmarcos.superapp.news.core.GdeltArticle
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The words of the redesigned News sub-pages. */
object GdeltText {
    const val PAPERS_TITLE = "Top Headlines"
    const val PAPERS_LEAD = "Direct "
    const val PAPERS_TAIL = " sources · Today"
    const val WIRE_TITLE = "GDELT Global Wire"
    const val WIRE_LEAD = "Self-hosted GDELT · articles, timeline, tone"
    const val REFRESH = "Refresh"
    const val WIRE = "Wire"
    const val HERO = "Hero"
    const val HORIZONTAL = "Horizontal"
    const val ALL = "All"
    const val THEMES = "Themes"
    const val COUNTRY = "Source country"
    const val LANGUAGE = "Language"
    const val TONE = "Tone"
    const val NEGATIVE = "Negative"
    const val ANY = "Any"
    const val POSITIVE = "Positive"
    const val NEUTRAL = "Neutral"
    const val NEWEST = "Newest"
    const val MENTIONS_SORT = "Most mentions"
    const val NEGATIVE_SORT = "Most negative"
    const val POSITIVE_SORT = "Most positive"
    const val GOLDSTEIN = "Goldstein"
    const val REPORTS = " reports"
    const val NO_MATCH = "No reports for these filters."
    const val CLEAR = "Clear filters"
    const val POS = "Pos"
    const val NEG = "Neg"
    const val MENTIONS = "Mentions"
    const val SOURCES = " sources"
    const val SCORES = "Scores (GDELT GKG tone)"
    const val POLARITY = "Polarity"
    const val ACTIVITY = "Activity density"
    const val WORDS = "Word count"
    const val EVENT = "Event (GDELT 2.0 events)"
    const val CAMEO = "CAMEO root"
    const val QUAD = "Quad class"
    const val GOLDSTEIN_SCALE = "(−10 conflict … +10 cooperation)"
    const val SOURCE_COUNT = "Sources"
    const val ARTICLE_COUNT = "Articles"
    const val LOCATIONS = "Locations"
    const val PEOPLE = "People"
    const val ORGANISATIONS = "Organisations"
    const val DOMAIN = "Domain"
    const val CHANNEL = "Channel"
    const val PUBLISHED = "Published"
    const val IMAGE = "Image"
    const val IMAGE_YES = "yes (sharing image)"
    const val IMAGE_NONE = "none"
    const val LINK = "Link"
    const val OPEN = "Open"
    const val SHARE = "Share"
    const val COPY = "Copy link"
    const val DEMO_LINKS = "Demo mode opens no links."
    const val SENTIMENT = "Sentiment"
    const val SENTIMENT_LEAD = "What kind of news, and how it feels · GDELT tone and events"
    const val LOADING_SENTIMENT = "Loading sentiment…"
    const val TOO_FEW = "Not enough articles in this range."
    const val ARTICLES = "Articles"
    const val AVG_TONE = "Average tone"
    const val AVG_GOLDSTEIN = "Avg Goldstein"
    const val MOOD = "Mood of the news"
    const val BY_KIND = "By kind of news"
    const val KIND_NOTE = "Kinds group the GDELT themes of each article; an article can count in two kinds."
    const val BY_QUAD = "By event class (CAMEO quad class)"
    const val QUAD_NOTE = "share of events · average Goldstein"
    const val RISING = "Rising themes"
    const val FALLING = "Falling themes"
    const val BY_COUNTRY = "By source country"
    const val BY_OUTLET = "By outlet"
    const val EXTREMES = "Extremes in this range"
    const val NOT_RETURNED = "The source returned no such field for these articles."
    const val TRACK = "Track"
    const val SEARCH_HINT = "Search any topic, actor, or region…"
    const val TRACKED = "Topic added to Configs › News › Topics: "
    const val DEMO_PILL = "Demo: "
}

data class Place(val name: String, val country: String)

/** The GKG and event fields of one article; every one of them may be absent, and an absent one is never made up. */
data class Gkg(
    val summary: String = "",
    val themes: List<String> = emptyList(),
    val locations: List<Place> = emptyList(),
    val persons: List<String> = emptyList(),
    val organizations: List<String> = emptyList(),
    val positive: Double? = null,
    val negative: Double? = null,
    val polarity: Double? = null,
    val activity: Double? = null,
    val words: Int? = null,
    val cameo: String = "",
    val quad: Int? = null,
    val goldstein: Double? = null,
    val mentions: Int? = null,
    val sources: Int? = null,
    val articles: Int? = null,
)

private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()
private fun JsonObject.number(key: String): Double? = str(key).toDoubleOrNull()
private fun JsonObject.list(key: String): List<String> = (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) }

val GdeltArticle.fields: Gkg get() {
    val o = gkg ?: return Gkg()
    return Gkg(
        summary = o.str("summary"),
        themes = o.list("themes"),
        locations = (o["locations"] as? JsonArray).orEmpty().mapNotNull {
            when (it) {
                is JsonObject -> Place(it.str("name"), it.str("country"))
                is JsonPrimitive -> Place(it.content, "")
                else -> null
            }
        }.filter { it.name.isNotBlank() },
        persons = o.list("persons"),
        organizations = o.list("organizations"),
        positive = o.number("positive"),
        negative = o.number("negative"),
        polarity = o.number("polarity"),
        activity = o.number("activity_density"),
        words = o.number("word_count")?.roundToInt(),
        cameo = o.str("cameo_root"),
        quad = o.number("quad_class")?.roundToInt()?.takeIf { it in 1..4 },
        goldstein = o.number("goldstein"),
        mentions = o.number("mentions")?.roundToInt(),
        sources = o.number("sources")?.roundToInt(),
        articles = o.number("articles")?.roundToInt(),
    )
}

/** GDELT's four CAMEO quad classes, by number from 1. */
val QUAD_NAMES = listOf("Verbal cooperation", "Material cooperation", "Verbal conflict", "Material conflict")

private val COUNTRIES = ("United States:US,United Kingdom:GB,Germany:DE,France:FR,Spain:ES,Japan:JP,Qatar:QA,Hong Kong:HK,Australia:AU,China:CN," +
    "India:IN,Russia:RU,Ukraine:UA,Italy:IT,Canada:CA,Brazil:BR,Mexico:MX,Israel:IL,Iran:IR,Egypt:EG,Norway:NO,Sweden:SE,Netherlands:NL," +
    "Switzerland:CH,Austria:AT,Belgium:BE,Poland:PL,Turkey:TR,South Africa:ZA,Saudi Arabia:SA,United Arab Emirates:AE,Argentina:AR," +
    "Portugal:PT,Ireland:IE,South Korea:KR,Singapore:SG,Nigeria:NG,Kenya:KE,Pakistan:PK,Indonesia:ID,Denmark:DK,Finland:FI,Greece:GR")
    .split(',').associate { it.substringBefore(':') to it.substringAfter(':') }

/** The two-letter code of a country name (or the code itself); blank when not known. */
fun countryCode(name: String): String = COUNTRIES[name] ?: name.takeIf { n -> n.length == 2 && n.all { it in 'A'..'Z' } }.orEmpty()

/** The flag emoji of a country, a globe when it is not known. */
fun flagOf(country: String): String {
    val code = countryCode(country)
    if (code.isEmpty()) return "🌐"
    // regional indicator symbols: U+1F1E6 + letter, as a surrogate pair
    return code.map { "\uD83C" + ('\uDDE6' + (it - 'A')) }.joinToString("")
}

/** The kinds of news and the GKG theme prefixes each one groups. */
val KINDS: List<Pair<String, List<String>>> = listOf(
    "Politics & government" to listOf("GENERAL_GOVERNMENT", "LEADER", "ELECTION", "LEGISLATION", "USPEC_POLITICS", "EPU_POLICY"),
    "Conflict & security" to listOf("ARMEDCONFLICT", "MILITARY", "TERROR", "SECURITY_SERVICES", "KILL", "MARITIME"),
    "Economy & business" to listOf("ECON_", "EPU_ECONOMY"),
    "Markets & finance" to listOf("ECON_STOCKMARKET", "ECON_INTEREST", "ECON_CURRENCY", "ECON_BOND", "ECON_CENTRALBANK"),
    "Technology & science" to listOf("SCIENCE", "TECH", "CYBER", "WB_133_INFORMATION"),
    "Climate & energy" to listOf("ENV_", "WB_ENERGY", "ENERGY", "NATURAL_DISASTER"),
    "Health" to listOf("HEALTH", "MEDICAL", "TAX_DISEASE", "WB_HEALTH"),
    "Crime & justice" to listOf("CRIME", "ARREST", "TRIAL", "CORRUPTION", "KIDNAP"),
    "Society & protest" to listOf("PROTEST", "UNREST", "STRIKE", "REFUGEES", "EDUCATION", "TAX_FNCACT"),
    "Culture" to listOf("MEDIA_", "ARTS", "CULTURE"),
    "Sport" to listOf("SPORT"),
)

fun inKind(themes: List<String>, kind: String): Boolean {
    val prefixes = KINDS.firstOrNull { it.first == kind }?.second ?: return false
    return themes.any { t -> prefixes.any { t.uppercase().startsWith(it) } }
}

enum class WireSort(val label: String) {
    NEWEST(GdeltText.NEWEST), MENTIONS(GdeltText.MENTIONS_SORT), NEGATIVE(GdeltText.NEGATIVE_SORT), POSITIVE(GdeltText.POSITIVE_SORT),
    GOLDSTEIN(GdeltText.GOLDSTEIN),
}

/** What News > GDELT and News > Sentiment narrow the wire by; blank and 0 mean everything. [tone] is -1, 0 or 1. */
data class WireFilters(
    val hours: Int = 0, val theme: String = "", val country: String = "", val language: String = "", val tone: Int = 0,
    val outlet: String = "", val kind: String = "", val sort: WireSort = WireSort.NEWEST,
) {
    fun matches(a: GdeltArticle, now: Long): Boolean {
        val g = a.fields
        val t = a.tone
        return (hours == 0 || (parseSeenDate(a.seendate) ?: 0L) >= now - hours * 3_600_000L) &&
            (theme.isEmpty() || theme in g.themes) &&
            (country.isEmpty() || a.sourcecountry == country) &&
            (language.isEmpty() || a.language == language) &&
            (tone == 0 || (t != null && if (tone > 0) toneBucket(t) > 2 else toneBucket(t) < 2)) &&
            (outlet.isEmpty() || a.domain == outlet) &&
            (kind.isEmpty() || inKind(g.themes, kind))
    }

    /** The filtered wire in the chosen order; an article without the sorted field goes last. */
    fun apply(items: List<GdeltArticle>, now: Long): List<GdeltArticle> {
        val kept = items.filter { matches(it, now) }.sortedByDescending { parseSeenDate(it.seendate) ?: 0L }
        return when (sort) {
            WireSort.NEWEST -> kept
            WireSort.MENTIONS -> kept.sortedByDescending { it.fields.mentions ?: Int.MIN_VALUE }
            WireSort.NEGATIVE -> kept.sortedBy { it.tone ?: Double.MAX_VALUE }
            WireSort.POSITIVE -> kept.sortedByDescending { it.tone ?: -Double.MAX_VALUE }
            WireSort.GOLDSTEIN -> kept.sortedByDescending { it.fields.goldstein ?: -Double.MAX_VALUE }
        }
    }

    val narrowed: Boolean get() = copy(sort = WireSort.NEWEST) != WireFilters()
}

enum class SentimentRange(val label: String, val hours: Int, val bucketHours: Int, val unit: String) {
    DAY("Last 24h", 24, 1, "by hour"), THREE("Last 3 days", 72, 6, "every 6 hours"), WEEK("Last 7 days", 168, 24, "by day"),
}

/** One row of a breakdown: how much of the range it is (percent), its average tone and Goldstein, and the change in count. */
data class Slice(val name: String, val count: Int, val share: Int, val tone: Double?, val goldstein: Double?, val change: Int)

data class Sentiment(
    val count: Int, val previousCount: Int, val tone: Double?, val previousTone: Double?, val goldstein: Double?, val previousGoldstein: Double?,
    val positive: Int, val neutral: Int, val negative: Int,
    /** Average tone per bucket, oldest first; a bucket without a toned article is left out. */
    val line: List<Double>,
    val kinds: List<Slice>, val quads: List<Slice>, val rising: List<Slice>, val falling: List<Slice>,
    val countries: List<Slice>, val outlets: List<Slice>, val mostPositive: List<GdeltArticle>, val mostNegative: List<GdeltArticle>,
)

private fun List<Double>.mean(): Double? = if (isEmpty()) null else sum() / size

private fun percent(part: Int, whole: Int): Int = if (whole == 0) 0 else (part * 100.0 / whole).roundToInt()

private fun slices(now: List<GdeltArticle>, before: List<GdeltArticle>, keys: (GdeltArticle) -> List<String>): List<Slice> {
    val mine = now.flatMap { a -> keys(a).distinct().map { it to a } }.groupBy({ it.first }, { it.second })
    val old = before.flatMap { keys(it).distinct() }.groupingBy { it }.eachCount()
    return (mine.keys + old.keys).map { k ->
        val list = mine[k].orEmpty()
        Slice(
            k, list.size, percent(list.size, now.size), list.mapNotNull { it.tone }.mean(), list.mapNotNull { it.fields.goldstein }.mean(),
            list.size - (old[k] ?: 0),
        )
    }
}

/** Every figure of News > Sentiment for [range] ending at [now], next to the range before it. */
fun sentimentOf(items: List<GdeltArticle>, filters: WireFilters, range: SentimentRange, now: Long): Sentiment {
    val span = range.hours * 3_600_000L
    val wide = filters.copy(hours = 0)
    val dated = items.filter { wide.matches(it, now) }.mapNotNull { a -> parseSeenDate(a.seendate)?.let { it to a } }
    val mine = dated.filter { it.first > now - span && it.first <= now }
    val current = mine.map { it.second }
    val previous = dated.filter { it.first > now - 2 * span && it.first <= now - span }.map { it.second }
    val toned = current.mapNotNull { it.tone }
    val positive = percent(toned.count { toneBucket(it) > 2 }, toned.size)
    val negative = percent(toned.count { toneBucket(it) < 2 }, toned.size)
    val bucket = range.bucketHours * 3_600_000L
    val line = (range.hours / range.bucketHours - 1 downTo 0).mapNotNull { i ->
        mine.filter { it.first > now - (i + 1) * bucket && it.first <= now - i * bucket }.mapNotNull { it.second.tone }.mean()
    }
    val themes = slices(current, previous) { it.fields.themes }
    return Sentiment(
        current.size, previous.size, toned.mean(), previous.mapNotNull { it.tone }.mean(),
        current.mapNotNull { it.fields.goldstein }.mean(), previous.mapNotNull { it.fields.goldstein }.mean(),
        positive, if (toned.isEmpty()) 0 else maxOf(0, 100 - positive - negative), negative, line,
        kinds = slices(current, previous) { a -> KINDS.map { it.first }.filter { inKind(a.fields.themes, it) } }
            .filter { it.count > 0 }.sortedByDescending { it.count },
        quads = slices(current.filter { it.fields.quad != null }, emptyList()) { a -> listOfNotNull(a.fields.quad?.let { QUAD_NAMES[it - 1] }) }
            .sortedBy { QUAD_NAMES.indexOf(it.name) },
        rising = themes.filter { it.change > 0 }.sortedByDescending { it.change }.take(3),
        falling = themes.filter { it.change < 0 }.sortedBy { it.change }.take(3),
        countries = slices(current, emptyList()) { listOfNotNull(it.sourcecountry.takeIf(String::isNotBlank)) }.sortedByDescending { it.count }.take(8),
        outlets = slices(current, emptyList()) { listOfNotNull(it.domain.takeIf(String::isNotBlank)) }.sortedByDescending { it.count }.take(8),
        mostPositive = current.filter { it.tone != null }.sortedByDescending { it.tone }.take(3),
        mostNegative = current.filter { it.tone != null }.sortedBy { it.tone }.take(3),
    )
}
