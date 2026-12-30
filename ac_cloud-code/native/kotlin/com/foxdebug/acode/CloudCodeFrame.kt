package com.foxdebug.acode

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.viewinterop.AndroidView
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.themebg.ThemeBackground
import kotlinx.coroutines.delay
import org.json.JSONObject

private const val CONFIGS = "configs"

/** The page's first row keeps its drawer and title; AI, Profile and Configs are the shared row's now. */
private const val HIDE_WEB_ICONS = "#cloud-top1 .cloud-slot-right{display:none!important}"

/** Hides the page's three icons (once per load) and reports its bottom tabs, the selected one and whether Profile & Config is open. */
private const val SYNC_JS = "(function(){" +
    "if(!document.head)return null;" +
    "if(!document.getElementById('cc-frame')){var s=document.createElement('style');s.id='cc-frame';" +
    "s.textContent='$HIDE_WEB_ICONS';document.head.appendChild(s);}" +
    "var t=document.querySelector('#cloud-nav [aria-selected=true]');" +
    "var all=Array.from(document.querySelectorAll('#cloud-nav [data-tab]')).map(function(b){var i=b.querySelector('.cloud-tab-icon');" +
    "return {id:b.getAttribute('data-tab'),label:b.getAttribute('aria-label'),icon:i?i.classList[i.classList.length-1]:''};});" +
    "return {tabs:all,tab:t?t.getAttribute('data-tab'):'',configs:!!document.querySelector('.cloud-page')};})()"

private const val CLOSE_CONFIGS_JS = "document.querySelectorAll('.cloud-page .cloud-topbar button').forEach(function(b){b.click()})"

private fun click(selector: String) = "var e=document.querySelector('$selector');if(e)e.click()"

/**
 * #2484 the fleet's shared first row (Url | Home AI Settings), Home grid and inline Settings around the Cordova page. Cordova's
 * own root (WebView and inset handling) is re-parented unchanged; every button drives the page through its own controls.
 */
object CloudCodeFrame {
    @JvmStatic
    fun install(activity: AppCompatActivity, view: View) {
        val root = view.parent as? ViewGroup ?: return
        val web = view as? WebView ?: return
        (root.parent as? ViewGroup ?: return).removeView(root)
        // the shared row clears the status bar; Cordova's own band (and its top margin) would clear it twice
        root.findViewWithTag<View>("statusBarView")?.visibility = View.GONE
        activity.setContentView(ComposeView(activity).apply { setContent { Frame(root, web) } })
    }
}

@Composable
private fun Frame(root: View, web: WebView) {
    // the page declares its tabs (src/cloud/nav.json draws them); until it has, the editor alone
    var tabs by remember { mutableStateOf(listOf(NavSection("editor", "Editor", "code"))) }
    var tab by remember { mutableStateOf("") }
    var configs by remember { mutableStateOf(false) }
    LaunchedEffect(web) {
        while (true) {
            web.evaluateJavascript(SYNC_JS) { out ->
                runCatching { JSONObject(out) }.getOrNull()?.let {
                    tab = it.optString("tab")
                    configs = it.optBoolean("configs")
                    val list = it.optJSONArray("tabs")
                    if (list != null && list.length() > 0) {
                        tabs = (0 until list.length()).map(list::getJSONObject)
                            .map { t -> NavSection(t.getString("id"), t.getString("label"), t.optString("icon")) }
                    }
                }
            }
            delay(700)
        }
    }
    val run = { js: String -> web.evaluateJavascript(js, null) }
    val sections = tabs + NavSection(CONFIGS, "Configs", "configs")
    val current = sections.firstOrNull { it.id == if (configs) CONFIGS else tab } ?: tabs.first()
    MaterialTheme(colorScheme = darkColorScheme()) {
        Box(
            Modifier.fillMaxSize().background(ThemeBackground.colors(true).bottom)
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout)),
        ) {
            NavBarTopFirstRowScaffold(
                title = current.label,
                hierarchy = titleHierarchy(current, null),
                onNavigate = {
                    run(CLOSE_CONFIGS_JS)
                    run(click("#cloud-nav [data-tab=${it.sectionId}]"))
                },
                onAccount = rememberAccountLauncher(),
                onConfigs = { if (!configs) run(click("[data-role=configs]")) },
                onAi = { run(click("[data-role=ai]")) },
                sections = sections,
                bottomPages = tabs,
                defaultSection = tabs.first().id,
                dark = true,
            ) {
                AndroidView(factory = { root }, modifier = Modifier.fillMaxSize())
            }
        }
    }
}
