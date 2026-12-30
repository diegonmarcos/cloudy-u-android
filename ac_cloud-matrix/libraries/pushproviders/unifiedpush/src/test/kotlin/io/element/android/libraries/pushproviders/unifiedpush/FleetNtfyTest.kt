/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.unifiedpush

import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FleetNtfyTest {
    private val context = InstrumentationRegistry.getInstrumentation().context

    @Test
    fun `there is a distributor even with no distributor app installed`() {
        assertThat(DefaultUnifiedPushDistributorProvider(context).getDistributors()).containsExactly(FleetNtfy.distributor)
    }

    @Test
    fun `a session keeps one topic until it is forgotten`() {
        val topic = FleetNtfy.topicFor(context, "a")
        assertThat(topic).matches("up[A-Za-z0-9]{40}")
        assertThat(FleetNtfy.topicFor(context, "a")).isEqualTo(topic)
        assertThat(FleetNtfy.subscriptions(context)).containsExactly(topic, "a")
        FleetNtfy.forget(context, "a")
        assertThat(FleetNtfy.subscriptions(context)).isEmpty()
    }

    @Test
    fun `the stream is the fleet ntfy on the mesh`() {
        assertThat(FleetNtfy.streamUrl(listOf("upB", "upA"), "")).isEqualTo("http://ntfy.mesh.diegonmarcos.com:8090/upA,upB/json")
        assertThat(FleetNtfy.streamUrl(listOf("upA"), "xyz")).endsWith("/upA/json?since=xyz")
    }

    @Test
    fun `only message events carry a push`() {
        val message = FleetNtfy.parse("""{"id":"1","event":"message","topic":"upA","message":"{\"notification\":{}}"}""")!!
        assertThat(message.topic).isEqualTo("upA")
        assertThat(String(message.content)).isEqualTo("""{"notification":{}}""")
        val binary = FleetNtfy.parse("""{"id":"2","event":"message","topic":"upA","message":"aGk=","encoding":"base64"}""")!!
        assertThat(String(binary.content)).isEqualTo("hi")
        assertThat(FleetNtfy.parse("""{"id":"3","event":"keepalive","topic":"upA"}""")).isNull()
        assertThat(FleetNtfy.parse("not json")).isNull()
    }
}
