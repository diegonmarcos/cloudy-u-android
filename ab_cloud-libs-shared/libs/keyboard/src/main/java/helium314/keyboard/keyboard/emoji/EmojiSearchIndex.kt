// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

/**
 * #2162 The emoji page search source: the CLDR English names and keywords that ship in the APK
 * (assets/emoji-search/search_en.tsv, one `emoji TAB name TAB kw1|kw2` row each, built by tools/gen-emoji-search-data.py).
 * It needs no locale dictionary (the emoji dictionaries live in an optional companion APK, so before this the panel
 * had nothing to search and only the sticker lookup of the old bar answered). It returns EMOJI strings only; stickers
 * and GIFs are never part of it.
 */
object EmojiSearchIndex {
    class Entry(val emoji: String, val name: String, val keywords: List<String>) {
        val nameWords: List<String> = EmojiSearchQuery.terms(name)
        val keywordWords: List<String> = keywords.flatMap { EmojiSearchQuery.terms(it) }
    }

    const val ASSET = "emoji-search/search_en.tsv"
    const val MAX_RESULTS = 60

    fun parse(lines: Sequence<String>): List<Entry> = lines.mapNotNull {
        val c = it.split('\t')
        if (c.size < 2 || c[0].isEmpty()) null
        else Entry(c[0], c[1], c.getOrElse(2) { "" }.split('|').filter { k -> k.isNotBlank() })
    }.toList()

    /** Text presentation selector, dropped so "❤" and "❤️" are the same emoji. */
    fun normalize(emoji: String) = emoji.replace("\uFE0F", "")

    /**
     * Every typed word must start a word of the name or of the keywords. Name matches rank above keyword-only matches,
     * exact words above prefixes; the order of the index (CLDR order) breaks ties. [display] maps a normalized emoji to
     * the form the panel draws (null: the panel has no such emoji, it is skipped).
     */
    fun search(entries: List<Entry>, query: String, display: (String) -> String? = { it }): List<String> {
        val terms = EmojiSearchQuery.terms(query)
        if (terms.isEmpty()) return emptyList()
        return entries.mapIndexedNotNull { i, e ->
            var score = 0
            for (t in terms) {
                val s = when {
                    e.nameWords.any { it == t } -> 4
                    e.nameWords.any { it.startsWith(t) } -> 3
                    e.keywordWords.any { it == t } -> 2
                    e.keywordWords.any { it.startsWith(t) } -> 1
                    else -> return@mapIndexedNotNull null
                }
                score += s
            }
            Triple(e, score, i)
        }.sortedWith(compareBy({ -it.second }, { it.third }))
            .mapNotNull { display(normalize(it.first.emoji)) }
            .distinct().take(MAX_RESULTS)
    }
}
