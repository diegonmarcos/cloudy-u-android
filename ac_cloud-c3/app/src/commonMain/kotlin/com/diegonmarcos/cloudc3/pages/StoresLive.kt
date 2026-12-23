package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.Declarations

/* #2207 stage B: StoresNotes and StoresLive, moved unchanged out of StoresScreens.kt (the old Android Stores screens) so the shared Stores board that names them compiles on the wasm page. */

/** The wording the phone rows share. */
object StoresNotes {
    const val PHONE_NOT_REPORTED = "not reported: Cloud Store has not posted its install state for this phone to the c3 API (it reports over the mesh, or the public route with the fleet bearer)"
}

// ── hosts and declarations ────────────────────────────────────────────────

object StoresLive {
    fun hosts(reporting: Set<String> = emptySet()): List<StoresPipeline.Host> {
        val s = Declarations.fleet
        return StoresPipeline.hosts(
            s.vms.map { it.id to it.alias },
            s.devices.filter { it.os.orEmpty().contains("Android", ignoreCase = true) || it.kind.equals("notebook", ignoreCase = true) }
                .map { Triple(it.id, it.short?.takeIf { x -> x.isNotBlank() } ?: it.id, it.os.orEmpty().contains("Android", ignoreCase = true)) },
            reporting,
        )
    }

    fun decls(): List<StoresPipeline.Decl> = ContainersSource.current().entries.map { StoresPipeline.Decl(it.name, it.image, it.host, it.role) }
}
