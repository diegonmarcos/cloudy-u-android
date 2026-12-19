package app.sterna.ui.inbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2195 two unread filters in the shared filter menu: "Unread Groups" (today's behaviour, ListFilter.UNREAD, its stored name
 * unchanged) and "Unread Mails" (ListFilter.UNREAD_MAILS). They are exclusive; only Unread Mails narrows the shape.
 */
class UnreadFilters2195Test {
    @Test fun `both filters are declared, side by side, in the filter group`() {
        val names = ListViewFunction.of(ListViewGroup.FILTER).map { it.name }
        assertEquals(names.indexOf("FILTER_UNREAD") + 1, names.indexOf("FILTER_UNREAD_MAILS"))
    }

    @Test fun `the filters are independent toggles that combine, each on or off by itself (2204)`() {
        var v = ListView(filters = emptySet())
        v = v.toggled(ListFilter.STARRED).toggled(ListFilter.UNREAD).toggled(ListFilter.UNREAD_MAILS)
        assertEquals(setOf(ListFilter.STARRED, ListFilter.UNREAD, ListFilter.UNREAD_MAILS), v.filters)
        assertEquals(setOf(ListFilter.STARRED, ListFilter.UNREAD_MAILS), v.toggled(ListFilter.UNREAD).filters)
        assertEquals(setOf(ListFilter.STARRED, ListFilter.UNREAD, ListFilter.UNREAD_MAILS, ListFilter.READ_MAILS), v.toggled(ListFilter.READ_MAILS).filters)
    }

    @Test fun `only Unread Mails narrows the shape, Unread Groups is today's behaviour`() {
        assertFalse(ListView(filters = setOf(ListFilter.UNREAD)).shape().unreadMails)
        assertTrue(ListView(filters = setOf(ListFilter.UNREAD_MAILS)).shape().unreadMails)
    }

    @Test fun `the stored view round-trips both and an old stored UNREAD still reads`() {
        val v = ListView(filters = setOf(ListFilter.UNREAD_MAILS))
        assertEquals(v.filters, ListView.decode(v.encode()).filters)
        assertEquals(setOf(ListFilter.UNREAD), ListView.decode(";;UNREAD").filters)
    }

    @Test fun `each function is active and runs its own filter`() {
        val ui = ListViewUi.of(ListView(filters = setOf(ListFilter.UNREAD_MAILS)), true, app.sterna.core.data.settings.SortOrder.DATE_DESC)
        assertTrue(ListViewFunction.FILTER_UNREAD_MAILS.isActive(ui))
        assertFalse(ListViewFunction.FILTER_UNREAD.isActive(ui))
        val ran = mutableListOf<ListFilter>()
        ListViewFunction.FILTER_UNREAD_MAILS.run(ListViewActions({}, {}, { ran += it }))
        assertEquals(listOf(ListFilter.UNREAD_MAILS), ran)
    }
}
