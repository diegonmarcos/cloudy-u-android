package com.diegonmarcos.cloudnav.places

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudnav.NavChip
import com.diegonmarcos.cloudnav.PlaceCategory
import com.diegonmarcos.cloudnav.PoiField
import com.diegonmarcos.cloudnav.SearchScope
import com.diegonmarcos.cloudnav.maps.SearchHit
import com.diegonmarcos.superapp.uikit.KitSearchBar
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What the Places page asks of the providers: a focused forward search and the places of a category inside a box. */
interface PlaceFinder {
    suspend fun search(query: String, lat: Double, lon: Double, radiusKm: Double): List<SearchHit>

    /** [bounds] is south, west, north, east. */
    suspend fun poi(tagQuery: String, bounds: DoubleArray): List<SearchHit>
}

/** The two pin colours: a text search and a category. */
enum class PinKind { RESULT, PLACE }

/** What the Places page asks of the map under it; a point is (lat, lon). A tapped pin's id is its index in the pins. */
interface PlaceMap {
    fun myLatLon(): Pair<Double, Double>?
    fun centerTarget(): Pair<Double, Double>?
    fun visibleBounds(): DoubleArray?
    fun show(hits: List<SearchHit>, kind: PinKind)
    fun recenter(lat: Double, lon: Double, zoom: Double)
}

/** What a tap on the detail card opens: an intent in the APK, a link in the browser. */
enum class PlaceAction { URL, PHONE, EMAIL, MAPS }

fun interface PlaceActions {
    /** [label] names the pin for [PlaceAction.MAPS], whose [value] is `lat,lon`. */
    fun open(action: PlaceAction, value: String, label: String)
}

enum class PlacesSheet { HIDDEN, COLLAPSED, EXPANDED }

/**
 * The Places page's state and rules: free text or a category drops pins and peeks the results list; a row or a pin opens
 * the detail card. The search is bounded by the chosen radius scope around the user, else the map centre.
 */
class PlacesModel(
    val scopes: List<SearchScope>,
    val categories: List<PlaceCategory>,
    val detailFields: List<PoiField>,
    defaultScopeId: String,
    private val finder: PlaceFinder,
    private val scope: CoroutineScope,
    private val notice: (String) -> Unit,
) {
    var map: PlaceMap? = null
    var scopeId by mutableStateOf(defaultScopeId)
        private set
    private var radiusKm = scopes.firstOrNull { it.id == defaultScopeId }?.radiusKm ?: 0.0
    var scopesShown by mutableStateOf(false)
    var query by mutableStateOf("")
    var hits by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    var label by mutableStateOf("")
        private set
    var sheet by mutableStateOf(PlacesSheet.HIDDEN)
    var detail by mutableStateOf<SearchHit?>(null)

    fun choose(s: SearchScope) {
        scopeId = s.id
        radiusKm = s.radiusKm
    }

    fun search(q: String = query) {
        if (q.isBlank()) return
        val focus = map?.myLatLon() ?: map?.centerTarget()
        val radius = radiusKm
        scope.launch {
            val found = finder.search(q, focus?.first ?: 0.0, focus?.second ?: 0.0, radius)
            if (found.isEmpty()) notice("No match for \"$q\"") else show(found, "\"$q\"", PinKind.RESULT)
        }
    }

    fun searchCategory(cat: PlaceCategory) {
        val bounds = map?.visibleBounds()
        if (bounds == null) {
            notice("Map still loading…")
            return
        }
        notice("Searching ${cat.label}…")
        scope.launch {
            val found = finder.poi(cat.query, bounds)
            if (found.isEmpty()) notice("No ${cat.label} in view — zoom/pan and retry") else show(found, cat.label, PinKind.PLACE)
        }
    }

    private fun show(found: List<SearchHit>, title: String, kind: PinKind) {
        hits = found
        label = title
        map?.show(found, kind)
        sheet = PlacesSheet.COLLAPSED
    }

    fun toggleSheet() {
        sheet = if (sheet == PlacesSheet.EXPANDED) PlacesSheet.COLLAPSED else PlacesSheet.EXPANDED
    }

    fun closeSheet() {
        sheet = PlacesSheet.HIDDEN
    }

    /** A row of the results list: the map goes there and the card opens. */
    fun pick(hit: SearchHit) {
        map?.recenter(hit.lat, hit.lon, 16.0)
        detail = hit
    }

    fun pinClicked(id: String) {
        hits.getOrNull(id.toIntOrNull() ?: -1)?.let { detail = it }
    }
}

