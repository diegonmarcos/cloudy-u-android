import com.diegonmarcos.cloudcalc.measure.LfLibrary
import com.diegonmarcos.cloudcalc.num.fmt
import com.diegonmarcos.cloudcalc.sheet.Workbook
import com.diegonmarcos.cloudcalc.sheet.Fmt
import com.diegonmarcos.cloudcalc.tools.Bases
import com.diegonmarcos.cloudcalc.tools.Calendars
import com.diegonmarcos.cloudcalc.tools.ToolCalcs
import com.diegonmarcos.cloudcalc.tools.WorldClockData
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** The answers the JVM gives, asked of the wasm build: the number formats, the exact decimals, the Hijri table and the bignum. */
class LogicOnWasmTest {
    @Test fun numbersPrintAsOnTheJvm() {
        assertEquals("1.01 1,234,567.89 1.235e+09 +2.5", "%.2f %,.2f %.4g %+.1f".fmt(1.005, 1234567.891, 1234567891.0, 2.45))
        assertEquals("0.3333333333", Fmt.general(1.0 / 3))
        assertEquals("1234.5", ToolCalcs.fmt(1234.5))
    }

    @Test fun calendarsAndBases() {
        // 1 Ramadan 1446 AH was 2025-03-01 (Umm al-Qura)
        val u = Calendars.ummAlQura(LocalDate(2025, 3, 1))!!
        assertEquals("1446-9-1", "${u.year}-${u.month}-${u.day}")
        assertEquals("11111111", Bases.format(Bases.parse("ff", 16)!!, 2))
        assertEquals("123456789012345678901234567890", Bases.format(Bases.parse("123456789012345678901234567890", 10)!!, 10))
    }

    @Test fun storedDocumentsReadAndWriteOnWasm() {
        val book = """{"format":"cloud-calc-workbook","v":1,"active":0,"sheets":[{"name":"A","cols":{"1":99},"rows":{},"cells":[{"c":1,"r":2,"v":"x"}]}]}"""
        assertEquals(book, Workbook.fromJson(book)!!.toJson())
        val tags = """[{"name":"Gym","type":"EM4100","id":"0F0368568B","fields":{"a":"1"},"blocks":["00148040"]}]"""
        assertEquals(tags, LfLibrary.toJson(LfLibrary.fromJson(tags)))
    }

    @Test fun accentsFold() {
        val c = WorldClockData.Catalogue(mapOf("BR" to "Brazil"), emptySet(), emptyList(), 0,
            listOf(WorldClockData.City("São Paulo", "BR", "America/Sao_Paulo", -23.5, -46.6, false)), listOf("America/Sao_Paulo"))
        assertEquals(1, WorldClockData.search(c, "sao").size)
    }
}
