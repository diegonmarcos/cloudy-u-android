package com.diegonmarcos.superapp.notificationcenter

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.notificationcenter.CardGraphic.Bar
import com.diegonmarcos.superapp.notificationcenter.CardGraphic.Columns
import com.diegonmarcos.superapp.notificationcenter.CardGraphic.PeerRows
import com.diegonmarcos.superapp.notificationcenter.CardGraphic.Series
import com.diegonmarcos.superapp.notificationcenter.CardGraphic.Stack

/**
 * #2126 the notification half of [CardGraphic]: the custom layout (title, text, the drawn graphic) of a persistent card,
 * and the extra the Notify card reads the same graphic back from. The platform draws the app row around it
 * (DecoratedCustomViewStyle), so the notification stays a normal grouped, ongoing One UI card. DecoratedCustomViewStyle
 * replaces BigTextStyle, so the expanded text is carried by the big layout AND kept in EXTRA_BIG_TEXT, which is what the
 * Notify card reads its rows from ([BadgeCardData.read]): no row of the card is lost.
 */
object CardGraphicNotif {

    /** Width the graphic is drawn at, dp; the layout scales it to the card's real width. */
    const val WIDTH_DP = 320
    private const val BAR_H_DP = 44
    private const val COLUMNS_H_DP = 104
    /** #2136 one peer row: tall enough for the 12 sp name in the expanded card; the collapsed card packs them tighter and adds one "+N" line. */
    private const val PEER_ROW_DP = 20
    private const val PEER_ROW_COLLAPSED_DP = 15
    private const val PEER_MORE_DP = 13
    /** #2142 / #2143 a bar inside a stack of graphics (two bars, collapsed: each 12 dp thick with one caption line); an hourly chart collapsed (two sit side by side) and expanded. */
    private const val STACK_BAR_DP = 38
    private const val SERIES_COLLAPSED_DP = 56
    private const val SERIES_DP = 100
    private const val STACK_GAP_DP = 6

    /** Adds [g] to [b]; a null graphic leaves the builder exactly as it was. */
    fun attach(ctx: Context, b: NotificationCompat.Builder, g: CardGraphic.G?, title: CharSequence, text: CharSequence,
               bigText: CharSequence? = null): NotificationCompat.Builder {
        if (g == null) return b
        val extras = Bundle().apply {
            putString(CardGraphic.EXTRA, CardGraphic.encode(g))
            if (bigText != null) putCharSequence(android.app.Notification.EXTRA_BIG_TEXT, bigText)
        }
        val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val small = RemoteViews(ctx.packageName, R.layout.notif_card_graphic_small).apply {
            setTextViewText(R.id.card_title, title)
            setTextViewText(R.id.card_text, text)
            // Columns are tall: the collapsed card keeps its two text lines and the bar, peer-row and hourly-chart graphics only.
            if (collapsedShows(g)) setImageViewBitmap(R.id.card_graphic, render(ctx, g, night, collapsed = true))
            else setViewVisibility(R.id.card_graphic, android.view.View.GONE)
        }
        val big = RemoteViews(ctx.packageName, R.layout.notif_card_graphic_big).apply {
            setTextViewText(R.id.card_title, title)
            setTextViewText(R.id.card_text, bigText ?: text)
            setImageViewBitmap(R.id.card_graphic, render(ctx, g, night))
        }
        return b.addExtras(extras).setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(small).setCustomBigContentView(big)
    }

    /** What the collapsed card draws of [g]: a bar, peer rows or an hourly chart; of a [Stack], everything but the tall columns. */
    internal fun collapsedShows(g: CardGraphic.G): Boolean = when (g) {
        is Bar, is PeerRows, is Series -> true
        is Stack -> g.items.any { collapsedShows(it) }
        else -> false
    }

