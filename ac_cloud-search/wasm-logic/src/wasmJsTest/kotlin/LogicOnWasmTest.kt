import com.diegonmarcos.cloudsearch.core.Chat
import com.diegonmarcos.cloudsearch.core.Listing
import com.diegonmarcos.cloudsearch.core.Parsers
import com.diegonmarcos.cloudsearch.core.Templates
import com.diegonmarcos.cloudsearch.core.agents.BudgetLedger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// #2353 what differs between the two platforms, held to the JVM's answers, plus one rule of the common code.
class LogicOnWasmTest {
    @Test fun urlEncodingIsTheJvms() {
        assertEquals("a%20b%26c%3Dd%2F%C3%BC%21%27%28%29%7E*-._", Templates.enc("a b&c=d/ü!'()~*-._"))
    }

    @Test fun isoDayIsMidnightUtcOrNull() {
        assertEquals(1_791_417_600_000L, Parsers.isoDay("2026-10-08T12:00"))
        assertNull(Parsers.isoDay("2026-02-30"))
        assertNull(Parsers.isoDay("soon"))
    }

    @Test fun moneyHasFourDecimals() {
        assertEquals("$0.0012", BudgetLedger.usd(0.0012))
    }

    @Test fun sessionsGroupByDay() {
        assertEquals(Chat.Bucket.TODAY, Chat.bucketOfDays(10, 10))
        assertEquals(Chat.Bucket.PREVIOUS_7_DAYS, Chat.bucketOfDays(3, 10))
        assertEquals(Chat.Bucket.OLDER, Chat.bucketOfDays(2, 10))
    }

    // #2463 the kotlinx JSON keeps every field of a saved listing, on this platform too.
    @Test fun aSavedListingKeepsEveryField() {
        val l = Listing("1", "s", "t", "u • v", 12.5, "EUR", "h", "https://x/1", null, 1_791_417_600_000L, true, "Bonn", false, listOf("a", "b"))
        assertEquals(l, Listing.fromJson(l.toJson().toString()))
    }
}
