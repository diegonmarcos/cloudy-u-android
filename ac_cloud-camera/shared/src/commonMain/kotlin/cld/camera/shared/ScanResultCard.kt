package cld.camera.shared

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One button of the scan result: [label] is its content description, [icon] the platform's picture of it (none: the label is written). */
class ScanAction(val label: String, val icon: Painter? = null, val onClick: () -> Unit)

/** A part of a scanned value that is a link, and where it leads. */
data class TextLink(val start: Int, val end: Int, val url: String)

private val LINK = Regex(
    "([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})" +
        "|((?:https?://|www\\.)[^\\s<>\"]+|(?<![\\w@.-])(?:[A-Za-z0-9-]+\\.)+(?:com|org|net|io|dev|app|es|eu|de|fr|uk|co|me|info)(?:/[^\\s<>\"]*)?(?![\\w-]))" +
        "|((?<![\\w.])\\+?\\(?\\d[\\d ().-]{5,}\\d(?![\\w.]))",
)

/** The web addresses, e-mail addresses and phone numbers of [text], as the platform's link detection marks them. */
fun textLinks(text: String): List<TextLink> = LINK.findAll(text).mapNotNull { found ->
    var value = found.value
    val url = when {
        found.groups[1] != null -> "mailto:$value"
        found.groups[2] != null -> {
            value = value.trimEnd('.', ',', ';', ':', '!', '?', ')')
            if (value.startsWith("http://") || value.startsWith("https://")) value else "http://$value"
        }
        value.count { it.isDigit() } >= 7 -> "tel:" + value.filter { it.isDigit() || it == '+' }
        else -> return@mapNotNull null
    }
    TextLink(found.range.first, found.range.first + value.length, url)
}.toList()

/**
 * [text] with its links underlined; a tap on one opens it, and each is an accessibility action. Not LinkAnnotation: its per-link
 * layouts never let the card come to rest (AppNotIdleException in ScanResultCardTest). The press is only watched, so a long press
 * still selects.
 */
@Composable
private fun LinkedText(text: String, ink: Color, modifier: Modifier) {
    val links = remember(text) { textLinks(text) }
    val shown = remember(links) {
        buildAnnotatedString {
            append(text)
            links.forEach { addStyle(SpanStyle(textDecoration = TextDecoration.Underline), it.start, it.end) }
        }
    }
    val uris = LocalUriHandler.current
    // no handler for an address is not a crash
    fun open(link: TextLink) = runCatching { uris.openUri(link.url) }.isSuccess
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        shown, color = ink, fontSize = 14.sp, onTextLayout = { layout = it },
        modifier = modifier
            .pointerInput(links) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    if (up.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
                    val at = layout?.linkAt(up.position, links) ?: return@awaitEachGesture
                    open(at)
                }
            }
            .semantics { customActions = links.map { link -> CustomAccessibilityAction("Open ${link.url}") { open(link) } } },
    )
}

/** The link under [position]; none beside the end of a line. */
private fun TextLayoutResult.linkAt(position: Offset, links: List<TextLink>): TextLink? {
    val line = getLineForVerticalPosition(position.y)
    if (position.x < getLineLeft(line) || position.x > getLineRight(line)) return null
    val offset = getOffsetForPosition(position)
    return links.firstOrNull { offset >= it.start && offset < it.end }
}

/** A scrollbar that stays visible while the value is longer than its box. */
private fun Modifier.scrollbar(state: ScrollState, color: Color): Modifier = drawWithContent {
    drawContent()
    if (state.maxValue > 0 && state.maxValue < Int.MAX_VALUE) {
        val total = size.height + state.maxValue
        val thumb = size.height * size.height / total
        drawRect(color.copy(alpha = 0.4f), Offset(size.width - 4.dp.toPx(), state.value * size.height / total), Size(4.dp.toPx(), thumb))
    }
}

@Composable
private fun ActionButton(action: ScanAction, ink: Color, tag: String) {
    Box(
        Modifier.clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = action.onClick).testTag(tag)
            .semantics { contentDescription = action.label }.padding(8.dp),
        Alignment.Center,
    ) {
        if (action.icon != null) Image(action.icon, null, Modifier.size(24.dp)) else Text(action.label, color = ink, fontSize = 13.sp)
    }
}

/** What a scanned code holds: its value, selectable and linked, with copy, share and the action its kind offers ([open], absent for plain text). */
@Composable
fun ScanResultCard(title: String, value: String, ink: Color, field: Color, copy: ScanAction, share: ScanAction, open: ScanAction?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(18.dp).testTag("scan_result")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.Top) {
            Text(title, color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            ActionButton(copy, ink, "copy_qr_text")
            Spacer(Modifier.width(10.dp))
            ActionButton(share, ink, "share_qr_text")
            if (open != null) {
                Spacer(Modifier.width(10.dp))
                ActionButton(open, ink, "openWith")
            }
        }
        val scroll = rememberScrollState()
        Box(
            Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(field)
                .heightIn(max = 200.dp).scrollbar(scroll, ink).verticalScroll(scroll).padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            SelectionContainer { LinkedText(value, ink, Modifier.testTag("scan_result_text")) }
        }
    }
}
