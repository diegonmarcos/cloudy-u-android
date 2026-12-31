package com.diegonmarcos.cloudme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudme.health.Pill
import com.diegonmarcos.fleet.platform.FleetBig
import com.diegonmarcos.fleet.platform.fleetString
import kotlinx.serialization.json.JsonObject

object LedgerTags {
    fun add(collection: String) = "me:ledger:add:$collection"
    fun save(collection: String) = "me:ledger:save:$collection"
    fun field(collection: String, id: String) = "me:ledger:field:$collection:$id"
    fun row(collection: String, id: String) = "me:ledger:row:$collection:$id"
    fun remove(collection: String, id: String) = "me:ledger:remove:$collection:$id"
    fun edit(collection: String, id: String) = "me:ledger:edit:$collection:$id"
    fun move(collection: String, id: String) = "me:ledger:move:$collection:$id"
    fun accept(collection: String, n: Int) = "me:ledger:accept:$collection:$n"
    fun builtin(collection: String, n: Int) = "me:ledger:builtin:$collection:$n"
    fun empty(collection: String) = "me:ledger:empty:$collection"
    const val SUMMARY = "me:ledger:summary"
}

/** What the ledger page asks of its host besides the stores: today's date, the inventory pages' ledgers and the photos. */
internal class LedgerPageHost(
    val ledgers: LedgerHost,
    val today: () -> String,
    /** The declared ledgers of every inventory page (the 3D views show all items); empty for any other store. */
    val inventory: List<LedgerDef>,
    val photos: LedgerPhotos,
)

/**
 * The `ledger` block of a page stack (Buro and LLC): `{"kind":"ledger","store":"buro_user","currency":"EUR",
 * "reports":["budget_vs_actual"],"ledgers":[{collection,title,empty,fields:[{id,label,type,options,required}]}]}`.
 * Reports first (derived, read-only), then each collection as its records plus an add form. It is a plain Column
 * so it lives inside the page's ONE scroller and never nests another. Records are typed in by the owner; there are
 * no seeded rows, and an empty collection says what it is for.
 */
@Composable
internal fun LedgerView(o: JsonObject, host: LedgerPageHost) = CompositionLocalProvider(LocalLedgerPhotos provides host.photos) {
    val store = o.str("store")
    val currency = o.str("currency").ifBlank { "EUR" }
    val defs = remember(o) { o.objs("ledgers").map { LedgerDef.parse(it) } }
    val reports = remember(o) { o.list("reports").map { it.text } }
    // #1367 a declared `seed` lands in the store once, on the first load that meets its collection (LedgerSeed).
    var data by remember(store, defs) {
        mutableStateOf(host.ledgers.load(store).let { d -> LedgerSeed.applied(d, defs).also { if (it !== d) host.ledgers.save(store, it) } })
    }
    val today = remember { host.today() }
    fun commit(d: LedgerData) { data = d; host.ledgers.save(store, d) }

    // #1861 Inventory: every collection of the store is seeded once, so the Storage and Apartment views see all items.
    val invDefs = host.inventory
    LaunchedEffect(store, invDefs) { if (invDefs.isNotEmpty()) LedgerSeed.applied(data, invDefs).let { if (it !== data) commit(it) } }

    o.str("title").takeIf { it.isNotBlank() }?.let { LCard { LHead(it) } }
    (o["summary"] as? JsonObject)?.let { s ->
        SummaryCard(LedgerReports.summary(defs.flatMap { data.rows(it.collection) }, s.str("value"), s.str("monthly")),
            currency, s.str("note"))
    }
    (o["geo"] as? JsonObject)?.let { g -> GeoCard(GeoStats.compute(g, defs, data)) }
    for (r in reports) LedgerReports.build(r, data, today, currency)?.let { ReportCard(it) }
    for (def in defs) CollectionCard(def, data.rows(def.collection), currency,
        onAdd = { values -> commit(data.added(def.collection, values)) },
        onRemove = { id -> commit(data.removed(def.collection, id)) },
        onEdit = { id, values -> commit(data.replaced(def.collection, id, values)) },
        onMove = if (def.moveTo.isBlank()) null else { id -> commit(data.moved(def.collection, id, def.moveTo, def.moveStamp, today)) })
    if (invDefs.isNotEmpty()) InventoryViews(invDefs, data, currency) { c, id, values -> commit(data.replaced(c, id, values)) }
}

/** Achieves > Geo: the counts, the share of the world, first and last visit, then every place by continent and country. */
@Composable
private fun GeoCard(g: GeoSummary) {
    LCard {
        LHead("🌍 Geo stats")
        LRow("Cities", g.cities.toString())
        LRow("Countries", g.countries.toString())
        LRow("Continents", "${g.continents} of ${g.worldContinents}")
        LRow("% of world", "${g.pctWorld} of ${g.worldCountries} countries")
        g.first?.let { LRow("First visit", it) }
        g.last?.let { LRow("Last visit", it) }
        LRow("Wishlist", g.wishlist.toString())
        g.declared?.let { LText(it) }
        g.byContinent.forEach { (continent, countries) ->
            Text("$continent · ${countries.size} countries", color = MeColors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp))
            countries.forEach { (country, cities) -> LRow(country, cities.joinToString(", ")) }
        }
    }
}

