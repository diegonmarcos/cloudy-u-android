package com.diegonmarcos.superapp.notificationcenter

import java.util.Locale

/**
 * #2126 the graphic of a persistent card: ONE model, two renderings. A producer states its graphic here and
 * [CardGraphicNotif] draws it in the Android notification (a custom layout with a bar or columns, like Saily's
 * "1 GB left out of 5 GB": the coloured used part, the grey remaining part); the Notify card reads the SAME text back
 * from the posted notification's extras ([EXTRA], [decode]) and draws it with Compose. Notify > Cards is a replica of
 * the notification centre plus our additions, so the card has no graphic of its own: what the notification carries is
 * what the card draws, and a notification without one leaves the card as it was.
 *
 * Pure (no Android types) so every figure and the codec are unit tested on the JVM.
 */
object CardGraphic {

    /** The notification extra that carries [encode]d text. */
    const val EXTRA = "com.diegonmarcos.superapp.CARD_GRAPHIC"

    /** One coloured part of a bar: [frac] of the whole bar (0..1), ARGB [color]. What no segment covers is the grey track. */
    data class Seg(val frac: Float, val color: Int)

    /** One vertical column: [label] under it, [top] over it, [frac] 0..1 of the chart height, ARGB [color]. */
    data class Col(val label: String, val top: String, val frac: Float, val color: Int)

    sealed interface G { val tag: String }

    /** A horizontal bar: coloured [segments], the grey remainder, [left] and [right] captions under the ends. */
    data class Bar(val segments: List<Seg>, val left: String, val right: String, override val tag: String = "bar") : G

    /** Vertical columns (one per forecast day). */
    data class Columns(val cols: List<Col>, override val tag: String = "columns") : G

    /**
     * One peer's line of a [PeerRows] graphic: [color] is the status dot, [name] the fleet name, [note] "(retired)" / "(standby)" or "",
     * [age] the last handshake age ("7 s", "never"), [spark] the rx+tx rate over the last 30 to 60 minutes, each point 0..1 of the peer's own peak, [path] where the status was read ("direct", "via hub", "hub unread"; "" = not said).
     */
    data class PeerLine(val name: String, val note: String, val age: String, val color: Int, val spark: List<Float>, val path: String = "")

    /** #2136 One row per peer (status dot, name, handshake age, traffic sparkline). Collapsed it keeps the first [COLLAPSED_MAX] and "+N" for the rest. */
    data class PeerRows(val peers: List<PeerLine>, override val tag: String = "peers") : G {
        fun shown(max: Int): List<PeerLine> = peers.take(max)
        fun hidden(max: Int): Int = (peers.size - max).coerceAtLeast(0)
    }

    /** One point of a [Series]: [frac] 0..1 of the chart height, [label] under it ("" = none), [mark] over it ("" = none, else the min / max / now figure). */
    data class Pt(val frac: Float, val label: String, val mark: String = "")

    /**
     * #2143 an hourly chart: [pts] left to right (a line when [line], else one bar per point), the point at [nowIdx] marked as now (-1 = none),
     * [left] and [right] captions under it. The same model draws the Weather card's temperature line and rain bars.
     */
    data class Series(val pts: List<Pt>, val nowIdx: Int, val color: Int, val line: Boolean, val left: String, val right: String,
                      override val tag: String = "series") : G

    /**
     * #2142 / #2143 a card with TWO (or more) graphics: the items in order, the first is the card's original graphic (MyHealth: the km bar, then Body Battery).
     * Collapsed, a [Columns] item is left out (as before); [Series] items sit side by side, bars stack.
     */
    data class Stack(val items: List<G>, override val tag: String = "stack") : G

    /** [items] as one graphic: none = null, one = itself (a card with a single graphic is unchanged), several = a [Stack]. */
    fun stack(items: List<G?>): G? = items.filterNotNull().let { when (it.size) { 0 -> null; 1 -> it[0]; else -> Stack(it) } }

    /** Separates the encoded items of a [Stack]. */
    const val ITEM_SEP = "\n\u001E\n"

    /** How many peer lines the collapsed card draws; the rest is "+N". */
    const val COLLAPSED_MAX = 3

    const val GREY = 0xFF9AA0A6.toInt()
    const val GREEN = 0xFF3DDC97.toInt()
    const val RED = 0xFFFF5252.toInt()
    const val AMBER = 0xFFFFB84D.toInt()
    const val BLUE = 0xFF4DB6FF.toInt()
    const val TRACK = 0xFF5A5F66.toInt()

