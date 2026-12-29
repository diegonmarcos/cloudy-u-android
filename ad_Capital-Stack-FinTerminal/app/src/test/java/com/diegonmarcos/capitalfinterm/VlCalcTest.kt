package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.calc.Block
import com.diegonmarcos.capitalfinterm.calc.Calc
import com.diegonmarcos.capitalfinterm.calc.Market
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2465 VL against the figures the attachment's own script computes (4___ASSETS___/2465/cashflow-simulation-calculator.html, run headless), and its field parity. */
class VlCalcTest {
    private val md = Market.parse(DataFiles.pricingMarketJson)

    private fun texts(blocks: List<Block>): List<String> = blocks.flatMap { b ->
        when (b) {
            is Block.Kpis -> b.items.flatMap { listOf(it.label + "=" + it.value, it.sub) }
            is Block.Grid -> b.rows.map { r -> r.joinToString("|") { it.text } }
            else -> emptyList()
        }
    }

    private fun has(page: String, vararg lines: String, values: Map<String, String> = emptyMap()) {
        val got = texts(Calc.page(page, values, md))
        for (l in lines) assertTrue("$page lacks '$l' in $got", got.any { l in it })
    }

    @Test fun cashflowSimulationDefaults() = has(
        "vl-cf-sim", "Default i1=9.96%", "Sim 1 i2=7.96%", "WACC=8.28%", "Default VP=$47,109.00", "Default Nominal=$60,000", "Default Duration=2.34 yrs",
        "Sim 1 payment=$927.17", "Pmt delta %=-7.28%", "t=0 Lump=$12,000.00", "Sim 1 Dur.=2.19 yrs", "Sim 1 Nominal=$56,504.20", "EXACT MATCH", "Sim 1 Window=M13-M60",
    )

    @Test fun scenariosPricingWaccDefaults() {
        has("vl-cf-scen", "Entry EV=$160.0M", "Initial Debt / Equity=$104.0M / $56.0M", "Exit EV=$249.8M", "Ending Net Debt=$34.7M", "Sponsor MOIC=3.84x", "Equity IRR=30.9%")
        has("vl-cp-pricing", "Calculated MARR Hurdle=6.78%", "Implied Default VP: $50,768", "CAPM Ke=9.96%", "Nominal Fisher i=5.61%", "Build-Up Rate=14.28%", "Implied i=4.00%", "EAR / Mo=7.23% / 0.583%", "Real i1 / Real i2=7.25% / 5.30%")
        has("vl-biz-wacc", "After-Tax Debt Kd(1-T)=4.35%", "Calculated WACC=8.28%", "E 70.0% / D 30.0% / P 0.0%")
    }

    @Test fun businessAndRealEstateDefaults() {
        has("vl-biz-cf", "Project NPV=$33.2k", "PV of Operating FCF=$533.2k", "Project IRR=10.5%", "Simple Payback=3.9 yrs", "Cumulative FCF=$187.7k")
        has("vl-biz-stmt", "Total Operating Income=$4,146.6k", "Statutory Tax Cost=($290.3k)", "Total Tax Gains (Shields)=+$197.0k", "Effective Tax Rate=9.8%", "Cumulative Net Income=$860.4k")
        has("vl-re-liveable", "$472,727", "$630,303", "$787,879", "$346,667", "$462,222", "$577,778", "-$168,081 (-26.7%)", "$300.6k - $501.1k", "LIVEABLE AT HOUSING PURCHASE RATE")
        has("vl-re-rent", "Lower Rent (30%)=$1,950/mo", "Upper Rent (50%)=$3,250/mo", "$4,550 -> $3,250")
    }

    @Test fun actionsMoveTheSharedValues() {
        var v = Calc.act("vl-cp-pricing", emptyMap(), "apply:marr:i1", md)
        assertEquals("6.78", v["input-rate1"])
        assertEquals("false", v["toggle-capm-link"])
        v = Calc.set("vl-cf-sim", v, "input-years", "3", md)
        assertEquals("36", v["input-months"])
        v = Calc.act("vl-cf-scen", v, "lbo:growth", md)
        assertEquals("9.5", v["lbo-entry-mult"])
        v = Calc.act("vl-cf-sim", v, "btn-copy-csv", md)
        assertTrue(v.getValue(Calc.COPY).startsWith("Period,Default_Net_Payment,Simulation_1_Net_Payment\nt=0,"))
    }

    @Test fun everyInputAndButtonOfTheAttachmentIsOnAPage() {
        val pages = Calc.VL.flatMap { Calc.page(it, emptyMap(), md) }
        val fields = pages.filterIsInstance<Block.Inputs>().flatMap { b -> b.fields.map { it.key } }.toSet()
        val inputs = listOf(
            "toggle-capm-link", "select-preset", "input-years", "input-months", "input-monthly-cf", "input-rate1", "input-rate2", "input-advance-months", "toggle-chart-t0",
            "chart-granularity", "matrix-rows", "matrix-delta", "table-view", "lbo-ebitda", "lbo-entry-mult", "lbo-debt-pct", "lbo-debt-rate", "lbo-years", "lbo-growth", "lbo-exit-mult", "lbo-tax",
            "rl-auto-switch", "marr-method", "marr-rf", "marr-risk", "marr-liq", "marr-inf", "capm-beta-preset", "capm-rf", "capm-beta", "capm-erp", "capm-crp", "fisher-real", "fisher-inf",
            "bu-rf", "bu-erp", "bu-size", "bu-spec", "bu-liq", "implied-target-vp", "conv-apr", "conv-freq", "select-bond-market",
            "biz-capex0", "biz-rev1", "biz-growth", "biz-margin", "biz-tax", "biz-capex-pct", "biz-rate", "biz-years", "biz-mockup-profile",
            "wacc-link-capm", "wacc-e", "wacc-ke", "wacc-d", "wacc-kd", "wacc-tax", "wacc-p", "wacc-kp",
            "re-market-preset", "re-gov-tenor", "re-gov-rate", "re-perp-growth", "re-opex-haircut", "re-housing-rate", "re-market-price",
            "re-income-monthly", "re-income-annual", "re-earners", "re-rent-min-pct", "re-rent-max-pct",
        )
        assertEquals(emptyList<String>(), inputs - fields)
        val actions = pages.flatMap { b ->
            when (b) {
                is Block.Actions -> b.acts.map { it.id }
                is Block.Grid -> b.rows.flatten().map { it.action }
                is Block.Kpis -> b.items.map { it.action }
                else -> emptyList()
            }
        }.filter { it.isNotEmpty() }.map { it.substringBefore(':') }.toSet()
        val buttons = listOf("btn-copy-csv", "btn-download-csv", "lbo", "apply", "btn-reset-bonds", "bond", "mkt", "kd", "btn-biz-sync-wacc", "btn-biz-sync-capm", "btn-wacc-cap", "btn-wacc-wt",
            "btn-wacc-apply-biz", "btn-re-pull-gov", "btn-re-goto-rent", "btn-re-goto-liveable", "btn-re-reset-3050", "sim", "rehsg", "reinc")
        assertEquals(emptyList<String>(), buttons - actions)
    }

    @Test fun withNoDatasetEveryPageStillDraws() {
        for (id in Calc.VL + Calc.PR) assertTrue(id, Calc.page(id, emptyMap(), Market()).isNotEmpty())
    }
}
