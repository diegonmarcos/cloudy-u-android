package com.diegonmarcos.superapp.network.mesh

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.superapp.ui.StatusLight

/** #2014 Test tags of the probes report v2. */
internal object ProbeV2Tags {
    const val HEADER = "mesh:pv2:header"
    const val TALLY = "mesh:pv2:tally"
    const val CAUSES = "mesh:pv2:causes"
    const val DIFF = "mesh:pv2:diff"
    const val MATRIX = "mesh:pv2:matrix"
    const val DEVICE_DNS = "mesh:pv2:matrix:device-dns"
    const val POSTURE = "mesh:pv2:matrix:posture"
    const val LEGACY = "mesh:pv2:legacy-note"
    /** #2014 follow-up: the block of rows declared and not tested. */
    const val UNTESTED = "mesh:pv2:untested"
    fun untested(id: String) = "mesh:pv2:untested:$id"
    fun fact(k: String) = "mesh:pv2:fact:$k"
    fun verdict(mesh: String) = "mesh:pv2:verdict:$mesh"
    fun cause(id: String) = "mesh:pv2:cause:$id"
    fun cell(layer: String, tier: String) = "mesh:pv2:cell:$layer:$tier"
    fun item(id: String) = "mesh:pv2:item:$id"
    fun word(id: String) = "mesh:pv2:word:$id"
}

/** The light of a state: ONLY a FAIL is the red one. A pass is on; a warning and every other state wear the neutral light and say their word. */
internal fun lightOf(s: ProbeV2.State): StatusLight.State = when (s) {
    ProbeV2.State.PASS -> StatusLight.State.ON
    ProbeV2.State.FAIL -> StatusLight.State.OFF
    ProbeV2.State.WARN -> StatusLight.State.UNVERIFIABLE
    else -> StatusLight.State.UNKNOWN
}

/**
 * #2014 The probes report in the tier x layer model, drawn above the A-F matrix it is computed from (which stays, as the legacy
 * view): the header facts with DNS configured against DNS in effect, the layered verdict of each mesh, the row tally, the
 * de-duplicated root causes each with its action, what moved since the last all-green run, the tier x layer matrix with device
 * DNS as its own row, then every row under its layer with its state word. Nothing here probes: Run all probes fills it.
 */
