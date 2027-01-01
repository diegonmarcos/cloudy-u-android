package com.diegonmarcos.cloudme

/**
 * #2172 the sub-pages of a repo viewer are the TOP-LEVEL FOLDERS of the repo as fetched onto the phone, read through Cloud Drive's door (readFile of a folder path lists it), never a
 * hard-coded list. Today's sub-pages (the bar sections Prof/Pers, Inventory/LLC, ID/Secrets/Money, Text/Media/Bin, Android/Desktop/Infra) are mapped onto folders by
 * build.json::ui.cloud_me_repos.roles[].sections; a mapped section whose folder is not in the fetched tree is kept and marked "no folder yet".
 */
object RepoFolders {
    data class Entry(val name: String, val dir: Boolean, val size: Long = 0)

    /** The door's folder listing: `d<TAB>name` or `f<TAB>name<TAB>bytes` per line; anything else is ignored. */
    fun parseListing(text: String): List<Entry> = text.lines().mapNotNull { l ->
        val p = l.split('\t')
        when {
            p.size >= 2 && p[0] == "d" && p[1].isNotBlank() -> Entry(p[1], true)
            p.size >= 2 && p[0] == "f" && p[1].isNotBlank() -> Entry(p[1], false, p.getOrNull(2)?.toLongOrNull() ?: 0)
            else -> null
        }
    }

    /** One folder of the tree with the sections that map onto it. */
    data class FolderPage(val folder: String, val sections: List<String>)

    data class Derived(val folders: List<FolderPage>, val noFolderYet: List<CloudMeRepos.SectionMap>)

    /** The folders of [top] (dot-folders are tooling and are skipped), in name order, with the sections of [maps] that point at each; the sections whose folder is absent. */
    fun derive(top: List<Entry>, maps: List<CloudMeRepos.SectionMap>): Derived {
        val dirs = top.filter { it.dir && !it.name.startsWith(".") }.map { it.name }.sortedBy { it.lowercase() }
        // #2529 `folder` lists the new name first and the old one after a |, until the vault has moved: a section's folder is whichever the tree has
        val pages = dirs.map { d -> FolderPage(d, maps.filter { d in it.folder.split('|') }.map { it.section }) }
        return Derived(pages, maps.filter { m -> m.folder.isBlank() || m.folder.split('|').none { it in dirs } })
    }
}
