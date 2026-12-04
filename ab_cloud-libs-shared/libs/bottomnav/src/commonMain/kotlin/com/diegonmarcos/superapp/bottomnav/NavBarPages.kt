package com.diegonmarcos.superapp.bottomnav

/**
 * #2043 PAGES of the bottom nav: the bar's icons split into pages, one page shown at a time, a horizontal swipe on the bar
 * sliding the whole row to the next page (paged and snapping, never a free scroll that shows half an icon).
 *
 * Declared per app in `build.json::ui.bottom_nav_paging` (ui.bottom_nav itself stays the plain id array every guard reads):
 *
 *   "bottom_nav_paging": {"icons_per_page": 4}                                  ui.bottom_nav cut into pages of 4, in its order
 *   "bottom_nav_paging": {"pages": [["prof","lnktree"],["inventory","llc"]]}    explicit pages, in display order
 *
 * Exactly one of the two keys. Explicit pages name every ui.bottom_nav id exactly once and no other id, and no page is empty
 * ([NavBarPages.problems]). Absent, or one page, = the bar as it always was: one row, no indicator, the same pixels.
 *
 * #2050 two optional keys beside them:
 *
 *   "names": ["Lnktree", "Buro", "Vault", "Configs"]    one name per page, in page order ("" = a page without a name). Declared
 *                                                       names turn on the EXPANDED bar: a swipe up on the bar shows every page,
 *                                                       one row per page, each with its name as a subtitle. No names = no
 *                                                       expansion, the bar looks and behaves as before.
 *   "wrap": false                                       the pages do not wrap; absent or true = past the last page comes the first
 *                                                       and before the first the last, in both directions.
 *
 * A paged bar may hold more than [MAX_BOTTOM] ids in all as long as no page holds more ([NavDecl.bottomSections]).
 *
 * The model is pure (no Compose, no Android) so the rules are unit-tested without drawing, and the wasm web root compiles it too.
 * libs:ui-nav-bars' NavBarBottom draws it.
 */
public data class NavPaging(
    /** `icons_per_page`; 0 = not declared. */
    val iconsPerPage: Int = 0,
    /** `pages`: the explicit pages, ids in display order; empty = not declared. */
    val pages: List<List<String>> = emptyList(),
    /** What could not be read from the declaration (a non-object, a non-integer size, a page that is not an id list). */
    val malformed: List<String> = emptyList(),
    /** #2050 `names`: one name per page, in page order ("" = unnamed); empty = not declared (no expanded bar). */
    val names: List<String> = emptyList(),
    /** #2050 `wrap`: the pages wrap around in both directions (absent = true). */
    val wrap: Boolean = true,
) {
    /** Something was declared (valid or not). */
    val declared: Boolean get() = iconsPerPage != 0 || pages.isNotEmpty() || malformed.isNotEmpty()

    /** #2050 the bar expands to every page on a swipe up: some page has a declared name. */
    val expandable: Boolean get() = names.any { it.isNotBlank() }

    public companion object {
        public val NONE: NavPaging = NavPaging()

        /** `ui.bottom_nav_paging` from its JSON text; blank (or `{}`) is [NONE]. Never throws: what it cannot read is [malformed]. */
        public fun parse(json: String?): NavPaging {
            val t = json?.trim().orEmpty()
            if (t.isEmpty()) return NONE
            val o = runCatching { MiniJson.parse(t) }.getOrNull() as? Map<*, *>
                ?: return NavPaging(malformed = listOf("ui.bottom_nav_paging is not a JSON object"))
            val bad = mutableListOf<String>()
            val per = when (val v = o["icons_per_page"]) {
                null -> 0
                is Number -> if (v.toDouble() == v.toInt().toDouble()) v.toInt() else { bad += "ui.bottom_nav_paging.icons_per_page is not an integer"; 0 }
                else -> { bad += "ui.bottom_nav_paging.icons_per_page is not a number"; 0 }
            }
            if (o.containsKey("icons_per_page") && per == 0 && bad.isEmpty()) bad += "ui.bottom_nav_paging.icons_per_page is 0, a page holds at least 1 icon"
            val pages = when (val v = o["pages"]) {
                null -> emptyList()
                is List<*> -> v.mapIndexed { i, p ->
                    (p as? List<*>)?.map { id -> (id as? String) ?: run { bad += "ui.bottom_nav_paging.pages[$i] holds a non-id $id"; "" } }
                        ?: run { bad += "ui.bottom_nav_paging.pages[$i] is not a list of ids"; emptyList() }
                }
                else -> { bad += "ui.bottom_nav_paging.pages is not a list"; emptyList() }
            }
            if (o.containsKey("pages") && pages.isEmpty() && bad.isEmpty()) bad += "ui.bottom_nav_paging.pages is empty"
            val names = when (val v = o["names"]) {
                null -> emptyList()
                is List<*> -> v.mapIndexed { i, n -> (n as? String) ?: run { bad += "ui.bottom_nav_paging.names[$i] is not a string"; "" } }
                else -> { bad += "ui.bottom_nav_paging.names is not a list"; emptyList() }
            }
            val wrap = when (val v = o["wrap"]) {
                null -> true
                is Boolean -> v
                else -> { bad += "ui.bottom_nav_paging.wrap is not true or false"; true }
            }
            return NavPaging(per, pages, bad, names, wrap)
        }
    }
}