    /** The owner's defaults, used when the option is unset or unreadable (build.json declares the same two values). */
    const val DEFAULT_ALLOWANCE_GB = 30.0
    const val DEFAULT_GOAL_KM = 3.0
    /** The AI card's monthly spend budget in USD, used when the Claude weekly window is absent (build.json declares the same value). */
    const val DEFAULT_BUDGET_USD = 20.0

    /** The monthly mobile-data allowance in GB from its customization text ("30"); anything unreadable or not positive is the default. */
    fun allowanceGb(raw: String?): Double = raw?.trim()?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: DEFAULT_ALLOWANCE_GB

    /** The daily walking goal in km from its customization text ("3"); anything unreadable or not positive is the default. */
    fun goalKm(raw: String?): Double = raw?.trim()?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: DEFAULT_GOAL_KM

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    fun encode(g: G): String = when (g) {
        is Bar -> buildString {
            append("bar\t").append(clean(g.left)).append('\t').append(clean(g.right)).append('\t').append(clean(g.tag))
            for (s in g.segments) append("\nseg\t").append(s.frac.toString()).append('\t').append(s.color)
        }
        is Columns -> buildString {
            append("columns\t").append(clean(g.tag))
            for (c in g.cols) append("\ncol\t").append(clean(c.label)).append('\t').append(clean(c.top)).append('\t')
                .append(c.frac.toString()).append('\t').append(c.color)
        }
        is Series -> buildString {
            append("series\t").append(clean(g.tag)).append('\t').append(g.line).append('\t').append(g.color).append('\t').append(g.nowIdx)
                .append('\t').append(clean(g.left)).append('\t').append(clean(g.right))
            for (p in g.pts) append("\npt\t").append(p.frac.toString()).append('\t').append(clean(p.label)).append('\t').append(clean(p.mark))
        }
        is Stack -> "stack\t" + clean(g.tag) + g.items.joinToString("") { ITEM_SEP + encode(it) }
        is PeerRows -> buildString {
            append("peers\t").append(clean(g.tag))
            for (p in g.peers) append("\npeer\t").append(clean(p.name)).append('\t').append(clean(p.note)).append('\t').append(clean(p.age))
                .append('\t').append(p.color).append('\t').append(p.spark.joinToString(",")).append('\t').append(clean(p.path))
        }
    }

    fun decode(s: String?): G? = runCatching {
        val text = s ?: return null
        if (text.startsWith("stack\t")) {
            val parts = text.split(ITEM_SEP)
            return Stack(parts.drop(1).map { decode(it) ?: return null }, parts[0].split('\t').getOrElse(1) { "stack" })
        }
        val lines = text.split('\n')
        val head = lines.first().split('\t')
        when (head[0]) {
            "bar" -> Bar(
                lines.drop(1).map { l -> l.split('\t').let { Seg(it[1].toFloat(), it[2].toInt()) } },
                head.getOrElse(1) { "" }, head.getOrElse(2) { "" }, head.getOrElse(3) { "bar" })
            "columns" -> Columns(
                lines.drop(1).map { l -> l.split('\t').let { Col(it[1], it[2], it[3].toFloat(), it[4].toInt()) } },
                head.getOrElse(1) { "columns" })
            "series" -> Series(
                lines.drop(1).map { l -> l.split('\t').let { Pt(it[1].toFloat(), it.getOrElse(2) { "" }, it.getOrElse(3) { "" }) } },
                head[4].toInt(), head[3].toInt(), head[2].toBoolean(), head.getOrElse(5) { "" }, head.getOrElse(6) { "" }, head.getOrElse(1) { "series" })
            "peers" -> PeerRows(
                lines.drop(1).map { l -> l.split('\t').let { f ->
                    PeerLine(f[1], f[2], f[3], f[4].toInt(), f.getOrElse(5) { "" }.split(',').filter { it.isNotEmpty() }.map { it.toFloat() }, f.getOrElse(6) { "" }) } },
                head.getOrElse(1) { "peers" })
            else -> null
        }
    }.getOrNull()

    // ── the builders: one per persistent card, each a pure function of the figures its card already shows ───────────

    /** One GB as the Data card and Android's own data warning count it: 2^30 bytes. */
    const val GB_BYTES = 1024.0 * 1024.0 * 1024.0

