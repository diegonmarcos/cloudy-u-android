package com.diegonmarcos.cloudwebserver

import com.diegonmarcos.cloudwebserver.ui.ExposureModel
import com.diegonmarcos.cloudwebserver.json.JSONArray
import com.diegonmarcos.cloudwebserver.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2156 the reading of the exposure route: the real mode, never the setting, and a changer answer that shows the real result. */
class ExposureModelTest {
    private fun svc(id: String, mode: String?, label: String, configured: String, matches: Boolean, auth: Boolean? = false) = JSONObject()
        .put("id", id).put("label", id).put("note", "n").put("mode", mode ?: JSONObject.NULL).put("mode_label", label).put("scope", "mesh").put("auth", auth ?: JSONObject.NULL)
        .put("configured", configured).put("configured_label", configured).put("matches", matches).put("reason", "").put("changeable", true)
        .put("allowed", JSONArray().put(JSONObject().put("id", "local").put("label", "Local").put("needs_confirm", false)).put(JSONObject().put("id", "web_open").put("label", "Web NO auth").put("needs_confirm", true)))
        .put("listeners", JSONArray().put(JSONObject().put("scope", "mesh").put("addr", "10.0.0.10").put("port", 8004).put("up", true))).put("tools", JSONObject.NULL)

    @Test fun `the shown mode is the real one and a difference from the setting is said`() {
        val s = ExposureModel.services(JSONObject().put("services", JSONArray().put(svc("api", "mesh_open", "Mesh only, no auth", "mesh_auth", false))))[0]
        assertEquals("mesh_open", s.mode)
        assertTrue(ExposureModel.line(s), ExposureModel.line(s).contains("asked: mesh_auth"))
        assertTrue(ExposureModel.safe(s))
        assertEquals(8004, s.listeners[0].port)
        assertNull(s.tools)
    }

    @Test fun `web without auth and not listening are red, everything else gated is green`() {
        fun safe(mode: String?) = ExposureModel.safe(ExposureModel.services(JSONObject().put("services", JSONArray().put(svc("x", mode, "l", "local", true))))[0])
        assertFalse(safe("web_open")); assertFalse(safe(null))
        for (m in listOf("local", "mesh_open", "mesh_auth", "web_auth")) assertTrue(m, safe(m))
    }

    @Test fun `the no-auth web mode is the only one that needs the confirmation`() {
        val s = ExposureModel.services(JSONObject().put("services", JSONArray().put(svc("pages", "local", "Local", "local", true))))[0]
        assertEquals(listOf(false, true), s.allowed.map { it.needsConfirm })
        assertEquals("web-without-auth", ExposureModel.CONFIRM)
    }

    @Test fun `the answer of a change names the real mode`() {
        assertEquals("Applied: Mesh only, no auth", ExposureModel.result(JSONObject().put("applied", true).put("mode_label", "Mesh only, no auth")))
        val r = ExposureModel.result(JSONObject().put("applied", false).put("requested", "web_auth").put("mode_label", "Local only").put("reason", "asked web, real local"))
        assertTrue(r, r.contains("web_auth") && r.contains("Local only") && r.contains("asked web"))
    }
}
