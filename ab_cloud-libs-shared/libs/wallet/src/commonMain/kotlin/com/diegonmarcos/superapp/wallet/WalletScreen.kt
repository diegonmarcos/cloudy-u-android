package com.diegonmarcos.superapp.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.currentScrollPolicy

sealed class WalletMode {
    object Idle : WalletMode()
    data class Selected(val cardId: String) : WalletMode()
    data class Full(val cardId: String)     : WalletMode()
    data class Config(val cardId: String)   : WalletMode()
}

internal val AddCardSentinel = WalletStore.Card(
    id      = "__wallet_add_sentinel__",
    kind    = "add",
    brand   = "Add card",
    tagline = "Scan QR · Import .vcf / .pkpass / .pass",
    accent  = 0xFF000000L,
)

/** The whole wallet: the deck, the lists, the bar. [start] opens one section or Events page of build.json::ui (a web address). */
@Composable
fun WalletScreen(modeState: MutableState<WalletMode>, env: WalletEnv, host: WalletHost?, start: String? = null) {
    CompositionLocalProvider(LocalWalletEnv provides env, LocalWalletHost provides host) { WalletContent(modeState, env, host, start) }
}

@Composable
private fun WalletContent(modeState: MutableState<WalletMode>, env: WalletEnv, host: WalletHost?, start: String?) {
    val orderedCards: (List<WalletStore.Card>) -> List<WalletStore.Card> = { raw ->
        val (vc, rest) = raw.partition { it.kind == "vcard" }
        vc + rest
    }
    val links = remember(host) { host?.linkVcards.orEmpty().map { it.card() } }
    var cards by remember { mutableStateOf(orderedCards(WalletStore.all(env) + links)) }
    var mode  by modeState
    // #868 the bar and the Events strip are build.json::ui, as the host baked it; the wallet opens on
    // ui.default_section.
    val nav = remember(host) { host?.nav ?: NavDecl.EMPTY }
    val startSub = remember(start) { TicketsSubTab.entries.firstOrNull { it.page == start } }
    var tab   by remember {
        mutableStateOf(
            if (startSub != null) WalletTab.Tickets else (start ?: nav.default()?.id)?.let(::walletTabOf) ?: WalletTab.Pay,
        )
    }
    var ticketsSub          by remember { mutableStateOf(startSub ?: TicketsSubTab.Events) }
    var ticketsShowArchive  by remember { mutableStateOf(false) }
    var calShowArchive      by remember { mutableStateOf(false) }
    var bookingsShowArchive by remember { mutableStateOf(false) }
    var showAddSheet        by remember { mutableStateOf(false) }

    val refresh: () -> Unit = { cards = orderedCards(WalletStore.all(env) + links) }

    // ── Tab filtering ──────────────────────────────────────────────────────
    val bankingKinds = setOf("credit", "debit", "virtual_debit")
    val passKinds    = setOf("transit", "gym")

    val cardsForTab = remember(cards, tab, ticketsSub, ticketsShowArchive, bookingsShowArchive) {
        when (tab) {
            WalletTab.Pay   -> cards.filter { !it.isTicket && it.category.isEmpty() && it.kind in bankingKinds }
            WalletTab.IDs     -> idCards(cards, CountryFilter.All)
            WalletTab.Tickets -> when (ticketsSub) {
                TicketsSubTab.Events   -> cards.filter {
                    it.isTicket && (if (ticketsShowArchive) it.isPastTicket else !it.isPastTicket)
                }
                TicketsSubTab.Bookings -> cards.filter {
                    it.isBooking && (if (bookingsShowArchive) it.isPastBooking else !it.isPastBooking)
                }
                TicketsSubTab.Passes   -> cards.filter { !it.isTicket && it.kind in passKinds }
                TicketsSubTab.Calendar -> cards.filter { it.isTicket }
            }
            WalletTab.Vcards  -> vcardCards(cards, CountryFilter.All)
            WalletTab.Home    -> emptyList()
            WalletTab.Config  -> emptyList()
        }
    }

    // Calendar column needs the full ticket + booking sets (its own archive toggle filters them).
    val allTickets  = remember(cards) { cards.filter { it.isTicket } }
    val allBookings = remember(cards) { cards.filter { it.isBooking } }

    val pastCount     = remember(cards) { cards.count { it.isPastTicket } }
    val upcomingCount = remember(cards) { cards.count { it.isTicket && !it.isPastTicket } }
    val pastBookingCount     = remember(cards) { cards.count { it.isPastBooking } }
    val upcomingBookingCount = remember(cards) { cards.count { it.isBooking && !it.isPastBooking } }

    val onOpenVcard: () -> Unit = { host?.onOpenVcard() }

    val onHomeTile: (String, String) -> Unit = { section, page ->
        val target = walletTabOf(section)
        if (target == null) {
            env.openMe()
        } else {
            tab = target
            mode = WalletMode.Idle
            if (target == WalletTab.Tickets) ticketsSub = walletSubTabOf(page)
        }
    }

    fun cardOrIdle(id: String): WalletStore.Card? {
        val c = cards.firstOrNull { it.id == id }
        if (c == null) mode = WalletMode.Idle
        return c
    }

    val hideChrome = mode is WalletMode.Full || mode is WalletMode.Config
    // #532 the shared bar's scroll-collapse, hung on the content it sits under. Keyed on where you
    // are so a new tab starts with the labels back, not collapsed by the last tab's scroll.
    // #2099 the connection is the chrome's ONE (LocalNavChromeCollapse) under the fleet's scroll policy: a downward scroll hides the
    // bottom nav, the Config gear and the Events strip together (ChromeBarVisibility / PageTabs read it) and the content takes their room.
    val collapse = remember(tab, ticketsSub) { BottomNavCollapse() }.also { it.policy = currentScrollPolicy() }
    androidx.compose.runtime.CompositionLocalProvider(com.diegonmarcos.superapp.bottomnav.LocalNavChromeCollapse provides collapse) {
    // #2499 a host's first row sits above everything the wallet draws; without one the wallet is as it was
    val frame: @Composable (@Composable () -> Unit) -> Unit = { content ->
        if (host == null) content() else host.Frame(tab.section, { id -> walletTabOf(id)?.let { tab = it; mode = WalletMode.Idle } }, content)
    }
    frame {
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0B0414))) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!hideChrome) {
                // Tickets inner sub-tab strip. The top-level tabs are the bottom nav below (#531).
                if (tab == WalletTab.Tickets) {
                    TicketsSubTabStrip(
                        nav = nav,
                        host = host,
                        selected = ticketsSub,
                        onSelect = { next ->
                            if (next != ticketsSub) {
                                ticketsSub = next
                                ticketsShowArchive = false
                                bookingsShowArchive = false
                            }
                        },
                    )
                }
            }
            Box(modifier = Modifier.fillMaxWidth().weight(1f).nestedScroll(collapse)) {
                when (val m = mode) {
                    is WalletMode.Full -> {
                        cardOrIdle(m.cardId)?.let { card ->
                            when {
                                card.isBooking -> WalletBookingPage(booking = card, onBack = { mode = WalletMode.Idle })
                                card.isTicket  -> WalletTicketPage(ticket = card, onBack = { mode = WalletMode.Idle })
                                else           -> WalletFullPage(card = card, onBack = { mode = WalletMode.Idle })
                            }
                        }
                    }
                    is WalletMode.Config -> {
                        cardOrIdle(m.cardId)?.let { card ->
                            WalletConfigPage(
                                card   = card,
                                onBack = { mode = WalletMode.Idle },
                                onSave = { updated ->
                                    WalletStore.update(env, updated)
                                    refresh()
                                },
                            )
                        }
                    }
                    else -> when (tab) {
                        WalletTab.Vcards -> WalletDocumentsTab(
                            cards = cardsForTab,
                            vcards = true,
                            onCardTap = { mode = WalletMode.Full(it.id) },
                        )
                        WalletTab.Home -> host?.HomeGrid(
                            nav.sections.filter { it.id != WalletTab.Home.section },
                            onHomeTile,
                        )
                        WalletTab.Config -> WalletSystemConfigTab(onImported = refresh)

                        WalletTab.Tickets -> when (ticketsSub) {
                            TicketsSubTab.Calendar -> WalletCalendarView(
                                tickets          = allTickets,
                                bookings         = allBookings,
                                showArchive      = calShowArchive,
                                upcomingCount    = upcomingCount + upcomingBookingCount,
                                archiveCount     = pastCount + pastBookingCount,
                                onToggleArchive  = { calShowArchive = !calShowArchive },
                                onTicketTap      = { mode = WalletMode.Full(it.id) },
                                onBookingTap     = { mode = WalletMode.Full(it.id) },
                            )
                            TicketsSubTab.Passes -> WalletPassesTab(
                                passes    = cardsForTab,
                                onCardTap = { mode = WalletMode.Full(it.id) },
                            )
                            TicketsSubTab.Events -> Column(modifier = Modifier.fillMaxSize()) {
                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    WalletTicketList(
                                        tickets     = cardsForTab,
                                        onTicketTap = { mode = WalletMode.Full(it.id) },
                                    )
                                }
                                WalletArchiveToggle(
                                    showingArchive = ticketsShowArchive,
                                    upcomingCount  = upcomingCount,
                                    archiveCount   = pastCount,
                                    onToggle       = { ticketsShowArchive = !ticketsShowArchive },
                                )
                            }
                            TicketsSubTab.Bookings -> Column(modifier = Modifier.fillMaxSize()) {
                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    WalletBookingList(
                                        bookings     = cardsForTab,
                                        onBookingTap = { mode = WalletMode.Full(it.id) },
                                    )
                                }
                                WalletArchiveToggle(
                                    showingArchive = bookingsShowArchive,
                                    upcomingCount  = upcomingBookingCount,
                                    archiveCount   = pastBookingCount,
                                    onToggle       = { bookingsShowArchive = !bookingsShowArchive },
                                )
                            }
                        }

                        WalletTab.IDs -> WalletDocumentsTab(
                            cards     = cardsForTab,
                            vcards    = false,
                            onCardTap = { mode = WalletMode.Full(it.id) },
                        )

                        WalletTab.Pay -> WalletDeck(
                            cards        = cardsForTab,
                            mode         = m,
                            onModeChange = { mode = it },
                            onAddTap     = { showAddSheet = true },
                            onOpenVcard  = onOpenVcard,
                            showAddTile  = true,
                        )
                    }
                }
                // Bottom-right corner of the CONTENT, floating over the deck and above the bottom
                // nav — the nav is for where you are going, this is for how the app behaves.
                if (!hideChrome) {
                    Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                        com.diegonmarcos.superapp.bottomnav.ChromeBarVisibility {
                            WalletConfigGear(active = tab == WalletTab.Config) {
                                tab  = WalletTab.Config
                                mode = WalletMode.Idle
                            }
                        }
                    }
                }
            }
            // #531/#533 the wallet's top-level tabs, on the fleet's one bottom nav, at the BOTTOM.
            if (!hideChrome) {
                WalletBottomNav(
                    nav = nav,
                    selected = tab,
                    collapsed = collapse.collapsed,
                    onSelect = { next ->
                        if (next != tab) {
                            tab  = next
                            mode = WalletMode.Idle
                            ticketsShowArchive = false
                            calShowArchive = false
                            bookingsShowArchive = false
                        }
                    },
                )
            }
        }
        if (showAddSheet) {
            WalletAddSheet(
                onDismiss      = { showAddSheet = false },
                onCardImported = { card ->
                    WalletStore.push(env, card)
                    refresh()
                    showAddSheet = false
                },
            )
        }
    }
    }
    }
}

