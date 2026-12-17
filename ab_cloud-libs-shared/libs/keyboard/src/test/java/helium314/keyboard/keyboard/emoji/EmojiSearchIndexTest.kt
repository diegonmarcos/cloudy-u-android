// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2162 the emoji page search returns emojis (names and keywords), never stickers, with no dictionary installed. */
class EmojiSearchIndexTest {
    private val entries = EmojiSearchIndex.parse(File("src/main/assets/" + EmojiSearchIndex.ASSET).readLines().asSequence())

    private fun isEmoji(s: String) = s.codePoints().anyMatch { it > 0xFF }

    @Test fun theBundledDataIsLoaded() {
        assertTrue(entries.size > 1500)
    }

    @Test fun searchByNameFindsTheEmoji() {
        val r = EmojiSearchIndex.search(entries, "red heart")
        assertEquals("\u2764", EmojiSearchIndex.normalize(r.first()))
    }

    @Test fun searchByKeywordAndPrefixFindsTheEmoji() {
        assertTrue(EmojiSearchIndex.search(entries, "pizza").contains("\uD83C\uDF55"))
        assertTrue(EmojiSearchIndex.search(entries, "piz").contains("\uD83C\uDF55"))
        assertTrue(EmojiSearchIndex.search(entries, "LAUGH").contains("\uD83D\uDE00"))
    }

    @Test fun everyResultIsAnEmojiAndNeverASticker() {
        listOf("cat", "heart", "smile", "sticker", "pack", "flag").forEach { q ->
            val r = EmojiSearchIndex.search(entries, q)
            assertTrue("$q has results", r.isNotEmpty() || q == "sticker" || q == "pack")
            r.forEach { assertTrue("'$it' is an emoji string, not a pack or file name", isEmoji(it) && !it.contains("://") && !it.any { c -> c.isLetter() && c.code < 0x80 }) }
        }
    }

    @Test fun blankAndUnknownQueriesGiveNothing() {
        assertTrue(EmojiSearchIndex.search(entries, "").isEmpty())
        assertTrue(EmojiSearchIndex.search(entries, "   ").isEmpty())
        assertTrue(EmojiSearchIndex.search(entries, "zzzzqqq").isEmpty())
    }

    @Test fun everyTypedWordMustMatch() {
        assertTrue(EmojiSearchIndex.search(entries, "red heart").size < EmojiSearchIndex.search(entries, "heart").size)
    }

    @Test fun theDisplayMapDropsEmojiThePanelHasNot() {
        assertTrue(EmojiSearchIndex.search(entries, "pizza") { null }.isEmpty())
        assertEquals(listOf("X"), EmojiSearchIndex.search(entries, "pizza") { "X" })
    }

    @Test fun theIndexHasNoStickerOrGifSource() {
        val src = File("src/main/java/helium314/keyboard/keyboard/emoji/EmojiSearchIndex.kt").readText()
        assertFalse(Regex("StickerRepo|MediaItem|GifProvider|MediaRuntime").containsMatchIn(src))
    }

    @Test fun parseSkipsBrokenRows() {
        val e = EmojiSearchIndex.parse(sequenceOf("\uD83C\uDF55\tpizza\tcheese|slice", "", "noTab", "\tnoemoji\tx"))
        assertEquals(1, e.size)
        assertEquals(listOf("cheese", "slice"), e[0].keywords)
    }
}
