package com.diegonmarcos.capitalfinterm.ui

/** The test tags the shell is driven by. */
object Tags {
    const val SHELL = "app_shell"
    const val PAGE = "app_page"
    const val TICKER = "holdings_ticker"
    const val QUANTITY = "holdings_quantity"
    const val COST = "holdings_cost"
    const val ADD_SHEET = "holdings_add_sheet"
    const val CONTROL = "container_control"
    const val MESH_ONLY = "container_mesh_only"
    fun action(id: String): String = "container_action:$id"
    fun entry(title: String): String = "entry:$title"
    fun panel(id: String): String = "panel:$id"
    fun source(id: String): String = "source:$id"
    fun dataSource(id: String): String = "data_source:$id"
    fun key(id: String): String = "key:$id"
}
