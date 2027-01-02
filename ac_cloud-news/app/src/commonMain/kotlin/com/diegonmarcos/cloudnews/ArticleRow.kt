package com.diegonmarcos.cloudnews

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.news.core.GdeltArticle

/** One article: thumbnail, domain, title, tone and age, bookmark. */
@Composable
fun ArticleRow(
    a: GdeltArticle, saved: Boolean, showTone: Boolean, images: Boolean, now: Long, colors: NewsColors, host: NewsHost,
    onOpen: () -> Unit = { host.openExternal(a.url) }, onToggle: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (images && a.socialimage.isNotEmpty()) Thumbnail(secureImageUrl(a.socialimage), colors, host)
            Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
                Text(a.domain.uppercase(), color = colors.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(a.title, Modifier.padding(top = 2.dp), color = colors.text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val tone = a.tone ?: 0.0
                    if (showTone) {
                        val (bg, fg) = colors.tones[toneBucket(tone)]
                        Text(toneLabel(tone), Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 8.dp, vertical = 2.dp), color = fg, fontSize = 11.sp)
                    }
                    Text(relTime(parseSeenDate(a.seendate), now), color = colors.textMuted, fontSize = 11.5.sp)
                }
            }
            Box(Modifier.size(32.dp).clickable(onClick = onToggle).semantics { contentDescription = SavedText.SAVE }, contentAlignment = Alignment.Center) {
                Bookmark(saved, if (saved) colors.text else colors.textMuted)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
    }
}

@Composable
fun Bookmark(active: Boolean, color: androidx.compose.ui.graphics.Color) {
    Canvas(Modifier.size(20.dp)) {
        val u = size.width / 24f
        val path = Path().apply {
            moveTo(6.5f * u, 3.5f * u); lineTo(17.5f * u, 3.5f * u); lineTo(18.5f * u, 4.5f * u); lineTo(18.5f * u, 21f * u)
            lineTo(12f * u, 17f * u); lineTo(5.5f * u, 21f * u); lineTo(5.5f * u, 4.5f * u); close()
        }
        if (active) drawPath(path, color, style = Fill)
        drawPath(path, color, style = Stroke(width = 2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A failed load keeps the box and draws a picture glyph, so it reads differently from images turned off. */
@Composable
fun Thumbnail(url: String, colors: NewsColors, host: NewsHost) {
    if (url.startsWith(DEMO_IMAGE)) {
        Initials(url.removePrefix(DEMO_IMAGE), Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)))
        return
    }
    val image by produceState<Result<ImageBitmap?>?>(null, url) { value = runCatching { host.image(url) } }
    val bitmap = image?.getOrNull()
    Box(Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(colors.surfaceStrong)) {
        if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (image != null) Canvas(Modifier.fillMaxSize()) {
            val u = size.width / 56f
            val line = Stroke(width = 2.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawCircle(colors.iconFaint, radius = 5f * u, center = Offset(20f * u, 20f * u), style = line)
            drawPath(Path().apply {
                moveTo(8f * u, 40f * u); lineTo(20f * u, 26f * u); lineTo(29f * u, 36f * u); lineTo(36f * u, 28f * u); lineTo(48f * u, 42f * u)
            }, colors.iconFaint, style = line)
        }
    }
}
