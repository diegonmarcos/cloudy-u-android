package com.diegonmarcos.superapp.wallet

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.distinctUntilChanged

private val CardDp = 200.dp
private val PeekDp = 96.dp

// ─── Cards tab deck (vertical peek-stack) ────────────────────────────────────

@Composable
internal fun WalletDeck(
    cards: List<WalletStore.Card>,
    mode: WalletMode,
    onModeChange: (WalletMode) -> Unit,
    onAddTap: () -> Unit,
    onOpenVcard: () -> Unit,
    showAddTile: Boolean = true,
) {
    val deck = remember(cards, showAddTile) {
        if (showAddTile) cards + AddCardSentinel else cards
    }
    if (deck.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No items on this tab.", color = Color(0x99FFFFFF), fontSize = 14.sp)
        }
        return
    }

    val slotCount  = Int.MAX_VALUE
    val initialIdx = remember(deck.size) {
        (slotCount / 2) - ((slotCount / 2) % deck.size)
    }
    val listState  = rememberLazyListState(initialFirstVisibleItemIndex = initialIdx)
    val selectedId = (mode as? WalletMode.Selected)?.cardId
    val density    = LocalDensity.current

    var programmaticScrolling by remember { mutableStateOf(false) }

    LaunchedEffect(selectedId) {
        if (selectedId == null) return@LaunchedEffect
        val info      = listState.layoutInfo
        val slot      = info.visibleItemsInfo.firstOrNull { deck[it.index % deck.size].id == selectedId }?.index
            ?: listState.firstVisibleItemIndex
        val viewportH = info.viewportEndOffset - info.viewportStartOffset
        val cardPx    = with(density) { CardDp.toPx() }.toInt()
        programmaticScrolling = true
        runCatching { listState.animateScrollToItem(slot, -((viewportH - cardPx) / 2)) }
        programmaticScrolling = false
    }

    LaunchedEffect(listState, selectedId) {
        if (selectedId == null) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling -> if (scrolling && !programmaticScrolling) onModeChange(WalletMode.Idle) }
    }

    LazyColumn(
        state               = listState,
        verticalArrangement = Arrangement.spacedBy(-(CardDp - PeekDp)),
        contentPadding      = PaddingValues(top = 32.dp, bottom = 96.dp),
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                enabled           = selectedId != null,
                interactionSource = remember { MutableInteractionSource() },
                indication        = null,
            ) { onModeChange(WalletMode.Idle) },
    ) {
        items(count = slotCount) { slot ->
            val card       = deck[slot % deck.size]
            val isSelected = selectedId == card.id
            val isFaded    = selectedId != null && !isSelected

            val alpha by animateFloatAsState(
                targetValue   = if (isFaded) 0.16f else 1f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                label         = "alpha",
            )
            val lift by animateDpAsState(
                targetValue   = if (isSelected) (-22).dp else 0.dp,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                label         = "lift",
            )
            val scale by animateFloatAsState(
                targetValue   = if (isSelected) 1.06f else 1f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                label         = "scale",
            )
            val elevation by animateFloatAsState(
                targetValue   = if (isSelected) 24f else 8f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                label         = "elev",
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(CardDp)
                    .zIndex(if (isSelected) 1f else 0f)
                    .graphicsLayer {
                        this.alpha      = alpha
                        translationY    = lift.toPx()
                        scaleX          = scale
                        scaleY          = scale
                        shadowElevation = elevation
                    },
            ) {
                if (card.id == AddCardSentinel.id) {
                    WalletAddTile(onClick = {
                        if (selectedId != null) onModeChange(WalletMode.Idle) else onAddTap()
                    })
                } else {
                    WalletDeckCard(
                        card       = card,
                        isSelected = isSelected,
                        onCardTap  = {
                            when {
                                card.kind == "vcard" -> onOpenVcard()
                                isSelected           -> onModeChange(WalletMode.Full(card.id))
                                selectedId != null   -> onModeChange(WalletMode.Idle)
                                else                 -> onModeChange(WalletMode.Selected(card.id))
                            }
                        },
                        onInfoTap  = { onModeChange(WalletMode.Config(card.id)) },
                    )
                }
            }
        }
    }
}

// ─── IDs and VCards tabs (one UI: All / EU / BR over front images) ───────────

