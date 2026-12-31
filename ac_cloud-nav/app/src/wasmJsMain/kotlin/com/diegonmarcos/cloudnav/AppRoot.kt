@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudnav

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudnav.configs.NavConfigsScreen
import com.diegonmarcos.cloudnav.configs.NeedsPhonePage
import com.diegonmarcos.cloudnav.maps.ApisActions
import com.diegonmarcos.cloudnav.maps.ApisPage
import com.diegonmarcos.cloudnav.maps.BasemapChoices
import com.diegonmarcos.cloudnav.maps.BasemapPick
import com.diegonmarcos.cloudnav.maps.BrowserMap
import com.diegonmarcos.cloudnav.maps.BrowserPlaceHttp
import com.diegonmarcos.cloudnav.maps.BrowserStore
import com.diegonmarcos.cloudnav.maps.PlaceGateway
import com.diegonmarcos.cloudnav.maps.PlaceRequests
import com.diegonmarcos.cloudnav.maps.ProviderChoice
import com.diegonmarcos.cloudnav.maps.RouteEngine
import com.diegonmarcos.cloudnav.maps.RouteMode
import com.diegonmarcos.cloudnav.maps.SearchHit
import com.diegonmarcos.cloudnav.maps.WebStyles
import com.diegonmarcos.cloudnav.maps.browserSearchCache
import com.diegonmarcos.cloudnav.places.PlaceAction
import com.diegonmarcos.cloudnav.places.PlaceActions
import com.diegonmarcos.cloudnav.places.PlaceFinder
import com.diegonmarcos.cloudnav.places.PlacesModel
import com.diegonmarcos.cloudnav.places.PlacesPage
import com.diegonmarcos.cloudnav.routes.BrowserNavSensors
import com.diegonmarcos.cloudnav.routes.NavLines
import com.diegonmarcos.cloudnav.routes.NavPlatform
import com.diegonmarcos.cloudnav.routes.NavigationModel
import com.diegonmarcos.cloudnav.routes.NavigationPage
import com.diegonmarcos.cloudnav.routes.RoutePlaces
import com.diegonmarcos.cloudnav.routes.RoutesModel
import com.diegonmarcos.cloudnav.routes.RoutesPage
import com.diegonmarcos.cloudnav.tracker.TrackerInk
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.TopBarDrawer
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import com.diegonmarcos.superapp.fleetconfigs.isFleetConfigsPage
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlin.math.log2
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@JsFun(
    """(m) => { const d = new Date(Date.now() + m * 60000);
      return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0'); }""",
)
private external fun jsClock(minutes: Double): String

/** One fix for the map; a refusal or no fix is told to [onFail]. */
@JsFun(
    """(onFix, onFail) => {
      if (!navigator.geolocation) { onFail('This browser has no location service'); return; }
      navigator.geolocation.getCurrentPosition(p => onFix(p.coords.latitude, p.coords.longitude),
        e => onFail('Location unavailable: ' + e.message), { enableHighAccuracy: true, timeout: 15000 });
    }""",
)
private external fun jsLocate(onFix: (Double, Double) -> Unit, onFail: (String) -> Unit)

private const val SECTION_CONFIGS = "configs"
private const val SECTION_TRACKER = "tracker"
private const val PINNED = "basemap_pinned"
private const val FAMILY = "basemap_family"

/** The page's state: the declarations of build.json::ui, the providers over them, and one model and map per map page. */
private class NavWeb(platform: AppPlatform, scope: CoroutineScope) {
    private val docs = platform.docs
    private fun doc(name: String): String = docs.require("ui.$name")

    val actions = platform.actions
    val decl = NavDecl.parse(doc("sections"), doc("bottom_nav"), doc("default_section"))

    var message by mutableStateOf("")
        private set
    var messages by mutableIntStateOf(0)
        private set
    private val notice: (String) -> Unit = { message = it; messages++ }
    fun clearMessage() { message = "" }

    private val store = BrowserStore("cloud-nav")
    val styles = WebStyles(doc("map_styles"))
    val basemaps = BasemapChoices.parse(doc("map_styles"))
    val providers = PlaceRequests.providers(doc("maps_providers"))
    private val declared = (Json.parseToJsonElement(doc("maps_active")) as JsonObject).mapValues { it.value.jsonPrimitive.content }
    val choice = ProviderChoice(store, declared)
    fun key(provider: String): String = store.get("key_$provider").orEmpty()
    fun setKey(provider: String, value: String) { store.put("key_$provider", value); settings++ }