    /** "9.8 GB" for a byte count, on the same 1024 scale the Data card prints (DataBadgeModel.bytes). */
    fun gb(bytes: Long): String {
        val v = bytes.coerceAtLeast(0).toDouble()
        return when {
            v >= GB_BYTES -> String.format(Locale.US, "%.1f GB", v / GB_BYTES)
            v >= 1024.0 * 1024.0 -> String.format(Locale.US, "%.0f MB", v / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.0f KB", v / 1024.0)
        }
    }

    /** A used-vs-left bar ([warn]: amber / red as the allowance runs out; off for a goal, where more is better): [used] of [total] (same unit), coloured by how much is gone (blue, amber from 80 %, red from 100 %). */
    fun usedOfTotal(used: Double, total: Double, left: String, right: String, base: Int, tag: String, warn: Boolean = true): Bar {
        val f = if (total > 0) (used / total).coerceIn(0.0, 1.0).toFloat() else 0f
        val color = if (!warn) base else when { total > 0 && used >= total -> RED; f >= 0.8f -> AMBER; else -> base }
        return Bar(listOf(Seg(f, color)), left, right, tag)
    }

    /** Data: mobile bytes used so far this month against the monthly allowance (GB, decimal). */
    fun dataAllowance(usedBytes: Long, allowanceGb: Double): Bar {
        val total = allowanceGb * GB_BYTES
        val leftBytes = (total - usedBytes).coerceAtLeast(0.0).toLong()
        return usedOfTotal(usedBytes.toDouble(), total, "${gb(usedBytes)} used", "${gb(leftBytes)} left of ${trim(allowanceGb)} GB", BLUE, "data")
    }

    /** MyHealth: kilometres walked today against the daily goal. */
    fun walk(km: Double, goalKm: Double): Bar {
        val left = (goalKm - km).coerceAtLeast(0.0)
        return usedOfTotal(km, goalKm, String.format(Locale.US, "%.2f km walked", km.coerceAtLeast(0.0)),
            if (km >= goalKm && goalKm > 0) "goal of ${trim(goalKm)} km reached" else String.format(Locale.US, "%.2f km left of %s km", left, trim(goalKm)),
            0xFFFF6B6B.toInt(), "walk", warn = false)
    }

    /** Battery: time on battery since the last charge (coloured) against the estimated time left at the average power since then (grey). */
    fun batteryTime(onBatteryMs: Long, leftMs: Long?, onText: String, leftText: String): Bar {
        val on = onBatteryMs.coerceAtLeast(0)
        val total = if (leftMs == null) 0L else on + leftMs.coerceAtLeast(0)
        val f = if (total > 0) (on.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
        return Bar(listOf(Seg(f, 0xFF4CD964.toInt())), onText, leftText, "battery")
    }

    /** Battery on power (#2129): the charge level (coloured) against what is left to full (grey), captioned "Charge 62%" and "38% to full · ~0:45 to full (est)". */
    fun batteryCharge(levelPct: Int, full: Boolean, left: String, right: String): Bar {
        val f = (levelPct.coerceIn(0, 100) / 100f)
        return Bar(listOf(Seg(f, if (full) GREEN else AMBER)), left, right, "battery")
    }

    /** A bar with no coloured part yet (the figure behind it is unknown or still being read): the grey track and the two captions, so the card never loses its graphic. */
    fun unknown(left: String, right: String, tag: String): Bar = Bar(emptyList(), left, right, tag)

    /** The AI card (#2129): [usedFrac] of the period quota or budget gone (0..1), coloured blue, amber from 80 %, red when spent. */
    fun aiQuota(usedFrac: Double, left: String, right: String): Bar {
        val f = usedFrac.coerceIn(0.0, 1.0).toFloat()
        return Bar(listOf(Seg(f, when { usedFrac >= 1.0 -> RED; f >= 0.8f -> AMBER; else -> 0xFFD97757.toInt() })), left, right, "ai")
    }

    /** The monthly OpenRouter budget in USD from its customization text ("20"); anything unreadable or not positive is the default. */
    fun budgetUsd(raw: String?): Double = raw?.trim()?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: DEFAULT_BUDGET_USD

    /** Store (#2126 P3): bytes downloaded of the running update batch's known total, from the card's "Download" field ("12 MB of 40 MB (12582912/41943040 B)"); null when there is no total. */
    fun storeDownload(fieldValue: String?, decimal: Boolean = false): Bar? {
        val m = Regex("""\((\d+)/(\d+) B\)""").find(fieldValue ?: return null) ?: return null
        val done = m.groupValues[1].toLongOrNull() ?: return null; val total = m.groupValues[2].toLongOrNull() ?: return null
        if (total <= 0) return null
        val f = (done.toDouble() / total).coerceIn(0.0, 1.0).toFloat()
        // #2175 decimal = the unit of the card's text lines (the fleet's one size format: 1 MB = 1,000,000 B)
        val fmt: (Long) -> String = if (decimal) ::decimalSize else ::gb
        return Bar(listOf(Seg(f, BLUE)), "${fmt(done)} downloaded", "${fmt((total - done).coerceAtLeast(0))} left of ${fmt(total)}", "store")
    }

    /** "55.0 MB" / "400 KB": FleetIdentity.human, the size format of the Store card's text lines. */
    fun decimalSize(bytes: Long): String =
        if (bytes >= 1_000_000) String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0) else String.format(Locale.US, "%.0f KB", bytes / 1000.0)

    /**
     * #2175 P1 the Store update card's graphics, from the card's own fields (key to value; the Store has no graphic type of its own):
     * (i) the overall download of EVERY app of the run (the "Download" tail "(done/total B)"), (ii) the overall install across the same apps
     * (the "Install" tail "(done/total installed)"), (iii) the status indicator (the "Status" word: Up to date green, Updating amber,
     * Updates waiting grey). A graphic whose figure is missing is left out; the status bar is always there. One graphic = itself, several = a [Stack] tagged "store".
     */
    fun storeOverall(fields: List<Pair<String, String>>, download: Bar? = storeDownload(fields.firstOrNull { it.first == "Download" }?.second, decimal = true)): G? {
        fun v(k: String) = fields.firstOrNull { it.first == k }?.second
        val dl = download
        val inst = Regex("""\((\d+)/(\d+) installed\)""").find(v("Install") ?: "")?.let { m ->
            val done = m.groupValues[1].toIntOrNull() ?: return@let null; val total = m.groupValues[2].toIntOrNull() ?: return@let null
            if (total <= 0) return@let null
            Bar(listOf(Seg((done.toFloat() / total).coerceIn(0f, 1f), GREEN)), "$done of $total installed", "${(total - done).coerceAtLeast(0)} left", "store-install")
        }
        val status = v("Status")?.takeIf { it.isNotBlank() }?.let { w ->
            Bar(listOf(Seg(1f, when (w) { "Up to date" -> GREEN; "Updating" -> AMBER; else -> GREY })), "Status", w, "store-status")
        }
        return stack(listOf(dl, inst, status))?.let { if (it is Stack) it.copy(tag = "store") else it }
    }

    /** Mesh: one segment per hub peer, green while its handshake is fresh, red when not; no peer at all is one full segment of the link's colour. */
    fun mesh(onMesh: Boolean, peersFresh: List<Boolean>, left: String, right: String): Bar {
        val segs = if (peersFresh.isEmpty()) listOf(Seg(1f, if (onMesh) GREEN else RED))
        else peersFresh.map { Seg(1f / peersFresh.size, if (it) GREEN else RED) }
        return Bar(segs, left, right, "mesh")
    }

    /** A sparkline's points from rates (bytes/s): each 0..1 of the series' own peak; all zero when nothing moved. */
    fun spark(rates: List<Double>): List<Float> {
        val peak = rates.maxOrNull() ?: return emptyList()
        return rates.map { if (peak > 0.0) (it / peak).coerceIn(0.0, 1.0).toFloat() else 0f }
    }

    /** A sparkline bar is [SPARK_BAR_DP] wide on a [SPARK_PITCH_DP] pitch, whatever the number of samples: two samples are two thin bars, never two blocks. */
    const val SPARK_BAR_DP = 3
    const val SPARK_PITCH_DP = 4

    /** The newest points that fit [maxBars] bars. */
    fun sparkTail(spark: List<Float>, maxBars: Int): List<Float> = spark.takeLast(maxBars.coerceAtLeast(1))

    /** One forecast day: [label] ("Mon"), [maxC] and [minC] in degrees. */
    data class Day(val label: String, val maxC: Double, val minC: Double)

    /** Weather: a vertical bar per forecast day, as tall as its maximum within the span of the maxima, the maximum on top. */
    fun forecast(days: List<Day>): Columns {
        if (days.isEmpty()) return Columns(emptyList(), "weather")
        val hi = days.maxOf { it.maxC }; val lo = days.minOf { it.maxC }
        val span = (hi - lo).coerceAtLeast(1.0)
        return Columns(days.map { d ->
            Col(d.label, String.format(Locale.US, "%.0f°", d.maxC).replace("-0°", "0°"),
                (0.25 + 0.75 * (d.maxC - lo) / span).toFloat().coerceIn(0.25f, 1f), 0xFF58C4FF.toInt())
        }, "weather")
    }

    fun trimKm(v: Double): String = trim(v)

    private fun trim(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.1f", v)
}
