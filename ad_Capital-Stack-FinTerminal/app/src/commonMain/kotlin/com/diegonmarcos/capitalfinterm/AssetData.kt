package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FleetContext

/** The declared data the app ships (its data/ folder: APK assets, on the web the page's documents): the source catalog and the dashboards. Parsed once per process. */
object AssetData {
    const val SOURCES = "sources.json"
    const val DASHBOARDS = "dashboards.json"
    const val CONTROL = "control.json"
    const val UNIVERSE = "universe.json"
    const val PM = "pm.json"

    private val sourcesText = platformCache<Unit, String>()
    private val sourcesList = platformCache<Unit, List<Source>>()
    private val dashboardsList = platformCache<Unit, List<Dashboard>>()

    fun read(ctx: FleetContext, name: String): String = platformAssetText(ctx, name)

    fun sourcesJson(ctx: FleetContext): String = sourcesText[Unit] ?: read(ctx, SOURCES).also { sourcesText[Unit] = it }

    fun sources(ctx: FleetContext): List<Source> = sourcesList[Unit] ?: Catalog.parse(sourcesJson(ctx)).also { sourcesList[Unit] = it }

    fun control(ctx: FleetContext): ControlDecl? = Control.parse(read(ctx, CONTROL))

    fun dashboards(ctx: FleetContext): List<Dashboard> = dashboardsList[Unit] ?: Dashboards.parse(read(ctx, DASHBOARDS)).also { dashboardsList[Unit] = it }
}
