package com.diegonmarcos.superapp.network

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DnsRouter2516Test {
    private val d = FleetDns.decl
    private val fleet = d.meshResolvers

    private fun chain(preset: String, fallbacks: List<String> = emptyList(), routed: Boolean = false): List<String> {
        val s = FleetDns.routerSpec(d, preset, fallbacks, fleet, routed)
        if (s.isEmpty()) return emptyList()
        val c = JSONObject(s).getJSONArray("chain")
        return (0 until c.length()).map { c.getJSONObject(it) }.map { o ->
            (if (o.optBoolean("mesh")) "mesh " else if (o.has("tls")) "dot " else "plain ") + o.getString("ip")
        }
    }

    @Test fun privateOnlyAsksTheMeshThenTheDeclaredPublicResolvers() =
        assertEquals(fleet.map { "mesh $it" } + d.publicResolvers.map { "plain $it" }, chain("private_only"))

    @Test fun privateWithFallbacksGoesEncryptedBeforePlain() {
        val p = d.presets.first { it.fallbackAllowed }
        val c = chain(p.id, p.defaultFallbacks)
        assertEquals(fleet.map { "mesh $it" }, c.take(fleet.size))
        assertTrue(c.indexOfFirst { it.startsWith("dot ") } in fleet.size until c.indexOfFirst { it.startsWith("plain ") })
    }

    @Test fun mirrorIsOffAndAPublicPresetKeepsTheMeshOnlyWhenRouted() {
        assertEquals(emptyList<String>(), chain(d.presets.first { it.kind == FleetDns.KIND_MIRROR }.id))
        val pub = d.presets.first { it.kind == FleetDns.KIND_PUBLIC && it.available }.id
        assertTrue(chain(pub).none { it.startsWith("mesh ") })
        assertEquals("mesh ${fleet[0]}", chain(pub, routed = true)[0])
    }
}
