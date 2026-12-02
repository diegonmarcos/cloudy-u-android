package com.diegonmarcos.superapp.cal

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.boards.tasks.TasksBoardTable
import com.diegonmarcos.superapp.ui.KitBubble
import com.diegonmarcos.superapp.ui.KitPopup
import java.time.LocalDate

/**
 * The Tasks popup: what the status bar's clock chip opens. #2033: a THIN REFERENCE. The table it shows (the stopwatch, the three
 * months, the Agenda, the day timelines and the Todo table) is Notify > Boards > Tasks' ([TasksBoardTable.TasksTable], boards/tasks),
 * the one implementation; this file only opens the bubble under the clock, in its declared width, scrolling, capped to the
 * height left under the anchor ([TasksPopupDecl], build.json::tasks_popup). It keeps no view, table or field of its own.
 */
object TasksPopup {
    /** #1646 the SHARED stopwatch's elapsed time now, ms (the board table's reading of libs:clock-tools). */
    internal fun stopwatchElapsedMs(): Long = TasksBoardTable.stopwatchElapsedMs()

    /** #1646 the bar readout: m:ss, or h:mm:ss from an hour on (the lib's text). */
    internal fun formatStopwatchBar(ms: Long): String = TasksBoardTable.formatStopwatchBar(ms)

    /** Under a Compose anchor whose window bounds are [rect], horizontally SCREEN-centered (the drop matches Battery/SysInfo). */
    fun show(host: View, rect: androidx.compose.ui.unit.IntRect) {
        TasksFeed.attach(host.context)
        // #1738 the height still free under the anchor: window height minus the bottom system inset, minus the anchor's bottom and a gap.
        val dm = host.resources.displayMetrics
        val bottomInset = androidx.core.view.ViewCompat.getRootWindowInsets(host)
            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())?.bottom ?: 0
        val windowH = host.rootView.height.takeIf { it > 0 } ?: dm.heightPixels
        val availDp = ((windowH - bottomInset - rect.bottom) / dm.density).toInt() - 16
        KitPopup.show(host, rect, KitPopup.Align.CENTER) { TasksBubble(availableHeightDp = availDp) }
    }

    /** The bubble itself, split from [show] so it can be drawn without a window. [source] is where the tables are fed from. */
    @Composable
    internal fun TasksBubble(
        source: TasksSource = TasksFeed,
        today: LocalDate = LocalDate.now(),
        decl: TasksPopupDeclaration = TasksPopupDecl.declared,
        availableHeightDp: Int? = null,
    ) {
        KitBubble(Modifier.width(decl.widthDp.dp).heightIn(max = TasksModel.bubbleMaxHeightDp(availableHeightDp, decl.maxHeightDp).dp).testTag("cal:bubble"), scroll = rememberScrollState()) {
            TasksBoardTable.TasksTable(source, today, decl)
        }
    }

    internal fun formatStopwatch(ms: Long): String = TasksBoardTable.formatStopwatch(ms)

    internal fun toggleStopwatchForTest(ctx: Context) = TasksBoardTable.toggleStopwatchForTest(ctx)

    internal fun resetStopwatchForTest(ctx: Context) = TasksBoardTable.resetStopwatchForTest(ctx)
}
