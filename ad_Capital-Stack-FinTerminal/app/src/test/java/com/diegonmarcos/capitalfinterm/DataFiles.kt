package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.json.JSONObject
import java.io.File

/** The declared data and build.json as the JVM suite reads them: the module's working directory is app/, the data lives one up. */
object DataFiles {
    /** #2465 the bottom nav with PM's rows spelled out: the sections that hold the pages reached from the bar, in bar order. */
    fun barSections(): List<String> {
        val ui = JSONObject(buildJson).getJSONObject("ui")
        val rows = NavRows.parse(ui.getJSONObject("rows").toString())
        return ui.getJSONArray("bottom_nav").let { a -> (0 until a.length()).map { a.getString(it) } }
            .flatMap { id -> if (id == rows.into) rows.rows.map { it.section } else listOf(id) }
    }

    /** #2465 the bar a frozen baseline's [was] (renames applied) reads as today: a row section is its host; Home, PR and VL, added since, aside. */
    fun barThen(was: List<String>): Pair<List<String>, List<String>> {
        val ui = JSONObject(buildJson).getJSONObject("ui")
        val rows = NavRows.parse(ui.getJSONObject("rows").toString())
        val now = ui.getJSONArray("bottom_nav").let { a -> (0 until a.length()).map { a.getString(it) } }
        return was.map { rows.host(it) }.distinct() to now.filter { it !in listOf("start", "pr", "vl") }
    }

    private fun find(vararg candidates: String): File = candidates.map { File(it) }.first { it.isFile }

    val sourcesJson: String get() = find("../data/sources.json", "data/sources.json").readText()
    val dashboardsJson: String get() = find("../data/dashboards.json", "data/dashboards.json").readText()
    val controlJson: String get() = find("../data/control.json", "data/control.json").readText()
    val universeJson: String get() = find("../data/universe.json", "data/universe.json").readText()
    val pmJson: String get() = find("../data/pm.json", "data/pm.json").readText()
    val cbCountriesJson: String get() = find("../data/cb-countries.json", "data/cb-countries.json").readText()
    val cbIndicatorsJson: String get() = find("../data/cb-indicators.json", "data/cb-indicators.json").readText()
    val cbSnapshotJson: String get() = find("../data/cb-snapshot.json", "data/cb-snapshot.json").readText()
    fun cbFixture(name: String): String = find("src/test/resources/cb/$name", "app/src/test/resources/cb/$name").readText()
    val quotesJson: String get() = find("../data/quotes.json", "data/quotes.json").readText()
    val quotesSnapshotJson: String get() = find("../data/quotes-snapshot.json", "data/quotes-snapshot.json").readText()
    fun quotesFixture(name: String): String = find("src/test/resources/quotes/$name", "app/src/test/resources/quotes/$name").readText()
    val pmPerformanceJson: String get() = find("../data/pm-performance.json", "data/pm-performance.json").readText()
    fun pmFixture(name: String): String = find("src/test/resources/pm/$name", "app/src/test/resources/pm/$name").readText()
    val buildJson: String get() = find("../build.json", "build.json").readText()
    /** #2465 the RUNTIME dataset of the PR and VL calculators. */
    val pricingMarketJson: String get() = find("../../data/fleet/app/com.diegonmarcos.capitalfinterm/pricing-market.json", "../data/fleet/app/com.diegonmarcos.capitalfinterm/pricing-market.json").readText()
    val portfoliosJson: String get() = find("../data/portfolios.json", "data/portfolios.json").readText()
    val terminalJson: String get() = find("../data/terminal.json", "data/terminal.json").readText()
    /** #1832 MARKZ (formerly MY-PM): the owner's portfolio-returns page declaration. */
    val markzJson: String get() = find("../data/markz.json", "data/markz.json").readText()
    /** #1722 the RUNTIME dataset of the performance portfolios (repo data/fleet/app/<package>/), as the fleet data framework serves it. */
    val perfPortfoliosJson: String get() = find("../../data/fleet/app/com.diegonmarcos.capitalfinterm/perf-portfolios.json", "../data/fleet/app/com.diegonmarcos.capitalfinterm/perf-portfolios.json").readText()
    fun resource(name: String): String = find("src/test/resources/$name", "app/src/test/resources/$name").readText()
    val engineFixtureJson: String get() = find("src/test/resources/engine-fixture.json", "app/src/test/resources/engine-fixture.json").readText()
}
