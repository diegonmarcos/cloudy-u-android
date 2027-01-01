package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2503 Settings field parity, the Topics row and Telegram link, and the router declaration and its live state, against build.json. */
class Si2503Test {
    /** Every page Settings listed before is still under the app's own Configs, before the shared tail. */
    @Test fun everyFormerSettingsPageIsUnderAppsConfigs() {
        assertEquals(listOf("models", "backend", "general", "perms", "about"), Data.pages(Decl.SECTION_CONFIGS))
        assertTrue(Data.pages(Decl.SECTION_CONFIGS).containsAll(listOf("models", "backend", "about")))
    }

    @Test fun topicsRowIsLocalTelegramNotebook() {
        assertEquals(listOf(Decl.PAGE_TOPICS, Decl.PAGE_TELEGRAM, Decl.PAGE_NOTEBOOK), Data.pages(Decl.SECTION_TOPICS))
        assertEquals(listOf("Local", "Telegram", "Notebook"), Data.labels(Decl.SECTION_TOPICS))
    }

    @Test fun telegramLinkComesFromTheDeclaration() {
        val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
        assertEquals("fleet/superintel-telegram", decl.telegramDataset)
        assertEquals("https://t.me/c/1/2", TopicsDecl.telegramUrl("""{"schemaVersion":1,"url":"https://t.me/c/1/2"}"""))
        assertEquals("", TopicsDecl.telegramUrl("not json"))
    }

    private fun declared(): RouterDecl {
        val ui = Data.buildJson().getJSONObject("ui").getJSONArray("sections")
        for (i in 0 until ui.length()) ui.getJSONObject(i).takeIf { it.getString("id") == Decl.SECTION_MODELS }
            ?.put("data", org.json.JSONObject().put("api_providers", Data.buildJson().getJSONObject("api_providers")))
        return RouterDecl.fromSections(ui.toString()).single()
    }

    @Test fun routerIsDeclaredWithEndpointsAuthAndRoutes() {
        val r = declared()
        assertEquals("c3-ml-routing-api", r.service)
        assertTrue(r.auth.isNotBlank())
        assertTrue(r.routes.isNotEmpty())
        assertTrue(r.endpoints.map { it.path }.containsAll(listOf("/health", "/v1/models", "/v1/experts", "/v1/chat/completions", "/v1/route")))
    }

    @Test fun statusIsWhatEachDoorAnswers() {
        val doors = SpecialistsCore.doors("http://mesh", "https://pub", "t")
        val s = RouterStatus.probe(doors) { url, _ ->
            when {
                url.startsWith("http://mesh") -> SpecialistsCore.Answer(0, null)
                url.endsWith("/health") -> SpecialistsCore.Answer(200, "{}")
                url.endsWith("/v1/models") -> SpecialistsCore.Answer(200, """{"data":[{"id":"a"},{"id":"b"}]}""")
                else -> SpecialistsCore.Answer(500, null)
            }
        }
        assertFalse(s.doors[0].up)
        assertTrue(s.doors[1].up)
        assertEquals(listOf("a", "b"), s.models)
        assertNull(s.experts)
    }

    @Test fun noDoorUpListsNothing() {
        val s = RouterStatus.probe(SpecialistsCore.doors("http://mesh", "", null)) { _, _ -> SpecialistsCore.Answer(503, null) }
        assertEquals(503, s.doors.single().code)
        assertNull(s.models)
    }
}
