package com.diegonmarcos.cloudsuperintel.specialists

import com.diegonmarcos.superapp.aiengine.AiRoute
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2336 the binder's route(): gateway first, this phone when no gateway road answers or the policy says local; a refusal
 * about the request stays a refusal; and the service that serves it is closed to any app not signed with the fleet key.
 */
class MlRouterTest {
    private val request = """{"task":"nlp/lang-detect","payload":{"text":"hola"},"options":{}}"""
    private val gatewayOk = """{"task":"nlp/lang-detect","result":{"lang":"spa"},"route_taken":"gateway:local"}"""
    private val phone = """{"result":{},"route_taken":"device:si"}"""
    private val sent = ArrayList<String>()

    private fun gateway(answer: () -> Pair<Int, String>) =
        AiRoute("http://gw.mesh:4190", "", { null }, "si-engine", { _, _, body -> sent += body; answer() })

    private fun taken(answer: String) = JSONObject(answer).optString("route_taken")

    @Test fun theGatewayAnswersWhenItIsUp() {
        assertEquals("gateway:local", taken(SpecialistsCore.dispatch(request, gateway { 200 to gatewayOk }) { phone }))
        assertEquals(1, sent.size)
    }

    @Test fun thePhoneAnswersWhenTheGatewayIsDown() {
        assertEquals("device:si", taken(SpecialistsCore.dispatch(request, gateway { throw java.net.ConnectException("down") }) { phone }))
        assertEquals("device:si", taken(SpecialistsCore.dispatch(request, gateway { 503 to """{"error":{"type":"switched_off","message":"off"}}""" }) { phone }))
    }

    @Test fun aLocalPolicyNeverLeavesThePhone() {
        val local = """{"task":"nlp/lang-detect","payload":{},"options":{"policy":"local"}}"""
        assertEquals("device:si", taken(SpecialistsCore.dispatch(local, gateway { 200 to gatewayOk }) { phone }))
        assertTrue(sent.isEmpty())
    }

    @Test fun aRefusalAboutTheRequestIsNotRetriedOnThePhone() {
        val out = SpecialistsCore.dispatch(request, gateway { 422 to """{"error":{"type":"blocked_pii","message":"no"}}""" }) { phone }
        assertEquals("blocked_pii", JSONObject(out).getJSONObject("error").getString("type"))
    }

    @Test fun anUntrustedCallerIsRefusedByThePlatform() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val service = Regex("<service[^>]*?android:name=\"\\.engine\\.EngineService\"[^>]*>").find(manifest)!!.value
        assertTrue(service, service.contains("android:permission=\"com.diegonmarcos.cloud.permission.CONSTELLATION_DATA\""))
        val declared = File("../../ab_cloud-libs-shared/libs/ai-engine/src/main/AndroidManifest.xml").readText()
        assertTrue("the permission is signature-level", Regex("<permission[^>]*CONSTELLATION_DATA[^>]*protectionLevel=\"signature\"").containsMatchIn(declared.replace('\n', ' ')))
    }
}