@Composable
internal fun MeshProbeV2Row(store: MeshStore, tag: String) {
    val items = store.probeItems()
    var open by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().testTag(tag)) {
        MHeader(declLabel("row", "probes_report", "Probes report (tier × layer)"))
        // header: the facts of this run
        Column(Modifier.testTag(ProbeV2Tags.HEADER)) {
            for ((k, v) in store.probeHeader()) KvRow(declLabel("pv2fact", k.lowercase().replace(' ', '_').replace('-', '_'), k), v, tag = ProbeV2Tags.fact(k))
        }
        for ((mesh, v) in store.probeVerdicts(items)) Row(Modifier.testTag(ProbeV2Tags.verdict(mesh)).padding(vertical = MeshDensity.dp(MeshDensity.S2)),
            horizontalArrangement = Arrangement.spacedBy(MeshDensity.dp(MeshDensity.S6)), verticalAlignment = Alignment.CenterVertically) {
            Light(when { v == ProbeV2.Verdict.NOT_PROBED -> StatusLight.State.UNKNOWN; v == ProbeV2.Verdict.UP -> StatusLight.State.ON; v.up -> StatusLight.State.UNVERIFIABLE; else -> StatusLight.State.OFF }, v.text)
            MText("$mesh · ${v.text}", size = MeshDensity.T_META, bold = true)
        }
        if (items.isEmpty()) {
            Reason(declLabel("row", "probes_report_empty", "Not run yet: Run all probes below fills this report. The A-F list under it is the same probes in their previous grouping."), Modifier.testTag(ProbeV2Tags.TALLY))
            return@Column
        }
        MText(ProbeV2.tally(items), Modifier.testTag(ProbeV2Tags.TALLY), size = MeshDensity.T_META, mono = true)
        // root causes, de-duplicated, each with what to do
        val causes = ProbeV2.causes(items)
        MText(ProbeV2.causesLine(causes), Modifier.padding(top = MeshDensity.dp(MeshDensity.S4)).testTag(ProbeV2Tags.CAUSES), size = MeshDensity.T_META, bold = true)
        for (c in causes) Column(Modifier.testTag(ProbeV2Tags.cause(c.id)).padding(start = MeshDensity.dp(MeshDensity.S8))) {
            MText("${c.id} · ${c.rows}", size = MeshDensity.T_MICRO, mono = true)
            Reason(declLabel("cause", c.id.lowercase(), "Open the failing row ${c.of.first()} below: its detail says what broke."))
        }
        // what moved since the last run with no red row
        val d = store.probeDiff()
        MText(when {
            d == null -> declLabel("row", "probes_report_no_baseline", "Since last OK: no all-green run recorded yet")
            d.second.isEmpty() -> declLabel("row", "probes_report_same", "Since last OK: nothing moved") + " (${MeshFormat.clock(d.first)})"
            else -> declLabel("row", "probes_report_moved", "Since last OK") + " (${MeshFormat.clock(d.first)}): " + d.second.joinToString("; ")
        }, Modifier.padding(vertical = MeshDensity.dp(MeshDensity.S4)).testTag(ProbeV2Tags.DIFF), size = MeshDensity.T_MICRO, mono = true)
        // the matrix: tiers as columns, layers as rows; device DNS and posture are tier independent
        Column(Modifier.testTag(ProbeV2Tags.MATRIX)) {
            Row { MText("", Modifier.width(MeshDensity.dp(MeshDensity.COLUMN)), size = MeshDensity.T_MICRO)
                for (t in ProbeV2.TIERS) MText(declLabel("tier", t.lowercase(), t), Modifier.weight(1f), size = MeshDensity.T_MICRO, bold = true, mono = true) }
            for (r in ProbeV2.matrix(items)) Row(verticalAlignment = Alignment.CenterVertically) {
                MText(declLabel("layer", r.layer.lowercase(), r.layer), Modifier.width(MeshDensity.dp(MeshDensity.COLUMN)), size = MeshDensity.T_MICRO, bold = true, maxLines = 1)
                for (t in ProbeV2.TIERS) {
                    val st = r.cells[t]
                    Row(Modifier.weight(1f).testTag(ProbeV2Tags.cell(r.layer, t)), horizontalArrangement = Arrangement.spacedBy(MeshDensity.dp(MeshDensity.S2)), verticalAlignment = Alignment.CenterVertically) {
                        if (st != null) Light(lightOf(st), ProbeV2.word(st))
                        MText(st?.let { ProbeV2.word(it) } ?: "-", size = MeshDensity.T_MICRO, mono = true, muted = st == null, maxLines = 1)
                    }
                }
            }
            for ((label, st, t) in listOf(Triple(declLabel("layer", "device_dns", "Device DNS"), ProbeV2.deviceDns(items), ProbeV2Tags.DEVICE_DNS),
                Triple(declLabel("layer", "posture", "Posture"), ProbeV2.posture(items), ProbeV2Tags.POSTURE))) Row(Modifier.testTag(t), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MeshDensity.dp(MeshDensity.S2))) {
                MText(label, Modifier.width(MeshDensity.dp(MeshDensity.COLUMN)), size = MeshDensity.T_MICRO, bold = true, maxLines = 1)
                if (st != null) Light(lightOf(st), ProbeV2.word(st))
                MText(st?.let { ProbeV2.word(it) } ?: "-", size = MeshDensity.T_MICRO, mono = true, muted = st == null)
            }
        }
        // every row, under its layer; the state word, the dotted id, the tier
        for (layer in ProbeV2.LAYERS) {
            val li = items.filter { it.layer == layer }
            if (li.isEmpty()) continue
            MText(declLabel("layer", layer.lowercase(), layer) + " · " + ProbeV2.tally(li), Modifier.padding(top = MeshDensity.dp(MeshDensity.S4)), size = MeshDensity.T_META, bold = true)
            for (i in li) Row(Modifier.fillMaxWidth().testTag(ProbeV2Tags.item(i.id)).clickable { open = if (open == i.id) null else i.id }.padding(vertical = MeshDensity.dp(MeshDensity.S2)),
                horizontalArrangement = Arrangement.spacedBy(MeshDensity.dp(MeshDensity.S6)), verticalAlignment = Alignment.Top) {
                Light(lightOf(i.state), i.word)
                Column(Modifier.weight(1f)) {
                    MText(i.word + " · " + i.label, Modifier.testTag(ProbeV2Tags.word(i.id)), size = MeshDensity.T_META, bold = true)
                    MText(i.id + (if (i.tier.isNotBlank()) " · ${i.tier}" else "") + (if (i.legacy.isNotBlank()) " · ${i.legacy}" else ""), size = MeshDensity.T_MICRO, mono = true, muted = true)
                    if (i.detail.isNotBlank() && (i.state != ProbeV2.State.PASS || open == i.id)) MText(i.detail, size = MeshDensity.T_MICRO, mono = true, maxLines = if (open == i.id) Int.MAX_VALUE else 3)
                }
            }
        }
        // #2014 follow-up: the rows declared and not measured, each with its reason; they are in no tally, no cell and no verdict
        val untested = store.proberUntested
        if (untested.isNotEmpty()) Column(Modifier.fillMaxWidth().testTag(ProbeV2Tags.UNTESTED)) {
            MText(declLabel("row", "probes_report_untested", "Declared, not tested") + " · ${untested.size}", Modifier.padding(top = MeshDensity.dp(MeshDensity.S4)), size = MeshDensity.T_META, bold = true)
            for (u in untested) Row(Modifier.fillMaxWidth().testTag(ProbeV2Tags.untested(u.id)).padding(vertical = MeshDensity.dp(MeshDensity.S2)),
                horizontalArrangement = Arrangement.spacedBy(MeshDensity.dp(MeshDensity.S6)), verticalAlignment = Alignment.Top) {
                Light(StatusLight.State.UNKNOWN, ProbeV2x.UNTESTED)
                Column(Modifier.weight(1f)) {
                    MText(ProbeV2x.UNTESTED + " · " + u.label, size = MeshDensity.T_META, bold = true)
                    MText(u.id + (if (u.tier.isNotBlank()) " · ${u.tier}" else "") + " · " + u.layer, size = MeshDensity.T_MICRO, mono = true, muted = true)
                    MText(u.reason, size = MeshDensity.T_MICRO, mono = true)
                }
            }
        }
        Reason(declLabel("row", "probes_report_legacy", "The A-F list below is the legacy view of these same probes: every row above that came from it names it."), Modifier.testTag(ProbeV2Tags.LEGACY))
    }
}
