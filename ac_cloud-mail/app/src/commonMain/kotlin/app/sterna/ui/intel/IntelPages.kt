package app.sterna.ui.intel

/**
 * #2214 M9-M11 the Intelligence section's page ids, as build.json::ui declares them (`intel`, three groups of three). The pages
 * are ROW OPTIONS of the one route [SECTION] (like the Sender/Proj/Pipes tag pages), never routes of their own; IntelNavTest
 * holds this list and the declaration equal.
 */
internal object IntelPages {
    const val SECTION = "intel"

    const val FOLDER_DESIGN = "intel"
    const val MODELS = "intel-models"
    const val FOLDER_COSTS = "intel-folder-costs"
    const val SEMANTIC = "intel-semantic"
    const val GRAPH = "intel-graph"
    const val SEARCH_COSTS = "intel-search-costs"
    const val OR_TOKEN = "intel-or-token"
    const val OR_BUDGETS = "intel-or-budgets"
    const val OR_SPEND = "intel-or-spend"

    /** The three rows, in declared order. */
    val ROWS: List<List<String>> = listOf(
        listOf(FOLDER_DESIGN, MODELS, FOLDER_COSTS),
        listOf(SEMANTIC, GRAPH, SEARCH_COSTS),
        listOf(OR_TOKEN, OR_BUDGETS, OR_SPEND),
    )

    val ALL: List<String> = ROWS.flatten()

    fun isSection(id: String?): Boolean = id == SECTION

    /** The gateway services a costs page accounts for: Smart Folders' own, or the two search services. */
    fun costServices(page: String): Set<String> = when (page) {
        FOLDER_COSTS -> setOf(app.sterna.intel.IntelJson.SMART_FOLDERS)
        SEARCH_COSTS -> setOf(app.sterna.intel.IntelJson.SEARCH_SEMANTIC, app.sterna.intel.IntelJson.SEARCH_GRAPH)
        else -> emptySet()
    }
}