    /** Bumped on a stored choice, so the APIs page reads again. */
    var settings by mutableIntStateOf(0)

    val pinned: String? get() = store.get(PINNED)?.takeIf { it in styles.order }
    val preferVector: Boolean get() = store.get(FAMILY)?.let { it == "vector" } ?: styles.defaultFamilyVector
    fun auto(vector: Boolean) { store.put(PINNED, ""); store.put(FAMILY, if (vector) "vector" else "raster"); settings++ }
    fun pin(style: String) { store.put(PINNED, style); settings++ }
    fun styleFor(screen: String): String = styles.resolve(screen, pinned, preferVector)

    private val routing = Json.parseToJsonElement(doc("routing")).jsonObject
    private val routingEndpoint = (routing["providers"] as JsonArray).map { it.jsonObject }
        .first { it.getValue("id").jsonPrimitive.content == routing.getValue("active").jsonPrimitive.content }
        .getValue("endpoint").jsonPrimitive.content
    private val cacheDays = Json.parseToJsonElement(doc("search_cache")).jsonObject.getValue("ttl_days").jsonPrimitive.content.toLong()

    private val gateway = PlaceGateway(providers, choice, ::key, BrowserPlaceHttp(), browserSearchCache(), cacheDays * 86_400_000L, routingEndpoint)

    private val searchChoices = doc("search_choices").toInt()
    private val modes: List<RouteMode> = RouteEngine.modes(doc("travel_modes"))
    private val cockpitModes = NavDeclarations.cockpitModes(doc("cockpit_modes"))

    val placesMap by lazy { BrowserMap(styles, "satellite") }
    val routesMap by lazy { BrowserMap(styles, "light") }
    val navMap by lazy { BrowserMap(styles, cockpitModes.first().style) }

    val places by lazy {
        val finder = object : PlaceFinder {
            override suspend fun search(query: String, lat: Double, lon: Double, radiusKm: Double): List<SearchHit> =
                gateway.search(query, lat, lon, radiusKm = radiusKm)
            override suspend fun poi(tagQuery: String, bounds: DoubleArray): List<SearchHit> =
                gateway.poi(tagQuery, bounds[0], bounds[1], bounds[2], bounds[3])
        }
        PlacesModel(
            NavDeclarations.searchScopes(doc("search_scopes")), NavDeclarations.placeCategories(doc("places_categories")),
            NavDeclarations.poiDetailFields(doc("poi_detail_fields")), doc("default_search_scope"), finder, scope, notice,
        ).also { model ->
            model.map = placesMap
            placesMap.onPinClick = { model.pinClicked(it) }
        }
    }

    val routes by lazy {
        val over = object : RoutePlaces {
            override suspend fun search(query: String, lat: Double, lon: Double) = gateway.search(query, lat, lon)
            override suspend fun reverse(lat: Double, lon: Double) = gateway.reverse(lat, lon)
            override suspend fun route(mode: RouteMode, stops: List<DoubleArray>) = gateway.route(mode, stops)
        }
        RoutesModel(modes, doc("default_travel_mode"), searchChoices, over, scope, notice).also { it.map = routesMap }
    }

    val navigation by lazy {
        val phone = object : NavPlatform {
            override suspend fun search(query: String, lat: Double, lon: Double) = gateway.search(query, lat, lon)
            override fun arrival(minutes: Double): String = jsClock(minutes)
            override fun savedMode(): String? = store.get("cockpit_mode")
            override fun saveMode(id: String) = store.put("cockpit_mode", id)
            // a browser has no background card to publish to
            override fun publish(lines: NavLines) = Unit
        }
        NavigationModel(cockpitModes, doc("default_cockpit_mode"), searchChoices, phone, scope, notice).also { it.map = navMap }
    }

    val sensors by lazy { BrowserNavSensors(navigation, notice) { lat, lon, bearing -> navMap.located(lat, lon, bearing) } }

    fun locate(map: BrowserMap, then: () -> Unit = {}) = jsLocate({ lat, lon -> map.located(lat, lon, null); map.recenter(lat, lon, 15.0); then() }, notice)

    /** The section and page an address names; `tracker` alone is the section's own overview, its settings page is `configs/tracker`. */
    fun route(address: String?): Pair<String, String?> {
        val fallback = decl.default()?.id ?: decl.sections.first().id
        val asked = address?.takeIf { it.isNotEmpty() } ?: return fallback to null
        val first = asked.substringBefore('/')
        val rest = asked.substringAfter('/', "")
        if (decl.section(first) != null) return first to rest.ifEmpty { if (first == SECTION_TRACKER) "" else null }
        val owner = decl.sections.firstOrNull { s -> s.pages.any { it.id == first } }
        return if (owner != null) owner.id to first else fallback to null
    }
}

