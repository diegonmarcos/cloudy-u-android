package com.diegonmarcos.cloudsearch.ui

/** #1472 build.json::sample_pages: page id -> blurb and dense rows. #2353 in commonMain, so the web build's pages will draw the APK's own rows. */
object SamplePagesDecl {
    /** [url] is the site a Fetching row opens; blank on every other row; [probe] is the fleet service whose [health] answer replaces the badge. */
    data class Row(val title: String, val meta: String, val badge: String, val url: String = "", val probe: String = "", val health: String = "")
    data class Page(val id: String, val blurb: String, val rows: List<Row>)
}

object SampleTags {
    const val STRIP = "sample_strip"
    fun page(id: String) = "sample_page_$id"
    fun row(i: Int) = "sample_row_$i"
}
