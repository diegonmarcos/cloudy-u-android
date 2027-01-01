package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import com.diegonmarcos.superapp.navbarbottom.NavBarBottom
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.islandEntries
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ─── Top-level tabs ───────────────────────────────────────────────────────────

/** Top-level wallet tabs. Events is a container with its own inner nav
 *  (Tickets / Bookings / Passes / Cal). [section] is the tab's id in build.json::ui.sections (#868). */
enum class WalletTab(val label: String, val section: String) {
    IDs("IDs", "ids"),
    /** #2528 the raised centre item, where the wallet opens. */
    Wallet("Wallet", "wallet"),
    /** Payment cards — the tab is called Pay because that is what you open it
     *  to do; the deck it holds is still the banking cards. */
    Pay("Pay", "pay"),
    /** The #2484 icon grid of every page. */
    Home("Home", "home"),
    /** Same UI as IDs: the business and imported VCards and the Lnktree > Connect ones (#2489). */
    Vcards("VCards", "vcards"),
    Tickets("Events", "events"),
    /** Still a destination, no longer a pill: it is Settings in the first row. Kept in the enum because it is where [WalletFragment]
     *  routes to render WalletSystemConfigTab — a mode, not a menu entry. */
    Config("Config", "config"),
}

/** Sub-tabs rendered inside the Events section. */
enum class TicketsSubTab(val label: String, val page: String) {
    Events("Tickets", "tickets"),
    Bookings("Bookings", "bookings"),
    Passes("Passes", "passes"),
    Calendar("Cal", "cal"),
}

// ─── Tab strips ───────────────────────────────────────────────────────────────

/**
 * The wallet's bottom-nav items are build.json::ui.bottom_nav (#868): VCards · IDs · Wallet · Pay · Events (#2528), read through
 * [NavDecl] ([WalletHost.nav]), never listed here.
 *
 * [walletTabOf] maps an item to its destination; "me" has none, because it LEAVES this app for cloud-me (a Home grid tile). Home and
 * Config are sections but not bar items: the first row opens them.
 */
internal fun walletTabOf(sectionId: String): WalletTab? = WalletTab.entries.firstOrNull { it.section == sectionId }

/** The Events strip's page → sub-tab; the first one for an id the declaration does not name. */
internal fun walletSubTabOf(pageId: String): TicketsSubTab =
    TicketsSubTab.entries.firstOrNull { it.page == pageId } ?: TicketsSubTab.Events

/**
 * [nav]'s bar on the fleet's NavBarBottom, which draws the declared centre item (Wallet) raised (#2528). Config lights no item.
 */
@Composable
internal fun WalletBottomNav(
    nav: NavDecl,
    selected: WalletTab,
    onSelect: (WalletTab) -> Unit,
    modifier: Modifier = Modifier,
    collapsed: Boolean = false,
) {
    val entries = nav.islandEntries()
    // The bar is the fleet's, in the fleet's colours: nothing about it is the wallet's to set.
    // #2099 it leaves with the rest of the chrome (the shared hide state) and gives its row to the content.
    com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility(modifier) {
        NavBarBottom(
            entries = entries,
            selectedId = nav.bottomSections().firstOrNull { walletTabOf(it.id) == selected }?.id,
            onSelect = { entry -> walletTabOf(entry.id)?.let(onSelect) },
            dark = true,
            collapsed = collapsed,
            emphasis = listOf(Accent, Accent),   // the approved mock: a red Wallet button
        )
    }
}

/** A tab's filter strip: its section's `pages`, drawn by the host ([WalletHost.PageStrip]) on the fleet's PageTabs. */
@Composable
internal fun WalletFilterStrip(nav: NavDecl, host: WalletHost?, tab: WalletTab, selected: String, onSelect: (String) -> Unit) {
    val pages = nav.section(tab.section)?.pages.orEmpty()
    if (pages.isNotEmpty()) host?.PageStrip(pages = pages, selectedId = selected, onSelect = { onSelect(it.id) })
}

// ─── Archive toggle ───────────────────────────────────────────────────────────

