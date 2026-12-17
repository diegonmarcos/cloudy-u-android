package com.diegonmarcos.cloudwebserver

import android.content.Context
import com.diegonmarcos.superapp.core.BackgroundCards

/**
 * #2125 / #2156 THE WEBSERVER CARD'S SERVICE STATUS: the five real probes ([CardProbe]) turned into the card's one dots line
 * ([BackgroundCards.statusDots]). Android's notification (the keep-alive card) and Notify > Cards > Background (the fleet door) both call
 * [read], so the two show the same dots. [read] is blocking (loopback HTTP, a banner read, an ADB echo; every probe has its own timeout):
 * call it off the main thread.
 */
object ServiceStatus {
    /** The five words by their [BackgroundCards.Webserver.SERVICES] key. */
    fun read(ctx: Context): Map<String, String> = runCatching { CardProbe.run(CardProbe.Live(ctx)) }.getOrDefault(emptyMap())

    /** Replace the card's Status line by the dots of [services] (every other field kept, in place); a missing Status line is put first. */
    fun merge(fields: List<Pair<String, String>>, services: Map<String, String>): List<Pair<String, String>> {
        if (services.isEmpty()) return fields
        val dots = BackgroundCards.statusDots(services)
        return if (fields.any { it.first == BackgroundCards.Webserver.STATUS }) fields.map { (k, v) -> if (k == BackgroundCards.Webserver.STATUS) k to dots else k to v }
        else listOf(BackgroundCards.Webserver.STATUS to dots) + fields
    }
}