object PlacesTags {
    const val SHEET = "places:results"
    const val SHEET_TOGGLE = "places:results:toggle"
    const val SHEET_CLOSE = "places:results:close"
    fun row(i: Int) = "places:results:row:$i"
}

@Composable
fun PlacesPage(model: PlacesModel, actions: PlaceActions, mapSlot: @Composable () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    Box(Modifier.fillMaxSize()) {
        mapSlot()

        // Top overlay: simple search + radius-scope islands + category islands.
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // The radius scope (City / Country / World) shows once the search bar is focused.
            Box(Modifier.onFocusChanged { if (it.hasFocus) model.scopesShown = true }) {
                KitSearchBar(model.query, { model.query = it }, { model.search(); keyboard?.hide() },
                    placeholder = "Search places, addresses, cities…")
            }
            if (model.scopesShown) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                model.scopes.forEach { sc ->
                    NavChip(if (sc.emoji.isBlank()) sc.label else "${sc.emoji} ${sc.label}", sc.id == model.scopeId,
                        { model.choose(sc) }, tag = "scope:${sc.id}")
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                model.categories.forEach { cat ->
                    NavChip(if (cat.emoji.isBlank()) cat.label else "${cat.emoji} ${cat.label}", false,
                        { model.searchCategory(cat) }, tag = "cat:${cat.id}")
                }
            }
        }

        if (model.sheet != PlacesSheet.HIDDEN) ResultsSheet(Modifier.align(Alignment.BottomCenter), model)
    }

    model.detail?.let { hit ->
        val here = model.map?.myLatLon()
        PlaceDetailSheet(hit, here?.first ?: Double.NaN, here?.second ?: Double.NaN, model.detailFields, actions) { model.detail = null }
    }
}

/** The results list over the map: a handle and title that fold the list open, and one row per hit. */
@Composable
private fun ResultsSheet(modifier: Modifier, model: PlacesModel) {
    val p = LocalKitPalette.current
    Column(modifier.fillMaxWidth().testTag(PlacesTags.SHEET).clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
        .background(p.surface).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Box(Modifier.align(Alignment.CenterHorizontally).width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.hairline))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${model.hits.size} · ${model.label}",
                Modifier.weight(1f).testTag(PlacesTags.SHEET_TOGGLE).clickable { model.toggleSheet() }.padding(vertical = 8.dp),
                color = p.textPrimary, style = MaterialTheme.typography.titleMedium)
            Text("✕", Modifier.testTag(PlacesTags.SHEET_CLOSE).clickable { model.closeSheet() }.padding(8.dp), color = p.textSecondary,
                style = MaterialTheme.typography.titleMedium)
        }
        if (model.sheet == PlacesSheet.EXPANDED) LazyColumn(Modifier.heightIn(max = 320.dp)) {
            itemsIndexed(model.hits) { i, hit ->
                Column(Modifier.fillMaxWidth().testTag(PlacesTags.row(i)).clickable { model.pick(hit) }.padding(vertical = 10.dp)) {
                    Text(hit.title, color = p.textPrimary, style = MaterialTheme.typography.bodyLarge)
                    hit.subtitle?.takeIf { it.isNotBlank() }?.let { Text(it, color = p.textSecondary, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