public object NavBarPages {
    /** A drag further than this share of the bar's width turns the page (the approved mockup's 18%). */
    public const val TURN_FRACTION: Float = 0.18f

    /** Past the first or last page the row follows the finger at a third of its travel (rubber band), then springs back. */
    public const val RUBBER_BAND: Float = 3f

    /** A fling at least this fast (dp per second) turns the page even when the drag was short. */
    public const val FLING_DP_PER_S: Float = 400f

    /** How long the row takes to settle on a page (the mockup's 320 ms). */
    public const val SETTLE_MS: Int = 320

    /**
     * What is wrong with [paging] for a bar of [bottomNav] (empty = valid, or nothing declared). Every bar id exactly once, no
     * other id, no empty page, a positive page size, and one way of declaring it, not both.
     */
    public fun problems(paging: NavPaging, bottomNav: List<String>): List<String> = buildList {
        if (!paging.declared) return@buildList
        addAll(paging.malformed)
        if (paging.iconsPerPage != 0 && paging.pages.isNotEmpty()) add("ui.bottom_nav_paging declares both icons_per_page and pages; declare one")
        if (paging.iconsPerPage < 0) add("ui.bottom_nav_paging.icons_per_page is ${paging.iconsPerPage}, a page holds at least 1 icon")
        if (paging.pages.isNotEmpty()) {
            paging.pages.forEachIndexed { i, p -> if (p.isEmpty()) add("ui.bottom_nav_paging.pages[$i] is empty") }
            val named = paging.pages.flatten().filter { it.isNotEmpty() }
            named.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
                .forEach { add("ui.bottom_nav_paging.pages names '$it' more than once") }
            named.filter { it !in bottomNav }.distinct().forEach { add("ui.bottom_nav_paging.pages names '$it', which is not a ui.bottom_nav id") }
            bottomNav.filter { it !in named }.forEach { add("ui.bottom_nav_paging.pages leaves ui.bottom_nav id '$it' on no page") }
        }
        // #2050 a page holds at most what a one-page bar holds; the names, when declared, are one per page
        val cut = if (paging.pages.isNotEmpty()) paging.pages else if (paging.iconsPerPage > 0) split(bottomNav, paging.iconsPerPage) else emptyList()
        cut.forEachIndexed { i, p -> if (p.size > MAX_BOTTOM) add("ui.bottom_nav_paging page ${i + 1} holds ${p.size} ids, a page holds at most $MAX_BOTTOM") }
        if (paging.names.isNotEmpty() && cut.isNotEmpty() && paging.names.size != cut.size)
            add("ui.bottom_nav_paging.names holds ${paging.names.size} names for ${cut.size} pages; one name per page (\"\" for a page without one)")
    }

    /** #2050 the name of each of [count] pages as declared ([NavPaging.names]); a page without one is "". */
    public fun names(paging: NavPaging, count: Int): List<String> = List(count) { paging.names.getOrNull(it).orEmpty() }

    /**
     * The pages of [bottomNav] as [paging] declares them, in display order. Nothing declared, or a declaration with [problems],
     * is ONE page holding the whole bar in ui.bottom_nav order (fail soft: the bar as it always was, never a lost item).
     */
    public fun resolve(paging: NavPaging, bottomNav: List<String>): List<List<String>> = when {
        bottomNav.isEmpty() -> emptyList()
        !paging.declared || problems(paging, bottomNav).isNotEmpty() -> listOf(bottomNav)
        paging.pages.isNotEmpty() -> paging.pages
        else -> split(bottomNav, paging.iconsPerPage)
    }

    /** [ids] in pages of [perPage], in order; a non-positive size or a bar that fits is one page. */
    public fun split(ids: List<String>, perPage: Int): List<List<String>> =
        if (perPage <= 0 || ids.size <= perPage) listOf(ids) else ids.chunked(perPage)

    /**
     * How a bar of [entryIds] is drawn for the declared [pages]: the entry indexes per page, in display order. Null = ONE page,
     * today's single row (no pages declared, a single page, or pages that do not name every entry exactly once: a host that
     * passes a stale split never loses an item).
     */
    public fun group(entryIds: List<String>, pages: List<List<String>>): List<List<Int>>? {
        if (pages.size < 2 || pages.any { it.isEmpty() }) return null
        val named = pages.flatten()
        if (named.size != entryIds.size || named.toSet() != entryIds.toSet() || entryIds.toSet().size != entryIds.size) return null
        return pages.map { p -> p.map { entryIds.indexOf(it) } }
    }