@Composable
internal fun WalletArchiveToggle(
    showingArchive: Boolean,
    upcomingCount: Int,
    archiveCount: Int,
    onToggle: () -> Unit,
) {
    val label = if (showingArchive) "← Back to Upcoming  ($upcomingCount)"
                else               "Archive  ($archiveCount)"
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(if (showingArchive) Color(0xFF7C3AED) else Color(0x22FFFFFF))
                .clickable(onClick = onToggle)
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = if (showingArchive) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

// ─── Calendar agenda ─────────────────────────────────────────────────────────

@Composable
internal fun WalletCalendarView(
    tickets: List<WalletStore.Card>,
    bookings: List<WalletStore.Card>,
    showArchive: Boolean,
    upcomingCount: Int,
    archiveCount: Int,
    onToggleArchive: () -> Unit,
    onTicketTap: (WalletStore.Card) -> Unit,
    onBookingTap: (WalletStore.Card) -> Unit,
) {
    val tFiltered = remember(tickets, showArchive) {
        (if (showArchive) tickets.filter { it.isPastTicket } else tickets.filter { !it.isPastTicket })
            .sortedBy { it.eventAt }
    }
    val bFiltered = remember(bookings, showArchive) {
        (if (showArchive) bookings.filter { it.isPastBooking } else bookings.filter { !it.isPastBooking })
            .sortedBy { it.eventAt }
    }
    val grouped = remember(tFiltered) {
        tFiltered.groupBy { WalletDates.day(it.eventAt).toString() }   // already in date order
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Left — event tickets, grouped by day
            CalendarColumn(
                title = "Tickets",
                empty = if (showArchive) "No past events." else "No upcoming events.",
                isEmpty = tFiltered.isEmpty(),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                grouped.forEach { (dateKey, dayTickets) ->
                    item(key = "h-$dateKey") {
                        Text(
                            text = humanDate(dayTickets.first().eventAt),
                            color = Color(0xCCFFFFFF), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(dayTickets, key = { it.id }) { t ->
                        CalendarRow(ticket = t, onClick = { onTicketTap(t) })
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }
            Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(Color(0x22FFFFFF)))
            // Right — bookings as date-range bars
            CalendarColumn(
                title = "Bookings",
                empty = if (showArchive) "No past stays." else "No upcoming stays.",
                isEmpty = bFiltered.isEmpty(),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                items(bFiltered, key = { it.id }) { b ->
                    BookingRangeRow(booking = b, onClick = { onBookingTap(b) })
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
        WalletArchiveToggle(
            showingArchive = showArchive,
            upcomingCount  = upcomingCount,
            archiveCount   = archiveCount,
            onToggle       = onToggleArchive,
        )
    }
}

/** One calendar column with a sticky-ish header and a scrolling body.
 *  [content] supplies LazyColumn items; empties render the [empty] hint. */
@Composable
private fun CalendarColumn(
    title: String,
    empty: String,
    isEmpty: Boolean,
    modifier: Modifier = Modifier,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Column(modifier = modifier) {
        Text(
            title.uppercase(),
            color = Color(0x88FFFFFF), fontSize = 10.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
        if (isEmpty) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(empty, color = Color(0x99FFFFFF), fontSize = 12.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                content()
            }
        }
    }
}

/** Compact booking row for the calendar column — check-in → check-out
 *  with the nights count, distinct from the point-in-time ticket rows. */
@Composable
private fun BookingRangeRow(booking: WalletStore.Card, onClick: () -> Unit) {
    val accent = Color(booking.accent.toULong().toLong())
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x22FFFFFF))
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Text(booking.brand, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(modifier = Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(WalletDates.monthDay(booking.eventAt), color = Color.White, fontSize = 11.sp)
            Box(modifier = Modifier.weight(1f).padding(horizontal = 4.dp).height(3.dp)
                .clip(RoundedCornerShape(2.dp)).background(accent))
            Text(WalletDates.monthDay(booking.checkOutAt), color = Color.White, fontSize = 11.sp)
        }
        Text("${booking.nights} night${if (booking.nights == 1) "" else "s"}",
            color = Color(0x88FFFFFF), fontSize = 10.sp)
    }
}

@Composable
private fun CalendarRow(ticket: WalletStore.Card, onClick: () -> Unit) {
    val accent  = Color(ticket.accent.toULong().toLong())
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x22FFFFFF))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.width(60.dp)) {
            Text(WalletDates.time(ticket.eventAt), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(ticket.kind.uppercase(), color = Color(0x88FFFFFF), fontSize = 9.sp)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(ticket.brand,   color = Color.White,       fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(ticket.tagline, color = Color(0xCCFFFFFF), fontSize = 12.sp)
            if (ticket.eventLocation.isNotBlank()) Text(ticket.eventLocation, color = Color(0x88FFFFFF), fontSize = 11.sp)
        }
        Box(modifier = Modifier.width(6.dp).height(36.dp).clip(RoundedCornerShape(3.dp)).background(accent))
    }
}

private fun humanDate(millis: Long): String {
    val pretty = "${WalletDates.weekday(millis)} · ${WalletDates.day(millis).year}"
    return when (WalletDates.day(millis)) {
        WalletDates.day(WalletDates.now()) -> "Today · $pretty"
        WalletDates.day(WalletDates.at(1, 12, 0)) -> "Tomorrow · $pretty"
        else -> pretty
    }
}
