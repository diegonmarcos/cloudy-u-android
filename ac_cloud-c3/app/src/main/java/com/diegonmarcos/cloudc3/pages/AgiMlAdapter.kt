package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.superapp.fleetdata.MlCatalog
import com.diegonmarcos.superapp.fleetdata.MlRow

/* #2490 the one mapping of libs:fleet-data-client's catalogue onto the shared pages: the APK compiles this file, and the web build compiles a copy of it
 * beside its copy of MlCatalog.kt (app/build.gradle), so the two targets cannot read the dataset differently. */

/** #2336 a catalogue row's fleet-wide state: what the fleet declares of it, never one phone's. */
internal fun mlState(r: MlRow): String = when (r.kind) {
    MlRow.GATEWAY -> "declared on the gateway"
    MlRow.LOCAL -> "published by the fleet" + r.version.takeIf { it.isNotEmpty() }?.let { " v$it" }.orEmpty()
    MlRow.BUILD_TIME -> "compiled into ${r.apps.size} app${if (r.apps.size == 1) "" else "s"}"
    else -> "Reference"
}

internal fun MlCatalog.toAgi(): AgiMl = AgiMl(rows.map { it.tier }.distinct().associateWith { tier ->
    groups(tier(tier)).map { (group, members) ->
        group to members.map { r -> AgiMlRow(r.id, r.label, r.kindLabel, mlState(r), r.task, r.role, r.runtime, r.runsOn, r.sizeBytes, r.apps, r.description, r.licence) }
    }
})

internal fun agiMl(text: String): AgiMl? = runCatching { MlCatalog.parse(text).toAgi() }.getOrNull()