/** #1367 Inventory header: items, total value, monthly recurring (and the year it makes). */
@Composable
private fun SummaryCard(s: LedgerSummary, currency: String, note: String) {
    LCard(Modifier.testTag(LedgerTags.SUMMARY)) {
        LHead("Summary")
        LRow("Items", s.count.toString())
        LRow("Value", LedgerModel.fmt(s.value, currency))
        LRow("Monthly recurring", LedgerModel.fmt(s.monthly, currency))
        LRow("Per year", LedgerModel.fmt(s.monthly * FleetBig.of(12L), currency))
        if (note.isNotBlank()) LText(note)
    }
}

@Composable
private fun ReportCard(t: ReportTable) {
    LCard {
        LHead(t.title)
        LText(t.note)
        if (t.rows.isEmpty()) LText("Nothing to report until records are added below.")
        // One card per row (label on top, one line per figure): a table of six columns does not fit a phone.
        t.rows.forEach { r -> ReportRow(t.columns, r) }
        t.total?.let { ReportRow(t.columns, it, bold = true) }
    }
}

@Composable
private fun ReportRow(columns: List<String>, cells: List<String>, bold: Boolean = false) {
    Text(cells.first(), color = MeColors.text, fontSize = 14.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.padding(top = 10.dp))
    for (i in 1 until columns.size) if (cells.getOrElse(i) { "" }.isNotBlank()) LRow(columns[i], cells[i])
}

@Composable
private fun CollectionCard(def: LedgerDef, rows: List<Rec>, currency: String, onAdd: (Rec) -> Unit, onRemove: (String) -> Unit,
                           onEdit: (String, Rec) -> Unit, onMove: ((String) -> Unit)?) {
    var adding by remember(def.collection) { mutableStateOf(false) }
    var editing by remember(def.collection) { mutableStateOf<String?>(null) }
    val first = def.fields.first().id
    LCard {
        LHead(def.title)
        def.builtin.forEachIndexed { n, r ->
            Column(Modifier.fillMaxWidth().padding(top = 10.dp).testTag(LedgerTags.builtin(def.collection, n))) { RecLines(def, r, currency) }
        }
        if (rows.isEmpty() && def.builtin.isEmpty()) LText(def.empty, modifier = Modifier.testTag(LedgerTags.empty(def.collection)))
        rows.forEach { r ->
            val id = r["id"].orEmpty()
            if (editing == id) {
                AddForm(def, r, onCancel = { editing = null }, onSave = { onEdit(id, it); editing = null })
                return@forEach
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp).testTag(LedgerTags.row(def.collection, id))) {
                if (def.fields.any { it.type == "image" }) ItemThumb(def.collection, r)
                Column(Modifier.weight(1f)) {
                    RecLines(def, r, currency)
                    if (LedgerSeed.isMock(r)) Text(fleetString("ledger_preloaded_badge"), color = MeColors.primary, fontSize = 11.sp, modifier = Modifier.testTag(LedgerSeed.tag(def.collection, id)))
                }
                onMove?.let { mv -> Text(def.moveLabel, color = MeColors.primary, fontSize = 12.sp, modifier = Modifier.clickable { mv(id) }.padding(8.dp).testTag(LedgerTags.move(def.collection, id))) }
                Text("Edit", color = MeColors.textDim, fontSize = 12.sp, modifier = Modifier.clickable { editing = id }.padding(8.dp).testTag(LedgerTags.edit(def.collection, id)))
                Text("Remove", color = MeColors.textDim, fontSize = 12.sp, modifier = Modifier.clickable { onRemove(id) }.padding(8.dp).testTag(LedgerTags.remove(def.collection, id)))
            }
        }
        val open = def.suggestions.withIndex().filter { (_, sg) -> rows.none { it[first] == sg[first] } }
        if (open.isNotEmpty()) LText("Suggestions")
        open.forEach { (n, sg) ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Column(Modifier.weight(1f)) { RecLines(def, sg, currency) }
                Text("Accept", color = MeColors.primary, fontSize = 12.sp, modifier = Modifier.clickable { onAdd(sg) }.padding(8.dp).testTag(LedgerTags.accept(def.collection, n)))
            }
        }
        if (!adding) {
            Pill("Add", true, MeColors.primary) { adding = true }
        } else {
            AddForm(def, emptyMap(), onCancel = { adding = false }, onSave = { onAdd(it); adding = false })
        }
    }
}

@Composable
internal fun RecLines(def: LedgerDef, r: Rec, currency: String) {
    Text(r[def.fields.first().id].orEmpty(), color = MeColors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    def.fields.drop(1).filter { it.type != "image" }.forEach { f ->
        r[f.id]?.let { v -> Text("${f.label}: ${if (f.type == "money") LedgerModel.fmt(LedgerModel.money(v) ?: FleetBig.of(0L), currency) else v}", color = MeColors.textDim, fontSize = 12.sp) }
    }
}

/** The add and edit form is commonMain (LedgerForm.kt); a photo field is this phone's camera and files. */
@Composable
internal fun AddForm(def: LedgerDef, initial: Rec, onCancel: () -> Unit, onSave: (Rec) -> Unit) =
    LedgerForm(def, initial, onCancel, onSave) { f, values, set ->
        PhotoField(f.label, values[f.id].orEmpty(), initial["category"].orEmpty().ifBlank { values["category"].orEmpty() }, def.collection, set)
    }
