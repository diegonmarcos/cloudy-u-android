package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.homegrid.HomeGridContent

/** #2182 Home: the grouped icon grid ([HomeGrid]) of the declared hierarchy, a tile per declared page; [onOpen] takes the page id. One body for the APK and the web. */
@Composable
fun HomePage(onOpen: (String) -> Unit) {
    val grid = remember { HomeGrid.live() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) { HomeGridContent(grid, HomeGridTags, onOpen) }
}
