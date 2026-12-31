package com.diegonmarcos.cloudagenda.ui

import androidx.compose.runtime.Composable
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.cloudlib.wysiwyg.annotate
import com.diegonmarcos.cloudlib.wysiwyg.WysiwygEditor
import com.diegonmarcos.cloudlib.wysiwyg.WysiwygColors
import com.diegonmarcos.cloudlib.wysiwyg.TextFormat
import com.diegonmarcos.cloudlib.wysiwyg.Codecs
import com.diegonmarcos.cloudlib.wysiwyg.BlockKind
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.DialogProperties
import com.diegonmarcos.cloudagenda.data.TripRoadmap
import com.diegonmarcos.cloudagenda.data.TripTarget
import com.diegonmarcos.cloudagenda.time.LocalDate
import com.diegonmarcos.cloudagenda.time.LocalDateTime
import com.diegonmarcos.cloudagenda.time.systemZoneId
import com.diegonmarcos.cloudagenda.time.zoneOffsetSeconds
import com.diegonmarcos.clocktools.ClockLook
import com.diegonmarcos.clocktools.ClockSubpages
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.TopBarDecl
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// The browser's half of the shared screens (#2490): the declarations come from the page's documents, and what only the phone can do says so.

private fun doc(name: String): String = FleetPlatform.current.docs.require(name)

internal actual fun platformNavDecl(): NavDecl = NavDecl.parse(doc("ui.sections"), doc("ui.bottom_nav"), doc("ui.default_section"))

@OptIn(ExperimentalEncodingApi::class)
internal actual fun platformTopBarDecl(): TopBarDecl? = TopBarDecl.fromBuildConfig(Base64.encode(doc("ui.top_bar").encodeToByteArray()))

internal actual fun platformCalendarViews(): String = Json.parseToJsonElement(doc("ui.calendar_views")).jsonArray.joinToString(",") {
    val view = it.jsonObject
    view.getValue("id").jsonPrimitive.content + ":" + view.getValue("label").jsonPrimitive.content
}

@Composable
internal actual fun platformString(name: String): String = fleetString(name)

internal actual fun platformIo(): CoroutineDispatcher = Dispatchers.Default

/** A page has no system bars of its own. */
@Composable
internal actual fun platformSystemBars(barsDark: Boolean) = Unit

/** A page has no system Back: every page is reached from the bars. */
@Composable
internal actual fun platformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

/** The one notice the screens raise reports a calendar import, which arrives only through the phone's intents. */
@Composable
internal actual fun platformToaster(): (String) -> Unit = { println(it) }

internal actual fun platformEditorDialog(): DialogProperties = DialogProperties(usePlatformDefaultWidth = false)

private var clockShown by mutableStateOf<String?>(null)

@Composable
internal actual fun platformClockShown(): String? = clockShown

internal actual fun platformClockDark(page: String?): Boolean = ClockLook.darkChrome(page)

internal actual fun platformClockSubpage(id: String): String = ClockSubpages.resolve(id) ?: id

internal actual fun platformClockBackground(): Long = ClockLook.BACKGROUND

/** Links to a Clock page come from the phone's notifications. */
@Composable
internal actual fun platformClockLink(): String? = null

internal actual fun platformClockLinkDone() = Unit

@Composable
internal actual fun platformFullClock(page: String, modifier: Modifier) {
    DisposableEffect(page) {
        clockShown = page
        onDispose { clockShown = null }
    }
    when (page) {
        "world" -> WebWorldClock(modifier)
        "alarms", "timers", "bedtime" -> KitUnavailable(
            "Only on the phone", "Alarms, timers and bedtime ring through Android's alarm service, which a web page does not have.", modifier.testTag("tasks:clock:phone-only"),
        )
        else -> KitUnavailable(
            "Only on the phone", "The stopwatch, interval and pomodoro screens are the Android half of the fleet's clock and are not yet shared with the browser.",
            modifier.testTag("tasks:clock:phone-only"),
        )
    }
}

@Composable
internal actual fun platformTripOpener(trip: TripRoadmap, go: (String, String?) -> Unit): (String) -> Unit = { target ->
    val actions = FleetPlatform.current.actions
    when (val t = TripTarget.parse(target)) {
        is TripTarget.Here -> go(t.section, t.page)
        is TripTarget.CloudMe -> actions.openFleetApp("cloud-me", t.page)
        is TripTarget.App -> actions.openFleetApp(t.id, null)
        null -> Unit
    }
}

@Composable
internal actual fun platformLegacyWeb(tab: String, modifier: Modifier) = KitUnavailable(
    "Only on the phone", "The calendar feeds and their CalDAV sign-in are kept by the phone's calendar engine; a web page cannot reach it.",
    modifier.testTag("tasks:feeds:phone-only"),
)

@Composable
internal actual fun platformCredentials(): CredentialDoor = remember {
    object : CredentialDoor {
        private val why = "Cloud Account is on the phone: a web page takes no credential from it."
        override fun take(id: String, label: String) = TakenCredential(null, why)
        override fun open(): String = why
    }
}

@Composable
internal actual fun platformNotePreview(body: String, blocks: Int): List<NotePreviewLine> {
    val p = LocalKitPalette.current
    val colors = WysiwygColors(p.textPrimary, p.accent, p.surface, p.hairline, p.textSecondary)
    val doc = remember(body) { Codecs.decode(TextFormat.Markdown, body) }
    return doc.blocks.take(blocks).withIndex().filterNot { (_, b) -> b.kind == BlockKind.Rule || b.text.isBlank() }.map { (i, b) ->
        val mark = when (b.kind) {
            BlockKind.Bullet -> "•"
            BlockKind.Numbered -> "${i + 1}."
            else -> ""
        }
        NotePreviewLine(mark, annotate(b, colors), b.kind == BlockKind.Heading)
    }
}

@Composable
internal actual fun platformNoteEditor(body: String, onChange: (String) -> Unit, modifier: Modifier) = WysiwygEditor(body, TextFormat.Markdown, onChange, modifier)

private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
private val DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

@Composable
internal actual fun platformFixtureNotice() = Unit

internal actual fun platformSeededDeleteText(name: String): String = "\"$name\" is deleted with all its lists and tasks."

internal actual fun platformMonthName(month: Int, full: Boolean): String = MONTHS[month - 1].let { if (full) it else it.take(3) }

internal actual fun platformDayName(isoDay: Int, narrow: Boolean): String = DAYS[isoDay - 1].take(if (narrow) 1 else 3)

internal actual fun platformNoteLabel(ms: Long, now: Long): String {
    if (ms <= 0L) return ""
    val zone = systemZoneId()
    fun wall(at: Long): LocalDateTime = LocalDateTime.ofEpochSecond(at.floorDiv(1000L) + zoneOffsetSeconds(zone, at.floorDiv(1000L)))
    val t = wall(ms)
    val today: LocalDate = wall(now).toLocalDate()
    val day = "${t.dayOfMonth} ${platformMonthName(t.monthValue, false)}"
    return when {
        t.toLocalDate() == today -> t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0')
        t.year == today.year -> day
        else -> "$day ${t.year}"
    }
}
