package com.diegonmarcos.superapp.navbarbottom

import com.diegonmarcos.superapp.bottomnav.NavContext
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.superapp.uinavbars.R

private class PrefsPageStore(ctx: Context) : NavBarPageStore {
    private val prefs = ctx.getSharedPreferences(PAGE_PREFS, Context.MODE_PRIVATE)
    override fun read(key: String): Int? = if (prefs.contains(key)) prefs.getInt(key, 0) else null
    override fun write(key: String, page: Int) { prefs.edit().putInt(key, page).apply() }
}

internal actual fun platformNavBarPageStore(ctx: NavContext): NavBarPageStore = PrefsPageStore(ctx.applicationContext)

@Composable
internal actual fun platformShowPagesLabel(): String = stringResource(R.string.navbar_bottom_show_pages)

@Composable
internal actual fun platformShowOnePageLabel(): String = stringResource(R.string.navbar_bottom_show_one_page)

@Composable
internal actual fun platformPageLabel(number: Int): String = stringResource(R.string.navbar_bottom_page_n, number)
