package com.diegonmarcos.capitalfinterm.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.diegonmarcos.capitalfinterm.BarSections
import com.diegonmarcos.capitalfinterm.Decl
import com.diegonmarcos.superapp.homegrid.HomeGridScreen
import com.diegonmarcos.superapp.homegrid.HomeGridTagSet

private val tags = HomeGridTagSet("fin:homegrid")

/** #2465 Home: the icon grid of every menu, the component Cloud C3 Home draws (libs:home-grid), over this app's declared sections. */
@Composable
fun StartPage(onOpen: (String) -> Unit) {
    val sections = remember { BarSections.home(Decl.nav, Decl.stacks, Decl.rows) }
    HomeGridScreen(sections, tags, onOpen)
}
