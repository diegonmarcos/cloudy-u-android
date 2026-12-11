package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudsuperintel.DmChat
import com.diegonmarcos.cloudsuperintel.TopicGroups
import com.diegonmarcos.cloudsuperintel.TopicsData
import com.diegonmarcos.cloudsuperintel.TopicsDecl

/** The Topics section: the declared default (the C3-bot direct chat and the C3 Bot group), drawn by [TopicsScreen]. */
@Composable
fun TopicsHost(modifier: Modifier = Modifier) {
    val decl = TopicsDecl.baked
    val data = remember(decl) { TopicsData(decl, DmChat(null, decl.dmLabel), TopicGroups.derive(emptyList(), decl)) }
    TopicsScreen(data, onSend = { _, _ -> }, modifier = modifier)
}
