package com.diegonmarcos.cloudsearch.kg

/** #1640 the repository the Me tab clones at runtime, as build.json::ui.me declares it (owner, repo, ref, entry); no credential. */
data class MeRepo(val owner: String, val repo: String, val ref: String, val entry: String) {
    companion object {
        fun parse(text: String): MeRepo = jsonObject(text).let { MeRepo(it.str("owner"), it.str("repo"), it.optStr("ref", "main"), it.optStr("entry")) }
    }
}
