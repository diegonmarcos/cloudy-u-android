package com.diegonmarcos.superapp.navbarbottom

import androidx.compose.runtime.Composable
import com.diegonmarcos.superapp.bottomnav.NavContext
import kotlinx.browser.localStorage

internal actual fun platformNavBarPageStore(ctx: NavContext): NavBarPageStore = object : NavBarPageStore {
    override fun read(key: String): Int? = localStorage.getItem("$PAGE_PREFS.$key")?.toIntOrNull()
    override fun write(key: String, page: Int) { localStorage.setItem("$PAGE_PREFS.$key", page.toString()) }
}

@Composable
internal actual fun platformShowPagesLabel(): String = "Show all pages"

@Composable
internal actual fun platformShowOnePageLabel(): String = "Show one page"

@Composable
internal actual fun platformPageLabel(number: Int): String = "Page $number"
