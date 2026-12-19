package app.sterna.ui.inbox

import app.sterna.core.data.settings.SortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2204 the second block of the list's top navigation is the list's own Actions and Filters as icon + name chips, from the SAME declaration
 * as the toolbar icons and the overflow. The filters are multi-select (AND). Parity: no function the toolbar had is lost, and the folders
 * stay one tap away.
 */
class ListChips2204Test {
    private fun src(path: String) = File("src/main/kotlin/app/sterna/ui/$path").readText()
    private fun ui(vararg f: ListFilter) = ListViewUi.of(ListView(filters = f.toSet()), true, SortOrder.DATE_DESC)

    @Test fun `the chips are every Action then every Filter, none dropped, Reset staying the toolbar's`() {
        val fns = chipFunctions(ui()).map { it.name }
        assertEquals(
            listOf(
                "ACTION_SELECT_ALL", "ACTION_MARK_READ", "ACTION_MARK_UNREAD", "ACTION_IMPORTANT", "ACTION_ARCHIVE", "ACTION_MOVE_TO_BIN",
                "FILTER_ALL", "FILTER_STARRED", "FILTER_UNREAD", "FILTER_UNREAD_MAILS", "FILTER_READ_MAILS", "FILTER_ATTACHMENTS",
                "FILTER_AUTH_CODES", "FILTER_AUTH_LINKS", "FILTER_AUTH_ANY",
            ),
            fns,
        )
        // parity with the filter menu before: every filter function is a chip (the two Alerts views appear where the Inbox offers them)
        val before = ListViewFunction.entries.filter { it.group == ListViewGroup.FILTER && it != ListViewFunction.RESET_DEFAULTS && it.visible(ui()) }
        assertTrue(fns.containsAll(before.map { it.name }))
        assertTrue(chipFunctions(ListViewUi(alertCounts = app.sterna.core.data.mail.AlertCounts(1, 1, 0))).map { it.name }.containsAll(listOf("FILTER_ALERTS", "FILTER_NO_ALERTS")))
    }

    @Test fun `every chip has a catalog icon and its own name`() {
        for (fn in ListViewFunction.entries) assertTrue("${fn.name} has an icon", fn.chipIconName().isNotBlank())
        val names = chipFunctions(ui()).map { it.name }
        assertEquals(names.size, names.toSet().size)
    }

    @Test fun `the filter chips are multi-select, each on by itself`() {
        assertEquals(emptySet<String>(), chipSelectedIds(ui()).minus("FILTER_ALL"))
        val both = chipSelectedIds(ui(ListFilter.STARRED, ListFilter.UNREAD_MAILS, ListFilter.ATTACHMENTS))
        assertEquals(setOf("FILTER_STARRED", "FILTER_UNREAD_MAILS", "FILTER_ATTACHMENTS"), both)
        assertFalse("an Action is never drawn on", chipSelectedIds(ui(ListFilter.STARRED)).any { it.startsWith("ACTION_") })
        // toggling is independent and combines (AND)
        var v = ListView(filters = emptySet())
        for (f in listOf(ListFilter.STARRED, ListFilter.UNREAD_MAILS, ListFilter.ATTACHMENTS)) v = v.toggled(f)
        assertEquals(setOf(ListFilter.STARRED, ListFilter.UNREAD_MAILS, ListFilter.ATTACHMENTS), v.filters)
        assertEquals(setOf(ListFilter.STARRED, ListFilter.ATTACHMENTS), v.toggled(ListFilter.UNREAD_MAILS).filters)
        val shape = v.shape()
        assertTrue(shape.starred && shape.attachments && shape.unreadMails)
    }

    @Test fun `Read Mails is a filter and narrows to read mails`() {
        assertTrue(ListView(filters = setOf(ListFilter.READ_MAILS)).shape().readMails)
        assertFalse(ListView(filters = setOf(ListFilter.STARRED)).shape().readMails)
    }

    @Test fun `the Actions chips run the actions, and with nothing selected the view model selects first`() {
        val ran = mutableListOf<ListAction>()
        val actions = ListViewActions({}, {}, {}, onAction = { ran += it })
        ListViewFunction.entries.filter { it.group == ListViewGroup.ACTIONS }.forEach { it.run(actions) }
        assertEquals(ListAction.entries.toList(), ran)
        val vm = src("inbox/InboxViewModel.kt")
        assertTrue(vm.contains("ListAction.MARK_UNREAD -> if (none) selectAll() else setSelectedRead(false)"))
        assertTrue(vm.contains("ListAction.IMPORTANT -> if (none) selectAll() else setSelectedFlagged(true)"))
        assertTrue(vm.contains("ListAction.ARCHIVE -> if (none) selectAll() else archiveSelected()"))
        assertTrue(vm.contains("ListAction.MOVE_TO_BIN -> if (none) selectAll() else deleteSelected()"))
    }

    @Test fun `the second block draws the chips instead of the folder strip, and the folders stay reachable`() {
        val nav = src("inbox/MailSideMenu.kt")
        assertTrue("the chips are drawn first", nav.indexOf("chips()") in 0 until nav.indexOf("if (sideMenu)"))
        assertTrue("the horizontal modes no longer draw a folder strip", nav.substringAfter("} else {").contains("content()"))
        // parity: the drawer still lists the folders, the side menu still draws them as the tree
        val screen = src("inbox/InboxScreen.kt")
        assertTrue(screen.contains("foldersForTab(ui.visibleMailboxes, folderTab)"))
        assertTrue(nav.contains("NavSectionLayout("))
    }

    @Test fun `the toolbar order is Actions, Filter, Grouping, Rank and the overflow has a titled section for each`() {
        assertEquals(
            listOf(ListViewGroup.ACTIONS, ListViewGroup.FILTER, ListViewGroup.VIEW_MODE, ListViewGroup.RANK),
            ListViewGroup.entries.toList(),
        )
        val controls = src("inbox/ListViewControls.kt")
        assertTrue(controls.contains("MenuSectionTitle(fn.group.label)"))
    }

    @Test fun `the chips are ONE sideways-scrolling row, Actions then a divider then Filters, filters as selectable chips`() {
        val chips = src("inbox/ListChips.kt")
        assertTrue(chips.contains("horizontalScroll(rememberScrollState())"))
        assertTrue(chips.contains("VerticalDivider("))
        assertTrue(chips.contains("AssistChip(onClick = { fn.run(actions) }"))
        assertTrue(chips.contains("FilterChip(selected = fn.name in on"))
        assertFalse("no second strip: the shared many-rows strip is not used for the chips", chips.contains("NavBarTopSecondRows("))
    }
}
