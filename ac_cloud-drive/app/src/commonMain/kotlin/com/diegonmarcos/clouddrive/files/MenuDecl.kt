package com.diegonmarcos.clouddrive.files

/** #1680 one declared entry and group of the Explorer's menus (build.json `ui.files.menus`); [gitOnly] = listed only inside a git work tree. */
data class MenuItemDecl(val id: String, val label: String)
data class MenuGroupDecl(val id: String, val label: String, val gitOnly: Boolean, val items: List<MenuItemDecl>)
