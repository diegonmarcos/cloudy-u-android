/*
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.pushproviders.unifiedpush

import android.content.Context
import android.util.Base64
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.pushproviders.api.Distributor
import org.json.JSONObject
import java.security.SecureRandom

/**
 * #2498 the embedded UnifiedPush distributor over the fleet's own ntfy: one unguessable topic per session, no third app, no Google.
 * The addresses are declared in build.json::push.
 */
object FleetNtfy {
    val distributor = Distributor("fleet-ntfy", "Fleet ntfy (built in)")

    private const val PREFS = "fleet_ntfy"
    private const val TOPIC_PREFIX = "topic."
    const val SINCE = "since"
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun topicFor(context: Context, clientSecret: String): String {
        val prefs = prefs(context)
        prefs.getString(TOPIC_PREFIX + clientSecret, null)?.let { return it }
        val random = SecureRandom()
        val topic = "up" + (1..40).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        prefs.edit().putString(TOPIC_PREFIX + clientSecret, topic).apply()
        return topic
    }

    /** topic to client secret, for every session this distributor serves. */
    fun subscriptions(context: Context): Map<String, String> = prefs(context).all
        .filterKeys { it.startsWith(TOPIC_PREFIX) }
        .entries.associate { (key, topic) -> topic.toString() to key.removePrefix(TOPIC_PREFIX) }

    fun forget(context: Context, clientSecret: String) {
        val prefs = prefs(context)
        if (!prefs.contains(TOPIC_PREFIX + clientSecret)) return
        prefs.edit().remove(TOPIC_PREFIX + clientSecret).apply()
        FleetNtfyService.start(context)
    }

    fun endpoint(topic: String): String = "${BuildConfig.FLEET_NTFY_BASE_URL.trimEnd('/')}/$topic?up=1"

    fun streamUrl(topics: Collection<String>, since: String): String {
        val query = if (since.isEmpty()) "" else "?since=$since"
        return "${BuildConfig.FLEET_NTFY_STREAM_URL.trimEnd('/')}/${topics.sorted().joinToString(",")}/json$query"
    }

    class Message(val id: String, val topic: String, val content: ByteArray)

    /** One line of ntfy's JSON stream; null for keepalives, the open event and anything unreadable. */
    fun parse(line: String): Message? = runCatchingExceptions {
        val event = JSONObject(line)
        if (event.optString("event") != "message") return null
        val text = event.optString("message")
        val content = if (event.optString("encoding") == "base64") Base64.decode(text, Base64.DEFAULT) else text.toByteArray()
        Message(event.optString("id"), event.getString("topic"), content)
    }.getOrNull()
}
