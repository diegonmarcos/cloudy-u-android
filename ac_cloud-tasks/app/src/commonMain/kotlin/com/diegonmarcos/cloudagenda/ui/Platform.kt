package com.diegonmarcos.cloudagenda.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.window.DialogProperties
import com.diegonmarcos.cloudagenda.data.TripRoadmap
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.TopBarDecl
import kotlinx.coroutines.CoroutineDispatcher

/*
 * What the shared screens ask the platform under them (#2490). Android: PlatformAndroid.kt (src/main). Browser:
 * PlatformWasm.kt (src/wasmJsMain), where a thing only the phone can do says so.
 */

/** The navigation declaration of build.json::ui. */
internal expect fun platformNavDecl(): NavDecl

/** build.json::ui.top_bar; null = the app declares none. */
internal expect fun platformTopBarDecl(): TopBarDecl?

/** build.json::ui.calendar_views as "id:label,...". */
internal expect fun platformCalendarViews(): String

/** A string of src/main/res/values by name. */
@Composable
internal expect fun platformString(name: String): String

/** Where blocking reads and writes run. */
internal expect fun platformIo(): CoroutineDispatcher

@Composable
internal expect fun platformSystemBars(barsDark: Boolean)

@Composable
internal expect fun platformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** A short notice over the page. */
@Composable
internal expect fun platformToaster(): (String) -> Unit

internal expect fun platformEditorDialog(): DialogProperties

// ── the Clock (libs:clock-tools) ──

/** The Clock page on screen now, null when none is. */
@Composable
internal expect fun platformClockShown(): String?

/** Whether the Clock page [page] is a dark one. */
internal expect fun platformClockDark(page: String?): Boolean

/** A Clock page id, an old one resolved. */
internal expect fun platformClockSubpage(id: String): String

internal expect fun platformClockBackground(): Long

/** A link to a Clock page waiting to be opened. */
@Composable
internal expect fun platformClockLink(): String?

internal expect fun platformClockLinkDone()

@Composable
internal expect fun platformFullClock(page: String, modifier: Modifier)

// ── what only an app around the page can do ──

/** A tap on a trip tile: a page of this app ([go]) or another app. */
@Composable
internal expect fun platformTripOpener(trip: TripRoadmap, go: (String, String?) -> Unit): (String) -> Unit

/** Settings > Feeds: the calendar engine's own configuration page. */
@Composable
internal expect fun platformLegacyWeb(tab: String, modifier: Modifier)

/** A credential filed in Cloud Account: [value] null = not taken, and [line] says why. */
internal class TakenCredential(val value: String?, val line: String)

internal interface CredentialDoor {
    /** Blocking. */
    fun take(id: String, label: String): TakenCredential

    /** Opens the place the credential is typed; "" or why it did not open. */
    fun open(): String
}

@Composable
internal expect fun platformCredentials(): CredentialDoor

// ── what only a build with seeded and fixture rows says ──

/** The line over the views that draw the APK's fixture rows; a build with no fixture draws none. */
@Composable
internal expect fun platformFixtureNotice()

/** The question before a seeded project is deleted. */
internal expect fun platformSeededDeleteText(name: String): String

// ── libs:wysiwyg, the note body ──

/** One line of a card's preview: [mark] is its bullet or number, "" for none. */
internal class NotePreviewLine(val mark: String, val text: AnnotatedString, val heading: Boolean)

/** The first [blocks] blocks of a Markdown [body], rules and blank ones left out. */
@Composable
internal expect fun platformNotePreview(body: String, blocks: Int): List<NotePreviewLine>

@Composable
internal expect fun platformNoteEditor(body: String, onChange: (String) -> Unit, modifier: Modifier)

// ── the localised names and times ──

internal expect fun platformMonthName(month: Int, full: Boolean): String

/** [isoDay] Monday = 1 .. Sunday = 7; [narrow] the one-letter form. */
internal expect fun platformDayName(isoDay: Int, narrow: Boolean): String

/** A note card's time: "HH:mm" today, "d MMM" this year, "d MMM yyyy" otherwise. */
internal expect fun platformNoteLabel(ms: Long, now: Long): String
