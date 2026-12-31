package com.diegonmarcos.cloudagenda.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.cloudlib.wysiwyg.annotate
import com.diegonmarcos.cloudlib.wysiwyg.WysiwygEditor
import com.diegonmarcos.cloudlib.wysiwyg.WysiwygColors
import com.diegonmarcos.cloudlib.wysiwyg.TextFormat
import com.diegonmarcos.cloudlib.wysiwyg.Codecs
import com.diegonmarcos.cloudlib.wysiwyg.BlockKind
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import com.diegonmarcos.clocktools.ClockLink
import com.diegonmarcos.clocktools.ClockLook
import com.diegonmarcos.clocktools.ClockSubpages
import com.diegonmarcos.cloudagenda.BuildConfig
import com.diegonmarcos.cloudagenda.R
import com.diegonmarcos.cloudagenda.data.NoteTime
import com.diegonmarcos.cloudagenda.data.TripRoadmap
import com.diegonmarcos.cloudagenda.data.TripTarget
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.TopBarDecl
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import com.diegonmarcos.superapp.uikit.KitStoreRow
import java.time.DayOfWeek
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal actual fun platformNavDecl(): NavDecl = NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION)

internal actual fun platformTopBarDecl(): TopBarDecl? = TopBarDecl.fromBuildConfig(BuildConfig.UI_TOP_BAR_B64)

internal actual fun platformCalendarViews(): String = BuildConfig.UI_CALENDAR_VIEWS

@Composable
internal actual fun platformString(name: String): String = stringResource(
    when (name) {
        "app_name" -> R.string.app_name
        "new_task_title" -> R.string.new_task_title
        "new_task_add" -> R.string.new_task_add
        "new_task_cancel" -> R.string.new_task_cancel
        "new_task_field_title" -> R.string.new_task_field_title
        "new_task_field_details" -> R.string.new_task_field_details
        "new_task_mail" -> R.string.new_task_mail
        "new_task_due" -> R.string.new_task_due
        "new_task_list" -> R.string.new_task_list
        "new_task_inbox" -> R.string.new_task_inbox
        else -> error("no string $name")
    },
)

internal actual fun platformIo(): CoroutineDispatcher = Dispatchers.IO

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
internal actual fun platformSystemBars(barsDark: Boolean) {
    val view = LocalView.current
    SideEffect {
        view.context.activity()?.window?.let { WindowCompat.getInsetsController(it, view).apply {
            isAppearanceLightStatusBars = !barsDark
            isAppearanceLightNavigationBars = !barsDark
        } }
    }
}

@Composable
internal actual fun platformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled = enabled, onBack = onBack)

@Composable
internal actual fun platformToaster(): (String) -> Unit {
    val ctx = LocalContext.current
    return { text -> Toast.makeText(ctx, text, Toast.LENGTH_LONG).show() }
}

internal actual fun platformEditorDialog(): DialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

@Composable
internal actual fun platformClockShown(): String? {
    val shown by ClockLink.shown.collectAsState()
    return shown
}

internal actual fun platformClockDark(page: String?): Boolean = ClockLook.darkChrome(page)

internal actual fun platformClockSubpage(id: String): String = ClockSubpages.resolve(id) ?: id

internal actual fun platformClockBackground(): Long = ClockLook.BACKGROUND

@Composable
internal actual fun platformClockLink(): String? {
    val link by ClockLink.pending.collectAsState()
    return link
}

internal actual fun platformClockLinkDone() { ClockLink.pending.value = null }

@Composable
internal actual fun platformFullClock(page: String, modifier: Modifier) = com.diegonmarcos.clocktools.ui.FullClock(modifier, page = page)

/** #1975 What a tap on a trip tile does: a page of this app (go), a Cloud Me page (its shortcut_action deep link), or another app's launcher. */
@Composable
internal actual fun platformTripOpener(trip: TripRoadmap, go: (String, String?) -> Unit): (String) -> Unit {
    val context = LocalContext.current
    return { target ->
        when (val t = TripTarget.parse(target)) {
            is TripTarget.Here -> go(t.section, t.page)
            is TripTarget.CloudMe -> launch(context, trip.apps["cloudme"], t.page)
            is TripTarget.App -> launch(context, trip.apps[t.id], null)
            null -> Unit
        }
    }
}

private fun launch(context: Context, pkg: String?, deepLink: String?) {
    val intent = pkg?.let { context.packageManager.getLaunchIntentForPackage(it) }
    if (intent == null) { Toast.makeText(context, "Not installed: " + (pkg ?: "unknown app"), Toast.LENGTH_SHORT).show(); return }
    if (deepLink != null) intent.putExtra("shortcut_action", deepLink)
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
internal actual fun platformLegacyWeb(tab: String, modifier: Modifier) = LegacyWeb(tab, modifier)

@Composable
internal actual fun platformCredentials(): CredentialDoor {
    val ctx = LocalContext.current
    return remember(ctx) {
        object : CredentialDoor {
            override fun take(id: String, label: String): TakenCredential =
                AccountClient.credential(ctx, id, label).let { TakenCredential(if (it.present) it.value else null, it.line) }
            override fun open(): String = AccountClient.openCredentials(ctx).orEmpty()
        }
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

@Composable
internal actual fun platformFixtureNotice() {
    val p = LocalKitPalette.current
    Text("Mock data: only the items are fake (assets/mock-tasks.json); the structure is Cloud Me's.", color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.testTag(MockTags.NOTICE))
}

internal actual fun platformSeededDeleteText(name: String): String = "\"$name\" is sample data. It is deleted with all its lists and tasks and is not seeded again."

internal actual fun platformMonthName(month: Int, full: Boolean): String =
    Month.of(month).getDisplayName(if (full) TextStyle.FULL else TextStyle.SHORT, Locale.getDefault())

internal actual fun platformDayName(isoDay: Int, narrow: Boolean): String =
    DayOfWeek.of(isoDay).getDisplayName(if (narrow) TextStyle.NARROW else TextStyle.SHORT, Locale.getDefault())

internal actual fun platformNoteLabel(ms: Long, now: Long): String = NoteTime.label(ms, now)