@Composable
internal fun WalletDocumentsTab(
    cards: List<WalletStore.Card>,
    vcards: Boolean,
    onCardTap: (WalletStore.Card) -> Unit,
) {
    var filter by remember { mutableStateOf(CountryFilter.All) }
    var types by remember { mutableStateOf(setOf("id", "license")) }
    val licenseKinds = setOf("id_driving_es", "id_driving_br", "id_boat_es")
    val filtered = remember(cards, filter, types) {
        if (vcards) {
            vcardCards(cards, filter)
        } else {
            idCards(cards, filter).filter { (if (it.kind in licenseKinds) "license" else "id") in types }
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        // Filter strip: [All] [EU] [BR], and on IDs  |  [ID] [Licenses]
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CountryFilter.entries.forEach { FilterChip(it.label, it == filter) { filter = it } }
            if (!vcards) {
                Spacer(Modifier.size(1.dp, 18.dp).background(Color(0x44FFFFFF)))
                listOf("id" to "ID", "license" to "Licenses").forEach { (key, label) ->
                    FilterChip(label, key in types) { types = if (key in types) types - key else types + key }
                }
            }
        }
        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nothing for this filter.", color = Color(0x99FFFFFF), fontSize = 14.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(filtered) { card ->
                    Box(Modifier.fillMaxWidth().height(CardDp).clickable { onCardTap(card) }) {
                        WalletCardView(card = card, isExpanded = false, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Color(0xFF7C3AED) else Color(0x20FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
    }
}

// ─── Passes tab (transit + gym, vertical scroll) ─────────────────────────────

@Composable
internal fun WalletPassesTab(
    passes: List<WalletStore.Card>,
    onCardTap: (WalletStore.Card) -> Unit,
) {
    if (passes.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No passes.", color = Color(0x99FFFFFF), fontSize = 14.sp)
        }
        return
    }
    LazyColumn(
        modifier            = Modifier.fillMaxSize(),
        contentPadding      = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(passes) { pass ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CardDp)
                    .shadow(8.dp, RoundedCornerShape(16.dp))
                    .clickable { onCardTap(pass) },
            ) {
                WalletCardView(card = pass, isExpanded = false, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

// ─── Deck card wrapper ────────────────────────────────────────────────────────

@Composable
private fun WalletDeckCard(
    card: WalletStore.Card,
    isSelected: Boolean,
    onCardTap: () -> Unit,
    onInfoTap: () -> Unit,
) {
    val borderAlpha by animateFloatAsState(
        targetValue   = if (isSelected) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label         = "glow",
    )

    Box(modifier = Modifier.fillMaxSize().clickable(onClick = onCardTap)) {
        WalletCardView(card = card, isExpanded = isSelected, modifier = Modifier.fillMaxSize())
        if (borderAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(2.dp, Color.White.copy(alpha = 0.55f * borderAlpha), RoundedCornerShape(20.dp)),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0xB3000000))
                .clickable(onClick = onInfoTap),
            contentAlignment = Alignment.Center,
        ) {
            Text("i", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun WalletAddTile(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .shadow(elevation = 8.dp, shape = RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF0A0A0A))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text("+", color = Color.White, fontSize = 72.sp, fontWeight = FontWeight.Light)
    }
}

// ─── Shared card visual dispatch ─────────────────────────────────────────────

@Composable
internal fun WalletCardView(
    card: WalletStore.Card,
    isExpanded: Boolean,
    modifier: Modifier = Modifier,
) {
    when (card.category) {
        "id", "doc" -> { DocumentFace(card = card, back = false, modifier = modifier); return }
    }
    if (card.kind in vcardKinds) {
        VcardFace(card = card, back = false, modifier = modifier)
        return
    }
    when (card.kind) {
        "credit", "debit", "virtual_debit" -> { BankCardView(card = card, isExpanded = isExpanded, modifier = modifier); return }
        "transit"                           -> { TransitPassView(card = card, modifier = modifier); return }
        "gym"                               -> { MembershipCardView(card = card, modifier = modifier); return }
    }
    GenericCardView(card = card, isExpanded = isExpanded, modifier = modifier)
}

@Composable
private fun GenericCardView(
    card: WalletStore.Card,
    isExpanded: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.clip(RoundedCornerShape(20.dp))) {
        PlainImage(card.kind, back = false, modifier = Modifier.fillMaxSize())
        Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
            Text(card.brand, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(card.tagline, color = Color(0xCCFFFFFF), fontSize = 13.sp, lineHeight = 16.sp)
            Spacer(modifier = Modifier.weight(1f))
            if (card.number.isNotBlank()) Text(card.number, color = Color.White, fontSize = 16.sp, fontFamily = FontFamily.Monospace)
            if (card.barcode.isNotBlank()) {
                Text("⌫ ${card.barcode}", color = Color(0xCCFFFFFF), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
            Spacer(modifier = Modifier.size(4.dp))
            Text(card.kind.uppercase(), color = Color(0x88FFFFFF), fontSize = if (isExpanded) 11.sp else 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}
