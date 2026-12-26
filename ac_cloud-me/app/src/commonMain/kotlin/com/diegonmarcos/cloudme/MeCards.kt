package com.diegonmarcos.cloudme

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The blocks of a page stack that the APK (StackScreen) and the web page (AppRoot) both draw. */
@Composable
internal fun StackColumn(scroll: ScrollState, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp), content = content)

@Composable
internal fun MeCard(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(shape).background(MeColors.surface)
            .border(1.dp, MeColors.outline, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
    ) { content() }
}

@Composable
internal fun Heading(text: String) = Text(
    unmark(text), color = MeColors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(top = 16.dp, bottom = 2.dp),
)

@Composable
internal fun CardTitle(text: String) =
    Text(text, color = MeColors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)

@Composable
internal fun Dim(text: String) =
    Text(text, color = MeColors.textDim, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp))

@Composable
internal fun NoteCard(title: String, body: String) = MeCard {
    if (title.isNotBlank()) CardTitle(title)
    if (body.isNotBlank()) {
        Text(unmark(body), color = MeColors.textDim, fontSize = 13.sp, lineHeight = 19.sp,
            modifier = Modifier.padding(top = 6.dp))
    }
}

/** Profile-derived text carries section markers on their own line ("@brief", "@projects:"): shown as a plain label ("Brief"). */
private val MARKER = Regex("""^@(\w+):?[ \t]*$""", RegexOption.MULTILINE)
internal fun unmark(text: String) = MARKER.replace(text) { it.groupValues[1].replaceFirstChar(Char::uppercase) }