    /** The items of a [Stack] the card draws: collapsed, no [Columns]. */
    internal fun stackItems(g: Stack, collapsed: Boolean): List<CardGraphic.G> =
        // #2175 the Store card's collapsed view keeps the download bar and the status; its install bar is in the expanded card (a collapsed card is short)
        if (collapsed) g.items.filter { collapsedShows(it) && !(g.tag == "store" && it is Bar && it.tag == "store-install") } else g.items

    /** Collapsed hourly charts sit side by side in one row (temperature next to rain); everything else stacks. */
    internal fun sideBySide(items: List<CardGraphic.G>, collapsed: Boolean): Boolean = collapsed && items.size > 1 && items.all { it is Series }

    /** Height in dp of [g] drawn alone or as an item of a [Stack] ([inStack]). */
    internal fun heightDp(g: CardGraphic.G, collapsed: Boolean, inStack: Boolean = false): Int = when (g) {
        is Columns -> COLUMNS_H_DP
        is PeerRows -> peerHeightDp(g, collapsed)
        is Series -> if (collapsed) SERIES_COLLAPSED_DP else SERIES_DP
        is Stack -> stackItems(g, collapsed).let { items ->
            if (items.isEmpty()) BAR_H_DP
            else if (sideBySide(items, collapsed)) items.maxOf { heightDp(it, true, true) }
            else items.sumOf { heightDp(it, collapsed, true) } + STACK_GAP_DP * (items.size - 1)
        }
        else -> if (inStack) STACK_BAR_DP else BAR_H_DP
    }