/** The page's root: the shared pages of the phone's tabs, over the browser's map, location and storage. */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    CompositionLocalProvider(LocalAppPlatform provides platform) {
        CloudKitTheme(TrackerInk.palette()) {
            val scope = rememberCoroutineScope()
            val web = remember { NavWeb(platform, scope) }
            NavWebShell(web, start)
        }
    }
}

@Composable
private fun NavWebShell(web: NavWeb, start: String?) {
    var at by remember { mutableStateOf(web.route(start)) }
    val (tab, page) = at
    val section = web.decl.section(tab)
    fun open(id: String) { if (id != tab) at = id to null }
    Box(Modifier.fillMaxSize()) {
        NavBarTopFirstRowScaffold(
            title = section?.label ?: "Cloud Nav",
            hierarchy = section?.let { titleHierarchy(it, null) }.orEmpty(),
            sections = web.decl.sections,
            onNavigate = { open(it.sectionId) },
            onAccount = rememberAccountLauncher(),
            onConfigs = { open(SECTION_CONFIGS) },
            modifier = Modifier.fillMaxSize(),
        ) {
            TopBarDrawer { close ->
                web.decl.sections.forEach { sec ->
                    Text(sec.label, Modifier.fillMaxWidth().clickable { open(sec.id); close() }.padding(horizontal = 20.dp, vertical = 14.dp))
                }
            }
            NavBarBottomHost(web.decl.islandEntries(), tab, { open(it.id) }) {
                val pages = section?.pages.orEmpty()
                when (tab) {
                    "routes" -> RoutesWeb(web)
                    "navigation" -> NavigationWeb(web)
                    "places" -> PlacesWeb(web)
                    SECTION_CONFIGS -> ConfigsWeb(web, pages, page ?: pages.first().id) { at = tab to it }
                    else -> PhonePages(tab, section?.label.orEmpty(), pages, page ?: pages.firstOrNull()?.id.orEmpty()) { at = tab to it }
                }
            }
        }
        if (web.message.isNotEmpty()) {
            val p = LocalKitPalette.current
            Text(web.message, color = p.textPrimary, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp, start = 16.dp, end = 16.dp)
                    .background(p.surfaceSelected).padding(12.dp).testTag("web:notice"))
            LaunchedEffect(web.messages) { delay(3_500); web.clearMessage() }
        }
    }
}

@Composable
private fun RoutesWeb(web: NavWeb) {
    val model = web.routes
    RoutesPage(model) {
        MapSlot(web.routesMap, web.styleFor("light"), onLocate = { web.locate(web.routesMap) { model.recompute() } },
            onLongPress = model::addFromMap)
    }
    // as on the phone, the route starts from where the visitor is once that is known
    LaunchedEffect(Unit) { web.locate(web.routesMap) { model.recompute() } }
}

@Composable
private fun NavigationWeb(web: NavWeb) {
    val model = web.navigation
    NavigationPage(model) {
        MapSlot(web.navMap, web.styleFor(model.mode.style), onLocate = { web.locate(web.navMap) })
    }
    LaunchedEffect(model.mode) { web.navMap.applyMode(model.mode) }
    DisposableEffect(Unit) {
        web.sensors.start()
        onDispose { web.sensors.stop() }
    }
}

@Composable
private fun PlacesWeb(web: NavWeb) {
    val model = web.places
    val actions = remember {
        PlaceActions { action, value, _ ->
            val url = when (action) {
                PlaceAction.URL -> value
                PlaceAction.PHONE -> "tel:$value"
                PlaceAction.EMAIL -> "mailto:$value"
                PlaceAction.MAPS -> "https://www.openstreetmap.org/?mlat=${value.substringBefore(',')}&mlon=${value.substringAfter(',')}"
            }
            web.actions.openUrl(url)
        }
    }
    PlacesPage(model, actions) { MapSlot(web.placesMap, web.styleFor("satellite"), onLocate = { web.locate(web.placesMap) }) }
}

