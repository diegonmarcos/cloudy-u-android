package com.diegonmarcos.cloudkgstore

/** This build's declaration (four plain BuildConfig strings): always there, with or without Cloud Store (#1656). Null only when the build names no repository. */
val MeRepo.Companion.declared: MeRepo? get() = MeRepo(BuildConfig.ME_OWNER, BuildConfig.ME_REPO, BuildConfig.ME_REF.ifBlank { "main" }, BuildConfig.ME_ENTRY)
    .takeIf { it.owner.isNotBlank() && it.repo.isNotBlank() }
