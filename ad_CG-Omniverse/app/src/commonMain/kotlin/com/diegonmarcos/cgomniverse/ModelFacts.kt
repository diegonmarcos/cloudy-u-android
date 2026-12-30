package com.diegonmarcos.cgomniverse

/** The facts line of a model's card and of the viewer's header: format, parts and triangles (what the declaration knows). */
fun modelFacts(m: ModelRef): String = buildList {
    add(m.format)
    if (m.parts > 0) add(m.parts.toString() + (if (m.parts == 1) " part" else " parts"))
    if (m.triangles > 0) add(grouped(m.triangles.toLong()) + " triangles")
    add(fixed(m.size / 1048576.0, 1) + " MB")
}.joinToString(" - ")
