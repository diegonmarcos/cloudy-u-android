package com.diegonmarcos.cloudwiki

import com.diegonmarcos.superapp.graphview.GEdge
import com.diegonmarcos.superapp.graphview.GNode
import com.diegonmarcos.superapp.graphview.GraphBuilder

// The graph of the dataset. Android-only until libs:graph-view's model has a commonMain.

/** One graph node per page, grouped by topic, carrying its tags. */
fun Wiki.nodes(data: WikiData): List<GNode> = data.pages.map { GNode(it.id, it.title, it.topic, it.tags) }

/** The graph's edges: a LINK edge per `[[link]]` between two pages, a TAG edge per pair sharing a tag (not already linked). */
fun Wiki.edges(data: WikiData, minShared: Int = 1): List<GEdge> =
    GraphBuilder.build(nodes(data), data.pages.associate { it.id to it.links }, minShared)
