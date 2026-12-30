package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.json.JSONObject
import com.diegonmarcos.fleet.platform.PureCodec
import java.io.File
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2490 the screens moved from src/main to src/commonMain lose nothing. The inventory (test/resources/screens-port-inventory.json) was read from the
 * Android files before the move: every text literal (labels, keys, test tags), every string resource and every Fin / Kit widget each screen drew.
 */
class ScreensPortParityTest {
    private val inventory = JSONObject(DataFiles.resource("screens-port-inventory.json"))

    private fun screen(name: String): String {
        val path = "src/commonMain/kotlin/com/diegonmarcos/capitalfinterm/ui/$name.kt"
        return listOf(File(path), File("app/$path")).first { it.isFile }.readText()
    }

    private fun list(o: JSONObject, key: String): List<String> = o.getJSONArray(key).let { a -> (0 until a.length()).map { a.getString(it) } }

    @Test fun everyScreenKeepsItsTextsTagsStringsAndWidgets() {
        val names = inventory.keys().asSequence().toList()
        assertEquals(14, names.size)
        val missing = names.flatMap { name ->
            val now = screen(name)
            val was = inventory.getJSONObject(name)
            (list(was, "literals") + list(was, "strings")).filter { "\"$it\"" !in now }.map { "$name text $it" } +
                list(was, "widgets").filter { "$it(" !in now }.map { "$name widget $it" }
        }
        assertTrue(missing.joinToString("; "), missing.isEmpty())
    }

    /** The common forms that replaced java's print what java printed. */
    @Test fun theReplacedJavaCallsAnswerTheSame() {
        for (ms in listOf(0L, 1_798_588_800_000L, 1_798_675_199_999L)) {
            val was = LocalDateTime.ofEpochSecond(ms / 1000, 0, ZoneOffset.UTC).truncatedTo(ChronoUnit.MINUTES).toString() + "Z"
            assertEquals(was, utcMinute(ms / 1000).replace(' ', 'T') + "Z")
        }
        for (sym in listOf("AAPL", "^VIX", "CL=F", "BRK-B", "EURUSD=X", "0700.HK")) assertEquals(URLEncoder.encode(sym, "UTF-8"), PureCodec.encode(sym))
        assertEquals(String.format("%1\$s sent. State now: %2\$s.", "stop", "stopped"), filled("%1\$s sent. State now: %2\$s.", "stop", "stopped"))
    }
}
