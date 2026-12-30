package com.diegonmarcos.cloudsearch.ui

import android.util.Base64
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.diegonmarcos.cloudsearch.BuildConfig
import com.diegonmarcos.cloudsearch.data.Browser
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** #1472 build.json::sample_pages, baked as SAMPLE_PAGES_B64: the sample pages of Scrappers and 3D Models, page id -> blurb and dense rows. */
object SamplePages {
    private val pages: Map<String, SamplePagesDecl.Page> by lazy {
        val o = JSONObject(String(Base64.decode(BuildConfig.SAMPLE_PAGES_B64, Base64.DEFAULT), Charsets.UTF_8)).optJSONObject("pages") ?: JSONObject()
        o.keys().asSequence().associateWith { id ->
            val p = o.getJSONObject(id)
            val rows = p.optJSONArray("rows")
            SamplePagesDecl.Page(id, p.optString("blurb"), (0 until (rows?.length() ?: 0)).map { i ->
                rows!!.getJSONObject(i).let { SamplePagesDecl.Row(it.optString("title"), it.optString("meta"), it.optString("badge"), it.optString("url"), it.optString("probe"), it.optString("health")) }
            })
        }
    }

    fun page(id: String): SamplePagesDecl.Page? = pages[id]
}

/** A sample section (Scrappers, 3D Models): its pages on the second row over one dense list of declared sample rows. */
@Composable
fun SampleSection(state: SearchState, section: String) {
    val pages = NAV.section(section)?.pages.orEmpty()
    val selected = state.samplePage[section]?.takeIf { id -> pages.any { it.id == id } } ?: pages.firstOrNull()?.id ?: return
    val body: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().testTag(SampleTags.page(selected))) { SampleList(state, SamplePages.page(selected)) }
    }
    val decl = NAV.section(section) ?: return
    // #2502 a section that declares groups (Web KG Store: Scrappers, Fetching) draws them as the fleet's two-row top nav
    if (decl.groups.isNotEmpty()) {
        NavSectionLayout(
            section = decl,
            selectedId = selected,
            onSelect = { state.samplePage[section] = it.id },
            modifier = Modifier.fillMaxSize().testTag(SampleTags.STRIP),
            dark = state.dark,
            surface = NAV.stripSurface(section, state.dark),
            content = body,
        )
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (pages.size > 1) Box(Modifier.testTag(SampleTags.STRIP)) {
            NavBarTopSecondRow(
                pages = pages,
                selectedId = selected,
                onSelect = { state.samplePage[section] = it.id },
                dark = state.dark,
                underTopChrome = false,
                surface = NAV.stripSurface(section, state.dark),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { body() }
    }
}

@Composable
private fun SampleList(state: SearchState, page: SamplePagesDecl.Page?) {
    val g = LocalGlass.current
    val ctx = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding, verticalArrangement = Arrangement.spacedBy(Metrics.small)) {
        item { Text(page?.blurb.orEmpty(), color = g.text2, style = Type.style(Type.small), modifier = Modifier.padding(bottom = Metrics.small)) }
        itemsIndexed(page?.rows.orEmpty()) { i, r ->
            val open = if (r.url.isEmpty()) Modifier else Modifier.clickable { Browser.open(ctx, r.url) }
            Row(Modifier.fillMaxWidth().testTag(SampleTags.row(i)).then(open).padding(vertical = Metrics.small), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
                Column(Modifier.weight(1f)) {
                    Text(r.title, color = g.text, style = Type.style(Type.body, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(r.meta, color = g.text2, style = Type.style(Type.tiny), maxLines = if (r.url.isEmpty()) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                }
                val badge by produceState(r.badge, r.probe) {
                    if (r.probe.isNotEmpty()) value = withContext(Dispatchers.IO) { state.services.fleet.status(r.probe, r.health) }
                }
                Text(badge, color = g.accent, style = Type.style(Type.badge, FontWeight.Bold), maxLines = 1)
            }
            Hairline()
        }
    }
}