    /** The page that holds [id] (an index into [pages]); -1 when none does. */
    public fun pageOf(pages: List<List<String>>, id: String?): Int = if (id == null) -1 else pages.indexOfFirst { id in it }

    /**
     * The page a released drag settles on: one page on from [current] when the drag travelled [TURN_FRACTION] of [widthPx] or
     * was flung at [flingPx] per second or faster, towards the drag (a drag to the LEFT, negative, shows the NEXT page), else
     * [current]. Never more than one page per gesture and never outside 0 until [count].
     */
    public fun settle(current: Int, dragPx: Float, velocityPx: Float, widthPx: Float, flingPx: Float, count: Int, wrap: Boolean = false): Int {
        if (count <= 1) return 0
        val step = when {
            dragPx <= -widthPx * TURN_FRACTION || velocityPx <= -flingPx -> 1
            dragPx >= widthPx * TURN_FRACTION || velocityPx >= flingPx -> -1
            else -> 0
        }
        // #2050 a wrapping bar turns from the last page to the first and from the first to the last
        if (wrap) return ((current + step) % count + count) % count
        return (current + step).coerceIn(0, count - 1)
    }

    /**
     * #2050 where page [page] is drawn, in page widths from the bar's left edge, when the row shows position [shown] (fractional while
     * a finger drags or the row settles). Without [wrap] simply `page - shown`; with it the shortest way round, in
     * [-count/2, count/2): the last page sits left of the first, so a swipe past either end shows the page on the other end.
     */
    public fun rowOffset(page: Int, shown: Float, count: Int, wrap: Boolean): Float {
        val d = page - shown
        if (!wrap || count <= 1) return d
        val half = count / 2f
        return ((d + half) % count + count) % count - half
    }

    /**
     * #2050 [shown] moved by whole turns of [count] pages to the turn nearest [target]: the same picture on a wrapping bar ([rowOffset]),
     * so the row settles on [target] by the short way (from the last page one step on to the first, never back across every page).
     */
    public fun nearest(shown: Float, target: Int, count: Int, wrap: Boolean): Float {
        if (!wrap || count <= 1) return shown
        var s = shown
        while (s - target > count / 2f) s -= count
        while (target - s > count / 2f) s += count
        return s
    }

    /** #2050 a swipe UP on the bar further than this share of its height, or flung up, expands it to every page. */
    public const val EXPAND_FRACTION: Float = 0.35f

    /**
     * #2050 whether a released vertical drag of [dragPx] (negative = up) at [velocityPx] on a bar [heightPx] tall changes the expanded
     * state [expanded]: a collapsed bar expands on a swipe up, an expanded one collapses on a swipe down; anything short stays.
     */
    public fun expandSettle(expanded: Boolean, dragPx: Float, velocityPx: Float, heightPx: Float, flingPx: Float): Boolean = when {
        !expanded && (dragPx <= -heightPx * EXPAND_FRACTION || velocityPx <= -flingPx) -> true
        expanded && (dragPx >= heightPx * EXPAND_FRACTION || velocityPx >= flingPx) -> false
        else -> expanded
    }

    /**
     * Where the row is drawn while the finger drags [dragPx] from page [current]: with the finger, except past the first or the
     * last page, where it follows at 1/[RUBBER_BAND] of the travel; never more than one page width either way.
     */
    public fun dragOffset(current: Int, dragPx: Float, widthPx: Float, count: Int, wrap: Boolean = false): Float {
        // #2050 a wrapping bar has no end: the row follows the finger one to one everywhere
        val pastEnd = !wrap && ((current <= 0 && dragPx > 0f) || (current >= count - 1 && dragPx < 0f))
        val d = if (pastEnd) dragPx / RUBBER_BAND else dragPx
        return if (widthPx > 0f) d.coerceIn(-widthPx, widthPx) else d
    }

    /**
     * The page a bar opens on: the one remembered for this split ([remembered], when it is still a page), else the page of the
     * [selectedId], else the first.
     */
    public fun initial(pages: List<List<String>>, remembered: Int?, selectedId: String?): Int = when {
        remembered != null && remembered in pages.indices -> remembered
        pageOf(pages, selectedId) >= 0 -> pageOf(pages, selectedId)
        else -> 0
    }

    /** The key a remembered page is stored under: the split itself, so a re-declared split never reuses a stale index. */
    public fun key(pages: List<List<String>>): String = pages.joinToString("|") { it.joinToString(",") }
}
