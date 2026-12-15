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
            // Columns are tall: the collapsed card keeps its two text lines and the bar graphics only.
            if (g is Bar) setImageViewBitmap(R.id.card_graphic, render(ctx, g, night))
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
    fun render(ctx: Context, g: CardGraphic.G, night: Boolean): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val w = (WIDTH_DP * d).toInt().coerceAtLeast(1)
        val h = ((if (g is Columns) COLUMNS_H_DP else BAR_H_DP) * d).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), g, w.toFloat(), h.toFloat(), d, if (night) 0xFFE8EAED.toInt() else 0xFF202124.toInt())
        return bmp
    }

    private fun draw(c: Canvas, g: CardGraphic.G, w: Float, h: Float, d: Float, textColor: Int) {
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

    private fun fit(s: String, p: Paint, max: Float): String {
        if (p.measureText(s) <= max) return s
        var t = s
        while (t.length > 1 && p.measureText("$t…") > max) t = t.dropLast(1)
        return "$t…"
    }
}