    /** The graphic as the notification draws it. */
    fun render(ctx: Context, g: CardGraphic.G, night: Boolean, collapsed: Boolean = false): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val w = (WIDTH_DP * d).toInt().coerceAtLeast(1)
        val hDp = heightDp(g, collapsed)
        val h = (hDp * d).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), g, w.toFloat(), h.toFloat(), d, if (night) 0xFFE8EAED.toInt() else 0xFF202124.toInt(), collapsed)
        return bmp
    }

    /** Height in dp of the peer rows: every row expanded; the first [CardGraphic.COLLAPSED_MAX] and a "+N" line collapsed. */
    internal fun peerHeightDp(g: PeerRows, collapsed: Boolean): Int =
        if (!collapsed) g.peers.size.coerceAtLeast(1) * PEER_ROW_DP
        else g.shown(CardGraphic.COLLAPSED_MAX).size.coerceAtLeast(1) * PEER_ROW_COLLAPSED_DP + if (g.hidden(CardGraphic.COLLAPSED_MAX) > 0) PEER_MORE_DP else 0

    private fun draw(c: Canvas, g: CardGraphic.G, w: Float, h: Float, d: Float, textColor: Int, collapsed: Boolean) {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = 12f * d }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        when (g) {
            is Stack -> {
                val items = stackItems(g, collapsed)
                if (sideBySide(items, collapsed)) {
                    val gap = 8f * d; val cw = (w - gap * (items.size - 1)) / items.size
                    items.forEachIndexed { i, item ->
                        c.save(); c.translate((cw + gap) * i, 0f); c.clipRect(0f, 0f, cw, h)
                        draw(c, item, cw, h, d, textColor, true); c.restore()
                    }
                } else {
                    var y = 0f
                    for (item in items) {
                        val ih = heightDp(item, collapsed, true) * d
                        c.save(); c.translate(0f, y); c.clipRect(0f, 0f, w, ih)
                        draw(c, item, w, ih, d, textColor, collapsed); c.restore()
                        y += ih + STACK_GAP_DP * d
                    }
                }
            }
            is Series -> drawSeries(c, g, w, h, d, textColor, collapsed)
            is Bar -> {
                val bh = 12f * d
                val track = Path().apply { addRoundRect(RectF(0f, 0f, w, bh), bh / 2, bh / 2, Path.Direction.CW) }
                fill.color = CardGraphic.TRACK; c.drawPath(track, fill)
                c.save(); c.clipPath(track)
                var x = 0f
                for (s in g.segments) {
                    val sw = w * s.frac.coerceIn(0f, 1f)
                    if (sw <= 0f) continue
                    fill.color = s.color; c.drawRect(x, 0f, x + sw, bh, fill); x += sw
                }
                c.restore()
                val y = bh + 6f * d + text.textSize
                text.textAlign = Paint.Align.LEFT; c.drawText(fit(g.left, text, w * 0.5f), 0f, y, text)
                text.textAlign = Paint.Align.RIGHT; c.drawText(fit(g.right, text, w * 0.5f), w, y, text)
            }
            is PeerRows -> drawPeers(c, g, w, d, textColor, collapsed)
            is Columns -> {
                if (g.cols.isEmpty()) return
                val slot = w / g.cols.size
                val top = 16f * d; val bottom = h - 16f * d
                text.textAlign = Paint.Align.CENTER
                g.cols.forEachIndexed { i, col ->
                    val cx = slot * i + slot / 2
                    val bw = (slot * 0.5f).coerceAtMost(28f * d)
                    val bh = ((bottom - top) * col.frac.coerceIn(0f, 1f)).coerceAtLeast(2f * d)
                    fill.color = col.color
                    c.drawRoundRect(RectF(cx - bw / 2, bottom - bh, cx + bw / 2, bottom), bw / 2, bw / 2, fill)
                    c.drawText(col.top, cx, bottom - bh - 3f * d, text)
                    c.drawText(col.label, cx, h - 2f * d, text)
                }
            }
        }
    }

    /**
     * #2143 an hourly chart: a line (dots and figures at the marked points) or one bar per hour, the "now" hour as a thin vertical line (and the word
     * in the expanded card), hour labels under the points (expanded), the two captions at the bottom.
     */
    private fun drawSeries(c: Canvas, g: Series, w: Float, h: Float, d: Float, textColor: Int, collapsed: Boolean) {
        val cap = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = (if (collapsed) 10f else 12f) * d }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CardGraphic.GREY; textSize = (if (collapsed) 8f else 10f) * d; textAlign = Paint.Align.CENTER }
        val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = (if (collapsed) 9f else 11f) * d; textAlign = Paint.Align.CENTER }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = g.color }
        val capY = h - 2f * d
        val labH = if (collapsed) 0f else 13f * d
        val top = mark.textSize + 2f * d
        val bottom = h - cap.textSize - 4f * d - labH
        if (g.pts.isNotEmpty() && bottom > top) {
            val slot = w / g.pts.size
            val xs = g.pts.indices.map { slot * it + slot / 2 }
            val ys = g.pts.map { bottom - (bottom - top) * it.frac.coerceIn(0f, 1f) }
            fill.alpha = 70; c.drawRect(0f, bottom - 1f * d, w, bottom, fill); fill.alpha = 255
            if (g.nowIdx in g.pts.indices) {
                val nowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; alpha = 110; strokeWidth = 1f * d }
                c.drawLine(xs[g.nowIdx], top - 2f * d, xs[g.nowIdx], bottom, nowP)
            }
            if (g.line) {
                val path = Path()
                xs.forEachIndexed { i, x -> if (i == 0) path.moveTo(x, ys[i]) else path.lineTo(x, ys[i]) }
                val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = g.color; style = Paint.Style.STROKE; strokeWidth = 2f * d; strokeJoin = Paint.Join.ROUND }
                c.drawPath(path, stroke)
            } else {
                val bw = (slot * 0.62f).coerceAtLeast(1.5f * d)
                xs.forEachIndexed { i, x -> c.drawRect(x - bw / 2, ys[i].coerceAtMost(bottom - 1f * d), x + bw / 2, bottom, fill) }
            }
            g.pts.forEachIndexed { i, p ->
                if (p.mark.isNotEmpty()) {
                    if (g.line) c.drawCircle(xs[i], ys[i], 3f * d, fill)
                    val half = mark.measureText(p.mark) / 2
                    c.drawText(p.mark, xs[i].coerceIn(half, (w - half).coerceAtLeast(half)), ys[i] - 4f * d, mark)
                }
                if (!collapsed && p.label.isNotEmpty()) c.drawText(p.label, xs[i], bottom + 11f * d, small)
            }
        }
        cap.textAlign = Paint.Align.LEFT; c.drawText(fit(g.left, cap, w * 0.5f), 0f, capY, cap)
        cap.textAlign = Paint.Align.RIGHT; c.drawText(fit(g.right, cap, w * 0.5f), w, capY, cap)
    }

    /** One line per member: status dot, name, the path its status comes from (or its lifecycle state), handshake age, the traffic sparkline; collapsed it is the first three and "+N". */
    private fun drawPeers(c: Canvas, g: PeerRows, w: Float, d: Float, textColor: Int, collapsed: Boolean) {
        val rowH = (if (collapsed) PEER_ROW_COLLAPSED_DP else PEER_ROW_DP) * d
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = (if (collapsed) 11f else 12f) * d }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CardGraphic.GREY; textSize = (if (collapsed) 9f else 10f) * d }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val shown = if (collapsed) g.shown(CardGraphic.COLLAPSED_MAX) else g.peers
        shown.forEachIndexed { i, p ->
            val cy = rowH * i + rowH / 2
            val base = cy + text.textSize * 0.35f
            fill.color = p.color; c.drawCircle(4f * d, cy, 3.5f * d, fill)
            text.color = textColor; text.textAlign = Paint.Align.LEFT
            c.drawText(fit(p.name, text, w * 0.33f), 12f * d, base, text)
            // the declared lifecycle word ("(relaunching)") wins the slot over the path
            small.textAlign = Paint.Align.LEFT
            c.drawText(fit(p.note.ifEmpty { p.path }, small, w * 0.22f), w * 0.37f, cy + small.textSize * 0.35f, small)
            text.textAlign = Paint.Align.RIGHT; c.drawText(p.age, w * 0.68f, base, text)
            drawSpark(c, p.spark, d, w * 0.72f, rowH * i + 2f * d, w, rowH * (i + 1) - 2f * d, p.color)
        }
        val more = g.hidden(CardGraphic.COLLAPSED_MAX)
        if (collapsed && more > 0) {
            small.textAlign = Paint.Align.LEFT
            c.drawText("+$more", 12f * d, rowH * shown.size + PEER_MORE_DP * d - 3f * d, small)
        }
    }

    /** The traffic sparkline: a baseline, and one thin bar per sample ([CardGraphic.SPARK_BAR_DP] wide on a [CardGraphic.SPARK_PITCH_DP] pitch, newest at the right edge) as tall as its share of the peer's own peak. */
    private fun drawSpark(c: Canvas, spark: List<Float>, d: Float, x0: Float, y0: Float, x1: Float, y1: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        p.alpha = 70; c.drawRect(x0, y1 - 1f * d, x1, y1, p); p.alpha = 255
        val pitch = CardGraphic.SPARK_PITCH_DP * d
        val bars = CardGraphic.sparkTail(spark, ((x1 - x0) / pitch).toInt())
        val h = y1 - y0
        bars.forEachIndexed { i, v ->
            val right = x1 - pitch * (bars.size - 1 - i)
            val bh = (h * v.coerceIn(0f, 1f)).coerceAtLeast(1f * d)
            c.drawRect(right - CardGraphic.SPARK_BAR_DP * d, y1 - bh, right, y1, p)
        }
    }

    private fun fit(s: String, p: Paint, max: Float): String {
        if (p.measureText(s) <= max) return s
        var t = s
        while (t.length > 1 && p.measureText("$t…") > max) t = t.dropLast(1)
        return "$t…"
    }
}