/** The hole the page's map is seen through, its gestures, and the two buttons the phone's map has that a browser can serve. */
@Composable
private fun MapSlot(map: BrowserMap, style: String, onLocate: () -> Unit, onLongPress: ((Double, Double) -> Unit)? = null) {
    val density = LocalDensity.current.density
    var chosen by remember(map, style) { mutableStateOf(style) }
    LaunchedEffect(map, chosen) { map.useStyle(chosen) }
    DisposableEffect(map) { onDispose { map.hide() } }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().testTag("web:map")
                .onGloballyPositioned {
                    val r = it.boundsInRoot()
                    map.place((r.left / density).toDouble(), (r.top / density).toDouble(), (r.width / density).toDouble(), (r.height / density).toDouble())
                }
                .drawBehind { drawRect(Color.Black, blendMode = BlendMode.Clear) }
                .pointerInput(map) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (pan != Offset.Zero) map.panBy((-pan.x / density).toDouble(), (-pan.y / density).toDouble())
                        if (zoom != 1f) map.zoomBy(log2(zoom).toDouble())
                    }
                }
                .pointerInput(map) {
                    detectTapGestures(
                        onTap = { map.tap((it.x / density).toDouble(), (it.y / density).toDouble()) },
                        onLongPress = { at ->
                            onLongPress?.let { take ->
                                val (lat, lon) = map.at((at.x / density).toDouble(), (at.y / density).toDouble())
                                take(lat, lon)
                            }
                        },
                    )
                }
                .pointerInput(map) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Scroll) map.zoomBy(-0.3 * sign(event.changes.first().scrollDelta.y))
                        }
                    }
                },
        )
        Column(Modifier.align(Alignment.CenterEnd).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Fab("◎", "maps:fab:locate", onLocate)
            Fab("▤", "maps:fab:style") { map.nextStyle(); chosen = map.key }
        }
        Text(map.attributionOf(chosen), color = Color(0xFF1F2937), fontSize = 9.sp,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp).background(Color(0xAAFFFFFF)).padding(horizontal = 4.dp))
    }
}

@Composable
private fun Fab(glyph: String, tag: String, onClick: () -> Unit) {
    val p = LocalKitPalette.current
    Box(Modifier.size(44.dp).clip(CircleShape).background(p.surfaceSelected).clickable(onClick = onClick).testTag(tag), Alignment.Center) {
        Text(glyph, color = p.textPrimary, fontSize = 20.sp)
    }
}

/** Explored and Tracker read what the phone recorded: their strips are the phone's, and each page says where its data is. */
@Composable
private fun PhonePages(section: String, label: String, pages: List<NavPage>, page: String, onPage: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        NavBarTopSecondRow(pages = pages, selectedId = page, onSelect = { onPage(it.id) }, underTopChrome = false)
        val shown = pages.firstOrNull { it.id == page }
        NeedsPhonePage(
            id = shown?.id ?: section,
            title = shown?.label?.let { "$label · $it" } ?: label,
            reads = when (section) {
                SECTION_TRACKER -> "It reads what the tracker engine and the step counter recorded on the phone."
                else -> "It reads the places and trips recorded and imported on the phone."
            },
        )
    }
}

@Composable
private fun ConfigsWeb(web: NavWeb, declared: List<NavPage>, selected: String, onSelect: (String) -> Unit) {
    val pages = remember(declared) { FleetConfigsExtensions.withTail(declared) }
    NavConfigsScreen(pages, selected, { onSelect(it.id) }) {
        val label = pages.firstOrNull { it.id == selected }?.label ?: selected
        when (selected) {
            "apis" -> ApisWeb(web)
            "tracker" -> NeedsPhonePage(selected, label, "It sets the tracking engine that runs on the phone.")
            "device" -> NeedsPhonePage(selected, label, "It reads this phone's battery, memory, network and permissions.")
            "layers" -> NeedsPhonePage(selected, label, "It sets the layers of the phone's map.")
            "cache" -> NeedsPhonePage(selected, label, "It measures and clears what the app keeps on the phone.")
            "update" -> NeedsPhonePage(selected, label, "It updates the installed app.")
            else -> if (isFleetConfigsPage(selected)) FleetConfigsPageBody(selected) else NeedsPhonePage(selected, label, "It reads the phone.")
        }
    }
}

@Composable
private fun ApisWeb(web: NavWeb) {
    web.settings   // read, so a stored choice draws the page again
    ApisPage(
        styles = web.basemaps,
        pick = BasemapPick(web.pinned, web.preferVector),
        providers = web.providers,
        active = listOf("search", "reverse", "poi").associateWith { web.choice.active(it) },
        keyOf = web::key,
        actions = ApisActions(
            onAuto = web::auto,
            onPin = web::pin,
            onProvider = { kind, id -> web.choice.choose(kind, id); web.settings++ },
            onKey = web::setKey,
        ),
    )
}
