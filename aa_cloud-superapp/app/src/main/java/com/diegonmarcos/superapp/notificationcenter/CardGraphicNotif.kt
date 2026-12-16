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
            // Columns are tall: the collapsed card keeps its two text lines and the bar and peer-row graphics only.
            if (g is Bar || g is PeerRows) setImageViewBitmap(R.id.card_graphic, render(ctx, g, night, collapsed = true))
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

    /** The graphic as the notification draws it. */
    fun render(ctx: Context, g: CardGraphic.G, night: Boolean, collapsed: Boolean = false): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val w = (WIDTH_DP * d).toInt().coerceAtLeast(1)
        val hDp = when (g) {
            is Columns -> COLUMNS_H_DP
            is PeerRows -> peerHeightDp(g, collapsed)
            else -> BAR_H_DP
        }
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

    /** One line per peer: status dot, name (+ its grey "(retired)"), handshake age, the traffic sparkline; collapsed it is the first three and "+N". */
    private fun drawPeers(c: Canvas, g: PeerRows, w: Float, d: Float, textColor: Int, collapsed: Boolean) {
        val rowH = (if (collapsed) PEER_ROW_COLLAPSED_DP else PEER_ROW_DP) * d
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = (if (collapsed) 11f else 12f) * d }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val shown = if (collapsed) g.shown(CardGraphic.COLLAPSED_MAX) else g.peers
        shown.forEachIndexed { i, p ->
            val cy = rowH * i + rowH / 2
            val base = cy + text.textSize * 0.35f
            fill.color = p.color; c.drawCircle(4f * d, cy, 3.5f * d, fill)
            text.color = textColor; text.textAlign = Paint.Align.LEFT
            val nameW = w * 0.46f
            val name = fit(p.name, text, if (p.note.isEmpty()) nameW else nameW * 0.7f)
            c.drawText(name, 12f * d, base, text)
            if (p.note.isNotEmpty()) {
                text.color = CardGraphic.GREY
                c.drawText(p.note, 12f * d + text.measureText(name) + 4f * d, base, text)
                text.color = textColor
            }
            text.textAlign = Paint.Align.RIGHT; c.drawText(p.age, w * 0.66f, base, text)
            drawSpark(c, p.spark, w * 0.70f, rowH * i + 2f * d, w, rowH * (i + 1) - 2f * d, p.color)
        }
        val more = g.hidden(CardGraphic.COLLAPSED_MAX)
        if (collapsed && more > 0) {
            text.color = CardGraphic.GREY; text.textAlign = Paint.Align.LEFT
            c.drawText("+$more", 12f * d, rowH * shown.size + PEER_MORE_DP * d - 3f * d, text)
        }
    }

    /** The traffic sparkline: one thin bar per sample, as tall as its share of the peer's own peak, in the dot's colour; a flat hairline when nothing moved. */
    private fun drawSpark(c: Canvas, spark: List<Float>, x0: Float, y0: Float, x1: Float, y1: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val h = y1 - y0
        if (spark.isEmpty()) { p.alpha = 90; c.drawRect(x0, y1 - 1f, x1, y1, p); return }
        val slot = (x1 - x0) / spark.size
        spark.forEachIndexed { i, v ->
            val bh = (h * v.coerceIn(0f, 1f)).coerceAtLeast(1f)
            c.drawRect(x0 + slot * i + slot * 0.15f, y1 - bh, x0 + slot * (i + 1) - slot * 0.15f, y1, p)
        }
    }

    private fun fit(s: String, p: Paint, max: Float): String {
        if (p.measureText(s) <= max) return s
        var t = s
        while (t.length > 1 && p.measureText("$t…") > max) t = t.dropLast(1)
        return "$t…"
    }
}
