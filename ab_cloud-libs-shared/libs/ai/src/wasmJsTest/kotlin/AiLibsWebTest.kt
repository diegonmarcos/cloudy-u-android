import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.superapp.ai.AiC3mlBackend
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiForum
import com.diegonmarcos.superapp.ai.AiMsg
import com.diegonmarcos.superapp.ai.AiRequest
import com.diegonmarcos.superapp.ai.AiUrlHttp
import com.diegonmarcos.superapp.ai.AiWeb
import com.diegonmarcos.superapp.ai.aiWebZone
import com.diegonmarcos.superapp.ai.aiIo
import com.diegonmarcos.superapp.decisions.Decisions
import com.diegonmarcos.superapp.decisions.postWeb
import com.diegonmarcos.superapp.modelcatalogue.ModelCatalogue
import com.diegonmarcos.superapp.texttools.TextToolsClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** #2367 the shared AI libs do on the web what they do on the phone. */
class AiLibsWebTest {
    private class Gateway(val answer: (FleetRequest) -> FleetReply) : FleetHttpEngine {
        val sent = mutableListOf<FleetRequest>()
        override suspend fun send(request: FleetRequest): FleetReply { sent += request; return answer(request) }
    }

    private val answer = """{"choices":[{"message":{"role":"assistant","content":"hello"}}]}"""

    private fun backend() = AiC3mlBackend(AiConfig.NOT_SERVED, "https://gw.example", "test", http = AiUrlHttp)

    private fun chat(backend: AiC3mlBackend) = backend.chat(AiRequest("a/model", listOf(AiMsg("user", "hi")), stream = false)) {}

    @Test
    fun aBlockingChatGoesThroughTheFetchSeam() = runTest {
        val gw = Gateway { FleetReply(200, answer) }
        val reply = aiIo(gw) { chat(backend()) }
        assertEquals("hello", reply.text)
        assertEquals(1, gw.sent.size)
        assertEquals("https://gw.example/v1/chat/completions", gw.sent[0].url)
        assertEquals("test", gw.sent[0].headers["X-C3-Service"])
    }

    @Test
    fun anUnreachableGatewayIsATransportError() = runTest {
        val reply = aiIo(Gateway { FleetReply(-1, "TypeError") }) { chat(backend()) }
        assertTrue(reply.transport)
        assertEquals("TypeError", reply.error)
    }

    @Test
    fun theFleetGatewaysSignInPageIsNotItsAnswer() = runTest {
        AiWeb.gatewayUrl = "https://gw.example"
        try {
            val gw = Gateway { FleetReply(200, "<html></html>", mapOf("content-type" to "text/html; charset=utf-8")) }
            val reply = aiIo(gw) { chat(backend()) }
            assertTrue(reply.error.orEmpty().contains("did not let this browser in"), reply.error)
            assertTrue(gw.sent.single().anonymous)
        } finally { AiWeb.gatewayUrl = "" }
    }

    @Test
    fun theThreadsDayPillsAndClock() {
        val at = 1_758_292_200_000L // 2025-09-19 14:30 UTC
        val rows = AiForum.rows(listOf(AiMsg("user", "q", at = at)), aiWebZone { 0L }, at, 0L)
        assertEquals("Today", (rows.first() as AiForum.Row.Separator).label)
        assertEquals("14:30", AiForum.time(at, aiWebZone { 0L }))
    }

    @Test
    fun pricesPrintAsOnThePhone() {
        assertEquals("$1.28", ModelCatalogue.usd(1.28))
        assertEquals("$0.0126", ModelCatalogue.usd(0.0126))
        assertEquals("$0.90", ModelCatalogue.usd(0.9))
        assertEquals("$0.123", ModelCatalogue.usd(0.12345))
        assertEquals("free", ModelCatalogue.usd(0.0))
    }

    @Test
    fun theTextToolsSayTheyAreNotOnTheWeb() {
        val r = TextToolsClient().enhance("text")
        assertFalse(r.ok)
        assertEquals(TextToolsClient.NOT_ON_WEB, r.error)
    }

    @Test
    fun aDecisionIsReadFromTheFetchedReply() = runTest {
        val gw = Gateway { FleetReply(200, """{"answers":{"q":{"type":"noul","noul":0.75}}}""") }
        val questions = buildJsonObject { putJsonObject("q") { put("type", "noul") } }
        val d = Decisions.postWeb(gw, "https://d.example/decide", 1000, "tok", "m", JsonPrimitive("state"), questions)
        assertTrue(d.ok, d.error)
        assertEquals("yes", d.options("q").first().label)
        assertEquals("tok", gw.sent.single().bearer)
    }
}