// ─── Config tab ──────────────────────────────────────────────────────────────

@Composable
private fun WalletSystemConfigTab(onImported: () -> Unit) {
    val env = LocalWalletEnv.current
    val host = LocalWalletHost.current
    var status by remember { mutableStateOf("") }

    val pickJson = env.rememberTextPicker("application/json") { _, text ->
        status = WalletStore.importFromJson(env, text)
        onImported()
    }

    LazyColumn(
        modifier       = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Wallet Config", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Text("Manage your wallet data and import cards.", color = Color(0x99FFFFFF), fontSize = 13.sp)
        }
        item { host?.ConfigExtra() }
        item { Spacer(modifier = Modifier.height(8.dp)) }
        item {
            ConfigSection(title = "Import") {
                ConfigAction(
                    label    = "Import wallet.json",
                    sublabel = "Loads IDs, Docs and Passes from a local JSON file",
                    onClick  = pickJson,
                )
            }
        }
        if (status.isNotBlank()) {
            item {
                StatusBanner(status)
            }
        }
        item { Spacer(modifier = Modifier.height(8.dp)) }
        item { env.PlatformConfig(host, onImported) }
        item { Spacer(modifier = Modifier.height(8.dp)) }
        item {
            ConfigSection(title = "About") {
                AboutRow("Version", env.versionName)
                AboutRow("Package", env.packageName)
            }
        }
        item { Spacer(modifier = Modifier.height(8.dp)) }
        item {
            ConfigSection(title = "Wallet Data") {
                ConfigAction(
                    label    = "Reset to defaults",
                    sublabel = "Clears all cards and reloads the built-in seed data",
                    danger   = true,
                ) {
                    WalletStore.clear(env)
                    onImported()
                    status = "Reset complete."
                }
            }
        }
    }
}

@Composable
internal fun StatusBanner(message: String) {
    val isError = message.contains("Error", ignoreCase = true)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isError) Color(0x33FF4444) else Color(0x3344FF88))
            .padding(12.dp),
    ) {
        Text(message, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
private fun AboutRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color(0x88FFFFFF), fontSize = 13.sp, modifier = Modifier.width(80.dp))
        Text(value, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
internal fun ConfigSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title.uppercase(),
            color        = Color(0x88FFFFFF),
            fontSize     = 10.sp,
            fontWeight   = FontWeight.Bold,
            letterSpacing = 1.sp,
            modifier     = Modifier.padding(start = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x18FFFFFF)),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            content()
        }
    }
}

@Composable
internal fun ConfigAction(
    label: String,
    sublabel: String,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = if (danger) Color(0xFFFF6B6B) else Color.White, fontSize = 15.sp)
            Text(sublabel, color = Color(0x66FFFFFF), fontSize = 12.sp)
        }
        Text("›", color = Color(0x55FFFFFF), fontSize = 22.sp)
    }
}
