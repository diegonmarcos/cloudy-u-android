package com.diegonmarcos.cloudlib.gitsync

/** #2490 the one write [GitAuthChain] makes, as a seam: Android's is [GitCredentialStore] (keystore-backed prefs). */
interface GitSecretStore {
    fun setSecret(repoId: String, secret: String)
}
