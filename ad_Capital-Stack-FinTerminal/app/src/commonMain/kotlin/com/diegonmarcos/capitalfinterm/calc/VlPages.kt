package com.diegonmarcos.capitalfinterm.calc

import com.diegonmarcos.capitalfinterm.calc.Block.Actions
import com.diegonmarcos.capitalfinterm.calc.Block.Chart
import com.diegonmarcos.capitalfinterm.calc.Block.Head
import com.diegonmarcos.capitalfinterm.calc.Block.Inputs
import com.diegonmarcos.capitalfinterm.calc.Block.Kpis
import com.diegonmarcos.capitalfinterm.calc.Block.Note
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * #2465 VL: the pages of the cashflow simulation calculator. The state keys are the attachment's own input ids, shared by the pages, so a rate
 * set in Capital Pricing drives Cashflow Simulation exactly as in the original. Market figures come from [Market]; with none they are 0.
 */
object VlPages {
    private val CF_PRESETS = mapOf("defaultExample" to Triple(60.0, 1000.0, 12.0), "lease3y" to Triple(36.0, 2500.0, 6.0), "long10y" to Triple(120.0, 500.0, 24.0))
    private val LBO_KEYS = listOf("lbo-ebitda", "lbo-entry-mult", "lbo-debt-pct", "lbo-debt-rate", "lbo-years", "lbo-growth", "lbo-exit-mult", "lbo-tax")
    private val LBO_PRESETS = mapOf(
        "base" to listOf(20.0, 8.0, 65.0, 8.5, 5.0, 8.0, 8.5, 25.0),
        "growth" to listOf(25.0, 9.5, 55.0, 7.75, 5.0, 15.0, 11.0, 25.0),
        "downside" to listOf(20.0, 8.5, 70.0, 10.5, 5.0, 2.0, 7.0, 28.0),
    )

    /** Every rate model, from the typed values over the market defaults. */
    class Rates(f: Form, md: Market) {
        val market = f.str("select-bond-market", "US")
        val curve = md.curve(market)
        val bondIdx = f.num("bond-idx", curve?.selected?.toDouble() ?: 0.0).toInt()
        val rf5 = md.curve("US")?.let { s -> s.bonds.getOrNull(s.selected)?.yld } ?: 0.0
        private val us = md.benchmarks.firstOrNull { it.code == "US" }
        val capmRf = f.num("capm-rf", rf5)
        val beta = f.num("capm-beta", 1.15)
        val erp = f.num("capm-erp", us?.erp ?: 0.0)
        val crp = f.num("capm-crp", us?.crp ?: 0.0)
        val capm = VlEngine.capm(capmRf, beta, erp, crp)
        val link = f.bool("toggle-capm-link", true)
        val months = max(2, min(480, f.num("input-months", 60.0).roundToInt()))
        val cf = max(0.0, f.num("input-monthly-cf", 1000.0))
        val i1 = if (link) round2(capm) else f.num("input-rate1", round2(capm))
        val i2 = if (link) round2(max(0.0, capm - 2)) else f.num("input-rate2", round2(max(0.0, capm - 2)))
        val advance = max(0, min(months - 1, f.num("input-advance-months", 12.0).roundToInt()))

        val marrRf = f.num("marr-rf", rf5)
        val marr = VlEngine.marr(listOf(marrRf, f.num("marr-risk", 1.5), f.num("marr-liq", 0.5), f.num("marr-inf", 0.0)), f.str("marr-method", "additive") == "compound")
        val tax = max(0.0, min(80.0, f.num("wacc-tax", 25.0)))
        val ke = if (f.bool("wacc-link-capm", true)) round2(capm) else f.num("wacc-ke", round2(capm))
        val kd = f.num("wacc-kd", 5.8)
        val kp = f.num("wacc-kp", 7.5)
        val wacc = VlEngine.wacc(f.num("wacc-e", 70.0), f.num("wacc-d", 30.0), f.num("wacc-p", 0.0), ke, kd, tax, kp)
        val inflation = f.num("fisher-inf", us?.inf ?: 0.0)
        val fisher = max(0.0, VlEngine.fisher(f.num("fisher-real", 3.0), inflation))
        val buildup = max(0.0, f.num("bu-rf", rf5) + f.num("bu-erp", us?.erp ?: 0.0) + f.num("bu-size", 2.0) + f.num("bu-spec", 2.0) + f.num("bu-liq", 1.0))
        val implied = VlEngine.impliedRate(max(1.0, f.num("implied-target-vp", 54299.0)), months, cf)
        val apr = max(0.0, f.num("conv-apr", 7.0))
        val ear = VlEngine.ear(apr, max(1, f.num("conv-freq", 12.0).toInt()))

        fun of(source: String): Double? = mapOf("marr" to marr, "wacc" to wacc.wacc, "capm" to capm, "fisher" to fisher, "buildup" to buildup, "implied" to implied, "ear" to ear)[source]
    }

    /** Half up, as the attachment's toFixed shows a rate. */
    fun round2(v: Double): Double = kotlin.math.floor(v * 100 + 0.5) / 100

    /** A real-estate value: typed, else the chosen preset of the runtime dataset. */
    class Re(f: Form, md: Market) {
        val preset = f.str("re-market-preset", "US")
        private val home = md.homes.firstOrNull { it.code == preset }
        val income = f.num("re-income-monthly", home?.monthlyIncome ?: 0.0)
        val earners = f.num("re-earners", 1.0)
        val minPctIn = f.num("re-rent-min-pct", 30.0)
        val maxPctIn = f.num("re-rent-max-pct", 50.0)
        val gov = f.num("re-gov-rate", home?.govRate ?: 0.0)
        val housing = f.num("re-housing-rate", home?.housingRate ?: 0.0)
        val growth = f.num("re-perp-growth", 0.0)
        val opex = f.num("re-opex-haircut", 0.0)
        val price = f.num("re-market-price", home?.marketPrice ?: 0.0)

        val monthly = max(100.0, income * max(0.1, earners))
        val minPct = max(5.0, min(75.0, min(minPctIn, maxPctIn)))
        val maxPct = max(minPct, min(85.0, max(minPctIn, maxPctIn)))
        val midPct = (minPct + maxPct) / 2
        fun rent(pct: Double) = monthly * pct / 100
        fun govVp(pct: Double) = VlEngine.perpetual(rent(pct), gov, growth, opex)
        fun hsgVp(pct: Double) = VlEngine.perpetual(rent(pct), housing, growth, opex)

        /** 30-year amortizing loan the net rent carries at the housing rate. */
        fun loan30(netMonthly: Double): Double {
            val r = max(0.25, housing) / 100 / 12
            return netMonthly * (1 - kotlin.math.exp(-360 * kotlin.math.ln(1 + r))) / r
        }
    }

    // ── writes ─────────────────────────────────────────────────────────────
    /** A typed value and what it moves: CAPM unlinks on a manual rate, years and months follow each other, so do monthly and annual income. */
    fun set(values: Map<String, String>, key: String, value: String, md: Market): Map<String, String> {
        val f = Form(values)
        var out = values + (key to value)
        val v = value.toDoubleOrNull()
        when (key) {
            "input-rate1", "input-rate2" -> {
                val r = Rates(f, md)
                if (r.link) out = out + ("toggle-capm-link" to "false") + ("input-rate1" to Fmt.plain(r.i1)) + ("input-rate2" to Fmt.plain(r.i2)) + (key to value)
            }
            "input-years" -> if (v != null && v >= 0.2) out = out + ("input-months" to max(2, min(480, (v * 12).roundToInt())).toString())
            "input-months" -> out = out - "input-years"
            "re-income-annual" -> if (v != null && v >= 600) out = out + ("re-income-monthly" to Fmt.plain(v / 12))
            "re-income-monthly" -> out = out - "re-income-annual"
            "wacc-ke" -> out = out + ("wacc-link-capm" to "false")
            "select-preset" -> CF_PRESETS[value]?.let { (m, cf, a) ->
                out = out - "input-years" + ("input-months" to Fmt.plain(m)) + ("input-monthly-cf" to Fmt.plain(cf)) + ("input-advance-months" to Fmt.plain(a))
            }
            "re-market-preset" -> out = out - listOf("re-income-monthly", "re-income-annual", "re-gov-rate", "re-housing-rate", "re-market-price")
            "select-bond-market" -> md.curve(value)?.let { s -> out = withRf(out - "bond-idx", s.bonds.getOrNull(s.selected)?.yld ?: 0.0) }
            "capm-beta-preset" -> out = out + ("capm-beta" to value)
            "re-gov-tenor" -> md.curve(f.str("select-bond-market", "US"))?.bonds?.getOrNull(min(value.toInt(), 4))?.let { out = out + ("re-gov-rate" to Fmt.plain(it.yld)) }
        }
        return out
    }

    private fun withRf(v: Map<String, String>, rf: Double): Map<String, String> = v + listOf("marr-rf", "capm-rf", "bu-rf").map { it to Fmt.plain(rf) }

    fun act(values: Map<String, String>, action: String, md: Market): Map<String, String> {
        val f = Form(values)
        val p = action.split(':')
        fun toast(v: Map<String, String>, msg: String) = v + (Calc.MESSAGE to msg)
        fun go(v: Map<String, String>, page: String) = v + (Calc.GOTO to page)
        return when (p[0]) {
            "sim" -> { // a matrix cell: rates and advance
                toast(values + ("toggle-capm-link" to "false") + ("input-rate1" to p[1]) + ("input-rate2" to p[2]) + ("input-advance-months" to p[3]),
                    "Applied matrix scenario (i1=${p[1]}%, i2=${p[2]}%, Adv=${p[3]}m)")
            }
            "apply" -> {
                val r = Rates(f, md)
                val value = r.of(p[1]) ?: return values
                var out = values + ("toggle-capm-link" to "false") + ("input-rate1" to Fmt.plain(r.i1)) + ("input-rate2" to Fmt.plain(r.i2))
                out = out + ((if (p[2] == "i1") "input-rate1" else "input-rate2") to Fmt.plain(round2(value)))
                out = toast(out, "Applied ${p[1].uppercase()} (${Fmt.pct(value)}) to ${if (p[2] == "i1") "Default i1" else "Simulation 1 i2"}")
                if (f.bool("rl-auto-switch", false)) go(out, "vl-cf-sim") else out
            }
            "bond" -> {
                val bond = md.curve(f.str("select-bond-market", "US"))?.bonds?.getOrNull(p[1].toInt()) ?: return values
                toast(withRf(values + ("bond-idx" to p[1]), bond.yld), "Active Rf synced to ${bond.tenor} (${Fmt.pct(bond.yld)})")
            }
            "btn-reset-bonds" -> {
                val s = md.curve(f.str("select-bond-market", "US")) ?: return values
                toast(withRf(values - "bond-idx", s.bonds.getOrNull(s.selected)?.yld ?: 0.0), "Reset sovereign curve to 5Y benchmark")
            }
            "mkt" -> {
                val m = md.benchmarks.firstOrNull { it.code == p[1] } ?: return values
                toast(withRf(values - "bond-idx" + ("select-bond-market" to m.code), m.rf) + ("capm-erp" to Fmt.plain(m.erp)) + ("capm-crp" to Fmt.plain(m.crp)) + ("fisher-inf" to Fmt.plain(m.inf)),
                    "Loaded ${m.name} Rf, ERP and CRP")
            }
            "kd" -> toast(values + ("wacc-kd" to p[1]), "Updated Business WACC Pre-Tax Debt Kd to ${p[1]}%")
            "btn-wacc-cap" -> values + ("wacc-mode" to "capital")
            "btn-wacc-wt" -> values + ("wacc-mode" to "weights")
            "lbo" -> toast(values + LBO_KEYS.zip(LBO_PRESETS.getValue(p[1]).map { Fmt.plain(it) }), "Loaded ${p[1]} scenario")
            "btn-biz-sync-wacc" -> Rates(f, md).wacc.wacc.let { toast(values + ("biz-rate" to Fmt.plain(round2(it))), "Synced Business DCF rate to WACC (${Fmt.pct(it)})") }
            "btn-biz-sync-capm" -> Rates(f, md).capm.let { toast(values + ("biz-rate" to Fmt.plain(round2(it))), "Synced Business DCF rate to CAPM (${Fmt.pct(it)})") }
            "btn-wacc-apply-biz" -> go(values + ("biz-rate" to Fmt.plain(round2(Rates(f, md).wacc.wacc))), "vl-biz-cf")
            "btn-re-pull-gov" -> {
                val idx = f.num("re-gov-tenor", 3.0).toInt()
                val bond = md.curve(f.str("select-bond-market", "US"))?.bonds?.let { it.getOrNull(min(idx, it.size - 1)) } ?: return values
                toast(values + ("re-gov-rate" to Fmt.plain(bond.yld)), "Synced Gov Bond rate to ${bond.tenor} (${Fmt.pct(bond.yld)})")
            }
            "btn-re-goto-rent" -> go(values, "vl-re-rent")
            "btn-re-goto-liveable" -> go(values, "vl-re-liveable")
            "btn-re-reset-3050" -> toast(values - listOf("re-rent-min-pct", "re-rent-max-pct"), "Reset rent range to 30%-50% of area average income")
            "rehsg" -> toast(values + ("re-housing-rate" to p[1]), "Updated Housing Purchase Rate to ${p[1]}%")
            "reinc" -> toast(values - "re-income-annual" + ("re-income-monthly" to p[1]), "Loaded area monthly income $${p[1]}/mo")
            "btn-copy-csv", "btn-download-csv" -> {
                val r = Rates(f, md)
                val csv = VlEngine.csv(VlEngine.simulate(r.months.toDouble(), r.cf, r.i1, r.i2, r.advance.toDouble()))
                if (p[0] == "btn-copy-csv") toast(values + (Calc.COPY to csv), "Copied Net Payments CSV to clipboard")
                else values + (Calc.EXPORT to csv) + (Calc.EXPORT_NAME to "cashflow_simulation_schedule.csv")
            }
            else -> values
        }
    }

    // ── pages ──────────────────────────────────────────────────────────────
    fun page(id: String, values: Map<String, String>, md: Market): List<Block> {
        val f = Form(values)
        val r = Rates(f, md)
        val re = Re(f, md)
        val strip = Kpis(listOf(
            Kpi("Default i1", Fmt.pct(r.i1), tone = Tone.ACCENT), Kpi("Sim 1 i2", Fmt.pct(r.i2), tone = Tone.ACCENT),
            Kpi("WACC", Fmt.pct(r.wacc.wacc)), Kpi("Gov / Housing", Fmt.pct(re.gov) + " / " + Fmt.pct(re.housing)),
        ))
        val body = when (id) {
            "vl-cf-sim" -> cfSim(f, r)
            "vl-cf-scen" -> scenarios(f)
            "vl-cp-pricing" -> pricing(f, r)
            "vl-cp-market" -> marketValues(f, r, md)
            "vl-biz-cf" -> bizCashflow(f, r)
            "vl-biz-stmt" -> statements(f, r)
            "vl-biz-wacc" -> waccPage(f, r)
            "vl-re-liveable" -> liveable(f, re, md)
            "vl-re-rent" -> rent(f, re, md)
            else -> emptyList()
        }
        return listOf<Block>(strip) + body
    }

    private fun cfSim(f: Form, r: Rates): List<Block> {
        val s = VlEngine.simulate(r.months.toDouble(), r.cf, r.i1, r.i2, r.advance.toDouble())
        val out = mutableListOf<Block>()
        out += Head("01 Default vs. Simulation 1")
        out += Inputs(listOf(
            f.toggle("toggle-capm-link", "CAPM Auto (i1=CAPM, i2=CAPM-2%)", true),
            f.choice("select-preset", "Preset", "defaultExample", listOf("defaultExample" to "5y / \$1k / 12m Adv", "lease3y" to "3y / \$2.5k / 6m Adv", "long10y" to "10y / \$500 / 24m Adv")),
        ))
        if (s.negative) out += Note("Upfront t=0 lump sum (${Fmt.usd(s.lump0)}) exceeds total Default Present Value (${Fmt.usd(s.vp1)}). Reduce Months Advanced or lower Rate i1.", Tone.WARN)
        out += Inputs(listOf(
            f.field("input-years", "Years", r.months / 12.0),
            f.field("input-months", "Months", r.months.toDouble()),
            f.field("input-monthly-cf", "Monthly CF ($)", r.cf),
            Field("input-rate1", "Rate i1 (%) " + if (r.link) "CAPM" else "MANUAL", f.values["input-rate1"]?.takeIf { !r.link } ?: Fmt.plain(r.i1), min = 0.0, max = 20.0),
            Field("input-rate2", "Rate i2 (%) " + if (r.link) "CAPM-2%" else "MANUAL", f.values["input-rate2"]?.takeIf { !r.link } ?: Fmt.plain(r.i2), min = 0.0, max = 20.0),
            f.field("input-advance-months", "Months Advanced", r.advance.toDouble(), 0.0, (r.months - 1).toDouble()),
        ))
        out += Kpis(listOf(
            Kpi("Default: r1 monthly", Fmt.pct(s.r1 * 100, 3)), Kpi("Default VP", Fmt.usd(s.vp1)), Kpi("Default Nominal", Fmt.usd(s.nominal1, 0)), Kpi("Default Duration", Fmt.n(s.dur1) + " yrs"),
            Kpi("Sim 1: r2 monthly", Fmt.pct(s.r2 * 100, 3)), Kpi("Sim 1 term", Fmt.plain(round2(s.n / 12.0)) + " yrs / ${s.n} m"),
            Kpi("Sim 1 payment", Fmt.usd(s.payment), tone = Tone.ACCENT), Kpi("Pmt delta %", Fmt.signedPct(s.deltaPct), tone = if (s.deltaPct <= 0) Tone.GOOD else Tone.WARN),
            Kpi("t=0 Lump", Fmt.usd(s.lump0), "${s.n - s.advance}m remaining"), Kpi("Sim 1 Dur.", Fmt.n(s.dur2) + " yrs"),
            Kpi("VP Check", Fmt.usd(s.vp2), (if (abs(s.vp2 - s.vp1) < 0.05) "EXACT MATCH" else "CAPPED AT $0") + " (delta ${Fmt.usd(s.vp2 - s.vp1)})", if (abs(s.vp2 - s.vp1) < 0.05) Tone.GOOD else Tone.WARN),
            Kpi("Sim 1 Window", if (s.advance < s.n) "M${s.advance + 1}-M${s.n}" else "ALL t=0", "delta i: " + Fmt.signedPct(r.i2 - r.i1)),
            Kpi("Sim 1 Nominal", Fmt.usd(s.nominal2), "(" + (if (s.nominal2 >= s.nominal1) "+" else "") + Fmt.usd(s.nominal2 - s.nominal1) + ")"),
            Kpi("Dur. Shift", Fmt.signed(s.dur2 - s.dur1) + " yrs", "(${Fmt.n(s.dur1)}y -> ${Fmt.n(s.dur2)}y)"),
        ))

        val monthly = f.str("chart-granularity", "yearly") == "monthly"
        val t0 = f.bool("toggle-chart-t0", true)
        out += Head("02 Graphics", "Nominal cashflow " + if (monthly) "per month" else "aggregated per year")
        out += Inputs(listOf(f.toggle("toggle-chart-t0", "t=0", true), f.choice("chart-granularity", "Chart", "yearly", listOf("monthly" to "Per Month", "yearly" to "Per Year"))))
        val buckets: List<Triple<String, Double, Double>> = if (monthly) {
            s.rows.filter { t0 || it.t != 0 }.map { Triple(if (it.t == 0) "t=0" else "M${it.t}", it.defaultCf, it.simCf) }
        } else {
            (if (t0 && s.lump0 > 0) listOf(Triple("t=0", 0.0, s.lump0)) else emptyList()) + yearly(s)
        }
        out += Chart(ChartKind.BARS, buckets.map { it.first }, listOf(Series("Default", buckets.map { it.second }), Series("Simulation 1", buckets.map { it.third })))

        val byAdv = f.str("matrix-rows", "adv") == "adv"
        val isPct = f.str("matrix-delta", "pct") == "pct"
        out += Head("Matrix: Rate (i2) vs. Payment Change (Fixed VP)", "Tap a cell to apply. Green: lower monthly CF than Default; amber: higher; outlined: active scenario.")
        out += Inputs(listOf(f.choice("matrix-rows", "Rows", "adv", listOf("adv" to "Adv", "i1" to "i1")), f.choice("matrix-delta", "Delta", "pct", listOf("pct" to "Delta %", "usd" to "Delta $"))))
        val cols = listOf(-3, -2, -1, 0, 1, 2).map { max(0.25, round2(r.i2 + it)) }
        val rows: List<Triple<String, Pair<Double, Int>, Boolean>> = if (byAdv) {
            val c = (listOf(0, 6, 12, 18, 24).filter { it <= s.n - 1 } + s.advance).distinct().sorted().take(5)
            c.map { Triple("${it}m Adv", r.i1 to it, it == s.advance) }
        } else listOf(-2, -1, 0, 1, 2).map { val x = max(0.25, round2(r.i1 + it)); Triple("i1=" + Fmt.pct(x), x to s.advance, abs(x - r.i1) < 0.01) }
        out += grid(listOf(if (byAdv) "Adv / i2" else "i1 / i2") + cols.map { Fmt.pct(it) }, rows.map { (label, key, active) ->
            val (i1, adv) = key
            listOf(c(label, if (active) Tone.GOOD else Tone.PLAIN)) + cols.map { i2 ->
                val pmt = VlEngine.simulate(s.n.toDouble(), s.cf, i1, i2, adv.toDouble()).payment
                val d = pmt - s.cf
                val pct = if (s.cf > 0) d / s.cf * 100 else 0.0
                Cell("$" + Fmt.n(pmt, 0), if (isPct) Fmt.signedPct(pct, 1) else (if (d >= 0) "+" else "") + Fmt.usd(d, 0),
                    if (pct < -1) Tone.GOOD else if (pct > 1) Tone.WARN else Tone.PLAIN, "sim:${Fmt.plain(i1)}:${Fmt.plain(i2)}:$adv", active && abs(i2 - r.i2) < 0.01)
            }
        })

        out += Head("03 Values Per Period: Full Cashflow Schedule")
        out += Inputs(listOf(f.choice("table-view", "View", "monthly", listOf("monthly" to "All Months", "yearly" to "Yearly Summary"))))
        out += Actions(listOf(Act("btn-copy-csv", "Copy CSV"), Act("btn-download-csv", "Export CSV")))
        val lines = if (f.str("table-view", "monthly") == "monthly") s.rows.map { Triple(if (it.t == 0) "t = 0 (Initial)" else "Month ${it.t} (Y${it.year})", it.defaultCf, it.simCf) }
        else listOf(Triple("t = 0 (Initial)", 0.0, s.lump0)) + yearly(s).map { Triple("Year " + it.first.removePrefix("Y"), it.second, it.third) }
        out += grid(listOf("Period", "Default (Net Payment)", "Simulation 1 (Net Payment)"),
            lines.map { listOf(c(it.first), c(Fmt.usd(it.second)), c(Fmt.usd(it.third), Tone.ACCENT)) } +
                listOf(listOf(c("TOTAL NOMINAL PAYMENTS"), c(Fmt.usd(s.nominal1)), c(Fmt.usd(s.nominal2), Tone.ACCENT))))
        return out
    }

    private fun yearly(s: VlEngine.Sim): List<Triple<String, Double, Double>> =
        (1..ceil(s.n / 12.0).toInt()).map { y ->
            val rows = s.rows.filter { it.t > 0 && it.year == y }
            Triple("Y$y", rows.sumOf { it.defaultCf }, rows.sumOf { it.simCf })
        }

    private fun m(v: Double, d: Int = 2) = "$" + Fmt.n(v, d) + "M"

    private fun scenarios(f: Form): List<Block> {
        val ebitda = max(0.5, f.num("lbo-ebitda", 20.0))
        val entry = max(1.0, f.num("lbo-entry-mult", 8.0))
        val debtPct = max(0.0, min(90.0, f.num("lbo-debt-pct", 65.0)))
        val rate = max(0.0, f.num("lbo-debt-rate", 8.5))
        val years = max(2, min(10, f.num("lbo-years", 5.0).roundToInt()))
        val growth = f.num("lbo-growth", 8.0)
        val exit = max(1.0, f.num("lbo-exit-mult", 8.5))
        val tax = max(0.0, min(70.0, f.num("lbo-tax", 25.0)))
        val x = VlEngine.lbo(ebitda, entry, debtPct, rate, years, growth, exit, tax)
        val pts = listOf(Triple("Entry", x.debt0, x.equity0)) + x.rows.map { Triple("Y${it.year}", it.debt, it.equity) }
        val mults = listOf(-1.5, -0.5, 0.0, 0.5, 1.5).map { max(2.0, exit + it) }
        return listOf(
            Head("01 Leverage & Buy Out Deal Scenarios"),
            Actions(listOf(Act("lbo:base", "Base Buyout"), Act("lbo:growth", "High-Growth Case"), Act("lbo:downside", "Stress / Downside"))),
            Inputs(listOf(
                f.field("lbo-ebitda", "Entry EBITDA (\$M)", 20.0), f.field("lbo-entry-mult", "Entry Mult (x)", 8.0), f.field("lbo-debt-pct", "Debt / EV (%)", 65.0),
                f.field("lbo-debt-rate", "Debt Rate (%)", 8.5), f.field("lbo-years", "Hold (Yrs)", 5.0), f.field("lbo-growth", "EBITDA Gr. (%)", 8.0),
                f.field("lbo-exit-mult", "Exit Mult (x)", 8.5), f.field("lbo-tax", "Tax / CapEx %", 25.0),
            )),
            Kpis(listOf(
                Kpi("Entry EV", m(x.entryEv, 1)), Kpi("Initial Debt / Equity", m(x.debt0, 1) + " / " + m(x.equity0, 1)), Kpi("Exit EV", m(x.exitEv, 1)),
                Kpi("Ending Net Debt", m(x.endDebt, 1)), Kpi("Sponsor MOIC", Fmt.n(x.moic) + "x", tone = Tone.GOOD), Kpi("Equity IRR", Fmt.pct(x.irr, 1), tone = Tone.ACCENT),
            )),
            Head("02 Capital Structure De-Leveraging", "Remaining debt and sponsor equity (\$M), stacked."),
            Chart(ChartKind.STACKED, pts.map { it.first }, listOf(Series("Remaining Debt (\$M)", pts.map { it.second }), Series("Sponsor Equity (\$M)", pts.map { it.third }))),
            Head("IRR / MOIC Sensitivity Matrix (Exit Multiple vs. Debt %)"),
            grid(listOf("Debt % / Exit") + mults.map { Fmt.n(it, 1) + "x" }, listOf(45, 55, 65, 75).map { dp ->
                listOf(c("$dp% Debt")) + mults.map { em ->
                    val r = VlEngine.lbo(ebitda, entry, dp.toDouble(), rate, years, growth, em, tax)
                    Cell(Fmt.pct(r.irr, 1), Fmt.n(r.moic) + "x", if (r.irr >= 25) Tone.GOOD else if (r.irr >= 15) Tone.ACCENT else Tone.WARN)
                }
            }),
            Head("03 LBO Annual Cashflow & Debt Paydown Schedule (\$M)"),
            grid(listOf("Year", "EBITDA", "Interest", "Taxes & CapEx", "Cash for Debt", "Debt Paydown", "Ending Debt", "Implied Equity"), x.rows.map {
                listOf(c("Year ${it.year}"), c(m(it.ebitda)), c("(" + m(it.interest) + ")", Tone.BAD), c("(" + m(it.taxCapex) + ")", Tone.MUTED), c(m(it.cash), Tone.GOOD), c(m(it.paydown)), c(m(it.debt), Tone.WARN), c(m(it.equity), Tone.GOOD))
            }),
        )
    }

    private fun applyActs(source: String) = Actions(listOf(Act("apply:$source:i1", "Apply -> i1"), Act("apply:$source:i2", "Apply -> i2")))

    private fun pricing(f: Form, r: Rates): List<Block> {
        val out = mutableListOf<Block>()
        out += Head("01 Capital Pricing Summary", "Send a calculated rate (i) to Cashflow Simulation.")
        out += Inputs(listOf(f.toggle("rl-auto-switch", "Jump to Cashflow Simulation on Apply", false)))
        out += grid(listOf("Model", "Rate", "Default", "Simulation 1"),
            listOf("Gov Bond MARR" to "marr", "CAPM (Ke)" to "capm", "Fisher Nominal" to "fisher", "Build-Up Rate" to "buildup", "Implied (Target VP)" to "implied").map { (label, src) ->
                listOf(c(label), c(Fmt.pct(r.of(src)!!), Tone.ACCENT), Cell("-> i1", action = "apply:$src:i1"), Cell("-> i2", action = "apply:$src:i2"))
            })
        out += Head("02 Minimum Attractive Rate of Return (MARR)", "Risk-free sovereign yield floor (from Market Values) plus risk and liquidity hurdle spreads.")
        out += Inputs(listOf(
            f.choice("marr-method", "Method", "additive", listOf("additive" to "Additive: Rf + spreads", "compound" to "Compound: product (1+r) - 1")),
            f.field("marr-rf", "Risk-Free Yield (Rf %)", r.rf5), f.field("marr-risk", "Project / Credit Risk (%)", 1.5),
            f.field("marr-liq", "Illiquidity / Size (%)", 0.5), f.field("marr-inf", "Inflation Buffer (%)", 0.0),
        ))
        out += Kpis(listOf(Kpi("Calculated MARR Hurdle", Fmt.pct(r.marr), "Implied Default VP: " + Fmt.usd(VlEngine.annuityPv(r.cf, r.marr, r.months), 0), Tone.ACCENT)))
        out += applyActs("marr")
        out += Head("03 CAPM (Ke)", "Ke = Rf + beta x ERP + Country Risk. Drives the Cashflow Simulation CAPM Auto-Link.")
        out += Inputs(listOf(
            f.choice("capm-beta-preset", "Beta preset", "1.15", listOf("1.15" to "Tech / Growth 1.15", "0.65" to "Utilities / Defensive 0.65", "1.00" to "Broad Market 1.00", "1.45" to "High-Beta Cyclical 1.45")),
            f.field("capm-rf", "Rf (%)", r.rf5), f.field("capm-beta", "Beta", 1.15), f.field("capm-erp", "ERP (%)", r.erp), f.field("capm-crp", "Country Risk (%)", r.crp),
        ))
        out += Kpis(listOf(Kpi("CAPM Ke", Fmt.pct(r.capm), "(Sim 1 = " + Fmt.pct(max(0.0, r.capm - 2)) + ")", Tone.ACCENT)))
        out += applyActs("capm")
        out += Head("Fisher Equation", "Exact: (1 + r_real)(1 + inflation) - 1, plus the real-rate deflator of the active i1 and i2.")
        out += Inputs(listOf(f.field("fisher-real", "Target Real Return (%)", 3.0), f.field("fisher-inf", "Expected Inflation (%)", r.inflation)))
        out += Kpis(listOf(
            Kpi("Real i1 / Real i2", Fmt.pct(VlEngine.deflate(r.i1, r.inflation)) + " / " + Fmt.pct(VlEngine.deflate(r.i2, r.inflation))),
            Kpi("Nominal Fisher i", Fmt.pct(r.fisher), tone = Tone.ACCENT),
        ))
        out += applyActs("fisher")
        out += Head("Build-Up Method (SME / Private / Real Estate)", "i = Rf + Equity Risk + Size + Company/Asset Risk + Illiquidity")
        out += Inputs(listOf(f.field("bu-rf", "Rf (%)", r.rf5), f.field("bu-erp", "ERP (%)", r.erp), f.field("bu-size", "Size (%)", 2.0), f.field("bu-spec", "Specific (%)", 2.0), f.field("bu-liq", "Illiq (%)", 1.0)))
        out += Kpis(listOf(Kpi("Build-Up Rate", Fmt.pct(r.buildup), tone = Tone.ACCENT)))
        out += applyActs("buildup")
        out += Head("Implied Rate (Target VP Solver) & APR to EAR", "Reverse-solve the discount rate from a lump-sum offer, or convert APR to EAR.")
        out += Inputs(listOf(
            f.field("implied-target-vp", "Target Lump-Sum VP ($)", 54299.0), f.field("conv-apr", "Nominal APR (%)", 7.0),
            f.choice("conv-freq", "Compounding", "12", listOf("12" to "Monthly (12)", "4" to "Quarterly (4)", "2" to "Semi-Ann (2)", "365" to "Daily (365)")),
        ))
        out += Kpis(listOf(Kpi("Implied i", Fmt.pct(r.implied), tone = Tone.ACCENT), Kpi("EAR / Mo", Fmt.pct(r.ear) + " / " + Fmt.pct(r.apr / 12, 3))))
        out += applyActs("implied")
        out += applyActs("ear")
        return out
    }

    private fun marketValues(f: Form, r: Rates, md: Market): List<Block> {
        val s = r.curve ?: return listOf(Note("Market data not loaded yet (runtime dataset pricing-market).", Tone.WARN))
        val spread = if (s.bonds.size >= 3) s.bonds[s.bonds.size - 2].yld - s.bonds[1].yld else 0.0
        return listOf(
            Head("01 Government Bond Yields", "${s.name}. ${s.asOf}. Tap a maturity to sync Rf across MARR, CAPM and Build-Up."),
            Inputs(listOf(f.choice("select-bond-market", "Market", "US", md.sovereign.map { it.code to it.name }))),
            Actions(listOf(Act("btn-reset-bonds", "Reset Curve"))),
            Kpis(s.bonds.mapIndexed { i, b -> Kpi(b.tenor, Fmt.pct(b.yld), if (i == r.bondIdx) "ACTIVE Rf" else "", if (i == r.bondIdx) Tone.GOOD else Tone.PLAIN, "bond:$i") }),
            Chart(ChartKind.LINES, s.bonds.map { it.tenor }, listOf(Series("Sovereign Yield Curve (%)", s.bonds.map { it.yld }))),
            Note("10Y-2Y Slope: " + Fmt.signedPct(spread)),
            Head("02 Regional Market Risk Premia & Inflation Benchmarks", "Load applies the row to CAPM."),
            grid(listOf("Market", "5Y Rf", "ERP", "CRP", "Exp. inflation", "Action"), md.benchmarks.map {
                listOf(c(it.name), c(Fmt.pct(it.rf), Tone.GOOD), c(Fmt.pct(it.erp)), c(Fmt.pct(it.crp), Tone.WARN), c(Fmt.pct(it.inf)), Cell("Load", action = "mkt:${it.code}"))
            }),
            Head("Corporate Credit Spreads & Implied Debt Cost (Kd)", "Syncs directly to Business WACC."),
            grid(listOf("Rating Tier", "Spread (bps)", "Pre-Tax Kd", "After-Tax Kd", "Sync"), md.spreads.map {
                val kd = r.marrRf + it.bps / 100
                listOf(c(it.rating), c("+" + Fmt.plain(it.bps), Tone.MUTED), c(Fmt.pct(kd), Tone.ACCENT), c(Fmt.pct(kd * (1 - r.tax / 100)), Tone.GOOD), Cell("-> WACC Kd", action = "kd:${Fmt.plain(round2(kd))}"))
            }),
        )
    }

    private fun k(v: Double) = (if (v < 0) "-" else "") + "$" + Fmt.n(abs(v), 1) + "k"

    private class Biz(f: Form, r: Rates) {
        val invest = max(0.0, f.num("biz-capex0", 500.0))
        val revenue = max(1.0, f.num("biz-rev1", 600.0))
        val growth = f.num("biz-growth", 15.0) / 100
        val margin = f.num("biz-margin", 28.0) / 100
        val tax = max(0.0, min(60.0, f.num("biz-tax", 25.0))) / 100
        val capexPct = max(0.0, f.num("biz-capex-pct", 5.0)) / 100
        val rate = max(0.1, f.num("biz-rate", round2(r.wacc.wacc))) / 100
        val years = max(3, min(15, f.num("biz-years", 5.0).roundToInt()))
    }

    private fun bizCashflow(f: Form, r: Rates): List<Block> {
        val b = Biz(f, r)
        val d = VlEngine.dcf(b.invest, b.revenue, b.growth, b.margin, b.tax, b.capexPct, b.rate, b.years)
        val labels = listOf("Y0") + d.rows.map { "Y${it.year}" }
        return listOf(
            Head("01 Operating Assumptions & DCF Valuation"),
            Actions(listOf(Act("btn-biz-sync-wacc", "Use WACC"), Act("btn-biz-sync-capm", "Use CAPM"))),
            Inputs(listOf(
                f.field("biz-capex0", "Init. Invest (\$k)", 500.0), f.field("biz-rev1", "Yr 1 Revenue (\$k)", 600.0), f.field("biz-growth", "Rev Growth (%)", 15.0),
                f.field("biz-margin", "EBITDA Margin (%)", 28.0), f.field("biz-tax", "Tax Rate (%)", 25.0), f.field("biz-capex-pct", "CapEx (% Rev)", 5.0),
                f.field("biz-rate", "Discount i (%)", round2(r.wacc.wacc)), f.field("biz-years", "Horizon (Yrs)", 5.0),
            )),
            Kpis(listOf(
                Kpi("Project NPV", k(d.npv), tone = if (d.npv >= 0) Tone.GOOD else Tone.BAD), Kpi("PV of Operating FCF", k(d.pvOps)),
                Kpi("Project IRR", if (d.irr.isFinite()) Fmt.pct(d.irr, 1) else "N/A", tone = Tone.ACCENT),
                Kpi("Simple Payback", d.payback?.let { Fmt.n(it, 1) + " yrs" } ?: ">${b.years} yrs"), Kpi("Cumulative FCF", k(d.cumFcf)),
            )),
            Head("02 Annual Revenue, EBITDA & Unlevered FCF (\$k)"),
            Chart(ChartKind.BARS, d.rows.map { "Y${it.year}" }, listOf(Series("Revenue", d.rows.map { it.revenue }), Series("EBITDA", d.rows.map { it.ebitda }), Series("Free Cash Flow", d.rows.map { it.fcf }))),
            Head("Cumulative Free Cash Flow & Discounted Payback (\$k)"),
            Chart(ChartKind.LINES, labels, listOf(Series("Cumulative FCF", listOf(-b.invest) + d.rows.map { it.cumFcf }), Series("Cumulative PV (NPV Curve)", listOf(-b.invest) + d.rows.map { it.cumPv })), ref = 0.0, refLabel = "\$0k"),
            Head("03 Business Operating Cashflow Schedule (\$k)"),
            grid(listOf("Period", "Revenue", "EBITDA", "Taxes", "CapEx", "Free Cash Flow", "DF", "PV of FCF", "Cum. PV"),
                listOf(listOf(c("Year 0 (Init)"), c("—"), c("—"), c("—"), c("(" + k(b.invest) + ")", Tone.BAD), c(k(-b.invest), Tone.BAD), c("1.000"), c(k(-b.invest), Tone.BAD), c(k(-b.invest), Tone.BAD))) +
                    d.rows.map {
                        listOf(c("Year ${it.year}"), c(k(it.revenue)), c(k(it.ebitda)), c("(" + k(it.taxes) + ")", Tone.BAD), c("(" + k(it.capex) + ")"),
                            c(k(it.fcf), Tone.GOOD), c(Fmt.n(it.df, 3), Tone.MUTED), c(k(it.pv), Tone.ACCENT), c(k(it.cumPv), if (it.cumPv >= 0) Tone.GOOD else Tone.WARN))
                    }),
        )
    }

    private fun statements(f: Form, r: Rates): List<Block> {
        val b = Biz(f, r)
        val cols = VlEngine.statement(b.revenue, b.growth, b.margin, b.tax, b.capexPct, b.years, VlEngine.PROFILES[f.str("biz-mockup-profile", "saas")] ?: VlEngine.PROFILES.getValue("saas"))
        fun sum(key: String) = cols.sumOf { it.getValue(key) }
        val revenue = sum("totalRev").takeIf { it != 0.0 } ?: 1.0
        val ebt = sum("ebt")
        fun cell(v: Double) = if (v < -0.04) "($" + Fmt.n(abs(v), 1) + "k)" else "$" + Fmt.n(v, 1) + "k"
        return listOf(
            Head("01 Income, Tax Costs & Tax Gains Overview", "Live-synced to the Business Cashflow horizon, growth, margin and tax rate."),
            Inputs(listOf(f.choice("biz-mockup-profile", "Mockup Profile", "saas", listOf("saas" to "SaaS / Tech", "manufacturing" to "Manufacturing", "retail" to "Retail & Hospitality")))),
            Kpis(listOf(
                Kpi("Total Operating Income", k(revenue)), Kpi("Statutory Tax Cost", "(" + k(abs(sum("statTax"))) + ")", tone = Tone.BAD),
                Kpi("Total Tax Gains (Shields)", "+" + k(sum("gainDa") + sum("gainInt") + sum("gainRd")), tone = Tone.GOOD),
                Kpi("Effective Tax Rate", Fmt.pct(if (ebt > 0) abs(sum("netTax")) / ebt * 100 else 0.0, 1)), Kpi("Cumulative Net Income", k(sum("netIncome")), tone = Tone.ACCENT),
            )),
            Head("02 Vertical Financial Statement (\$k)", "Income, tax costs, tax gains and cashflow bridge."),
            grid(listOf("Line Item") + (1..b.years).map { "Year $it" } + listOf("Total", "% Income"), VlEngine.LINES.map { (label, key) ->
                val tone = if (key in setOf("cogs", "opex", "statTax", "capex")) Tone.BAD else if (key.startsWith("gain") || key == "netIncome") Tone.GOOD else if (key == "interest" || key == "netTax") Tone.WARN else if (key in setOf("totalRev", "ebitda", "fcf")) Tone.ACCENT else Tone.PLAIN
                listOf(c(label, tone)) + cols.map { c(cell(it.getValue(key)), tone) } + listOf(c(cell(sum(key)), tone), c(Fmt.pct(sum(key) / revenue * 100, 1)))
            }),
        )
    }

    private fun waccPage(f: Form, r: Rates): List<Block> {
        val cap = f.str("wacc-mode", "capital") == "capital"
        val w = r.wacc
        return listOf(
            Head("01 WACC Calculator", "WACC = (E/V) Ke + (D/V) Kd (1 - Tc) + (P/V) Kp"),
            Inputs(listOf(f.toggle("wacc-link-capm", "Auto-Link Ke from CAPM", true))),
            Actions(listOf(Act("btn-wacc-cap", "Capital (\$M)", cap), Act("btn-wacc-wt", "Weights (%)", !cap))),
            Inputs(listOf(
                f.field("wacc-e", if (cap) "Equity Value (\$M)" else "Equity Weight (%)", 70.0),
                Field("wacc-ke", "Cost of Equity Ke (%)", if (f.bool("wacc-link-capm", true)) Fmt.plain(r.ke) else f.values["wacc-ke"] ?: Fmt.plain(r.ke)),
                f.field("wacc-d", if (cap) "Debt Value (\$M)" else "Debt Weight (%)", 30.0), f.field("wacc-kd", "Pre-Tax Debt Kd (%)", 5.8),
                f.field("wacc-tax", "Corp. Tax Rate Tc (%)", 25.0), f.field("wacc-p", if (cap) "Preferred (\$M)" else "Preferred Weight (%)", 0.0),
                f.field("wacc-kp", "Preferred Cost Kp (%)", 7.5),
            )),
            Kpis(listOf(
                Kpi("After-Tax Debt Kd(1-T)", Fmt.pct(w.kdAfter)), Kpi("Calculated WACC", Fmt.pct(w.wacc), tone = Tone.ACCENT),
                Kpi("Weights", "E ${Fmt.pct(w.we * 100, 1)} / D ${Fmt.pct(w.wd * 100, 1)} / P ${Fmt.pct(w.wp * 100, 1)}"),
            )),
            Chart(ChartKind.HBARS, listOf("Equity", "Debt", "Preferred"), listOf(Series("Weight %", listOf(w.we * 100, w.wd * 100, w.wp * 100)))),
            Actions(listOf(Act("btn-wacc-apply-biz", "-> Business DCF"), Act("apply:wacc:i1", "-> i1"), Act("apply:wacc:i2", "-> i2"))),
            Head("02 Capital Structure Sensitivity", "Debt/equity mix vs. WACC and tax shield, holding Ke, Kd and tax constant."),
            grid(listOf("Debt / Total Cap", "Equity Weight", "Equity Contrib.", "After-Tax Debt Contrib.", "Tax Shield Benefit", "Resulting WACC"), listOf(0, 15, 30, 45, 60, 75).map { d ->
                val wd = d / 100.0
                val active = abs(wd - w.wd) < 0.05 && w.wp < 0.01
                listOf(Cell("$d% Debt", if (active) "Active" else "", selected = active), c("${100 - d}%"), c(Fmt.pct((1 - wd) * r.ke)), c(Fmt.pct(wd * w.kdAfter)),
                    c("-" + Fmt.pct(wd * r.kd * r.tax / 100), Tone.GOOD), c(Fmt.pct((1 - wd) * r.ke + wd * w.kdAfter), Tone.ACCENT))
            }),
        )
    }

    private fun homeOptions(md: Market) = md.homes.map {
        it.code to "${it.name} (\$${Fmt.n(it.monthlyIncome, 0)}/mo, Gov ${Fmt.pct(it.govRate)}, Mtg ${Fmt.pct(it.housingRate)})"
    }

    private fun liveable(f: Form, re: Re, md: Market): List<Block> {
        val spread = re.housing - re.gov
        val govLow = re.govVp(re.minPct)
        val govHigh = re.govVp(re.maxPct)
        val govMid = re.govVp(re.midPct)
        val hsgMid = re.hsgVp(re.midPct)
        val comp = hsgMid.vp - govMid.vp
        val verdict = when {
            re.price <= re.hsgVp(re.minPct).vp -> "HIGHLY AFFORDABLE (< 30% HOUSING VP)" to Tone.GOOD
            re.price <= re.hsgVp(re.maxPct).vp -> "LIVEABLE AT HOUSING PURCHASE RATE (30%-50%)" to Tone.ACCENT
            re.price <= govHigh.vp -> "STRETCHED: WITHIN GOV BOND VP ONLY" to Tone.WARN
            else -> "OVERPRICED VS LOCAL 50% PERPETUAL VP" to Tone.BAD
        }
        fun vps(label: String, at: (Double) -> VlEngine.Vp) = listOf(
            Kpi("$label VP @ ${Fmt.n(re.minPct, 0)}% Rent", Fmt.usd(at(re.minPct).vp, 0)),
            Kpi("$label VP @ ${Fmt.n(re.midPct, 0)}% Mid", Fmt.usd(at(re.midPct).vp, 0)),
            Kpi("$label VP @ ${Fmt.n(re.maxPct, 0)}% Rent", Fmt.usd(at(re.maxPct).vp, 0)),
        )
        val steps = listOf(0.0, 0.25, 0.5, 0.75, 1.0).map { re.minPct + it * (re.maxPct - re.minPct) }
        val minR = max(0.5, min(re.gov, re.housing) - 0.75)
        val maxR = max(re.gov, re.housing) + 1.5
        val rates = listOf(minR, re.gov, (re.gov + re.housing) / 2, re.housing, maxR - 0.5, maxR).map { round2(it) }.distinct().sorted()
        return listOf(
            Head("01 Liveable Place Perpetual Valuation", "VP = Annual Net Rent / (i - g) across 30%-50% of local income, gov bond vs. housing purchase rate."),
            Inputs(listOf(f.choice("re-market-preset", "Area", "US", homeOptions(md)))),
            Actions(listOf(Act("btn-re-pull-gov", "Sync Market 10Y Bond"), Act("btn-re-goto-rent", "Edit Rent Ranges (30%-50%)"))),
            Inputs(listOf(
                f.choice("re-gov-tenor", "Sovereign Tenor", "3", listOf("2" to "5Y Sovereign Note", "3" to "10Y Benchmark Bond", "4" to "30Y Long Gov Bond")),
                f.field("re-gov-rate", "Gov Yield (%)", re.gov, 0.5, 20.0), f.field("re-perp-growth", "Growth g%", 0.0), f.field("re-opex-haircut", "OpEx %", 0.0),
                f.field("re-housing-rate", "Housing i (%)", re.housing, 1.0, 25.0), f.field("re-market-price", "Avg Market Price ($)", re.price),
            )),
            Kpis(listOf(
                Kpi("Gov Bond Benchmark", "Mult: ${Fmt.n(100 / max(0.25, re.gov - re.growth))}x Annual Rent"),
                Kpi("Housing Purchase Rate", "Mult: ${Fmt.n(100 / max(0.25, re.housing - re.growth))}x Annual Rent"),
                Kpi("Monthly Rent Band", Fmt.usd(re.rent(re.minPct), 0) + " - " + Fmt.usd(re.rent(re.maxPct), 0)),
                Kpi("Annual Net Rent", Fmt.compact(govLow.netAnnual) + " - " + Fmt.compact(govHigh.netAnnual)),
                Kpi("Mortgage Spread", Fmt.signedPct(spread) + " (" + Fmt.signed(spread * 100, 0) + " bps)"),
            ) + vps("Gov", re::govVp) + vps("Housing", re::hsgVp) + listOf(
                Kpi("Area Avg Income", Fmt.usd(re.monthly, 0) + "/mo (" + Fmt.compact(re.monthly * 12) + "/yr)"),
                Kpi("Financing Compression (Mid)", (if (comp >= 0) "+" else "") + Fmt.usd(comp, 0) + " (" + Fmt.signedPct(if (govMid.vp > 0) comp / govMid.vp * 100 else 0.0, 1) + ")"),
                Kpi("30Y Mortgage PV Band", Fmt.compact(re.loan30(govLow.netMonthly)) + " - " + Fmt.compact(re.loan30(govHigh.netMonthly))),
                Kpi("Market Price Verdict", verdict.first, tone = verdict.second),
            )),
            Head("Perpetual Liveable VP Across Rent Range", "Gov bond vs. housing rate; the line is the average market asking price."),
            Chart(ChartKind.BARS, steps.map { Fmt.pct(it, 1) + " (" + Fmt.compact(re.rent(it)) + ")" },
                listOf(Series("Perpetual VP @ Gov Bond", steps.map { re.govVp(it).vp }), Series("Perpetual VP @ Housing Purchase Rate", steps.map { re.hsgVp(it).vp })),
                ref = re.price, refLabel = "Market: " + Fmt.compact(re.price)),
            Head("Perpetual VP Matrix: Discount Rate (i) vs. Rent Share", "Green >= market asking price. Tap a cell to set the Housing Purchase Rate."),
            grid(listOf("Rent % / Rate i") + rates.map { Fmt.pct(it) + if (abs(it - re.gov) < 0.02) " GOV" else if (abs(it - re.housing) < 0.02) " HOUSING" else "" }, listOf(30, 35, 40, 45, 50).map { pct ->
                val mo = re.rent(pct.toDouble())
                listOf(c("$pct% (" + Fmt.usd(mo, 0) + ")")) + rates.map { x ->
                    val vp = VlEngine.perpetual(mo, x, re.growth, re.opex).vp
                    Cell(Fmt.compact(vp), tone = if (vp >= re.price) Tone.GOOD else Tone.BAD, action = "rehsg:${Fmt.plain(x)}", selected = abs(x - re.housing) < 0.02 || abs(x - re.gov) < 0.02)
                }
            }),
            Head("03 Liveable Perpetual Valuation Schedule", "Perpetuity: VP = Annual Net Rent / (i - g). Rows outside the active band are dimmed."),
            grid(listOf("Rent % of Income", "Monthly Gross Rent", "Annual Net Rent", "Perpetual VP @ Gov Bond", "Perpetual VP @ Housing Rate", "Rate Spread Drag (delta VP)", "Housing VP vs. Market Price"),
                listOf(30.0, 32.5, 35.0, 37.5, 40.0, 42.5, 45.0, 47.5, 50.0).map { pct ->
                    val g = re.govVp(pct)
                    val h = re.hsgVp(pct)
                    val diff = h.vp - re.price
                    val band = pct >= re.minPct - 0.01 && pct <= re.maxPct + 0.01
                    val t = if (band) Tone.PLAIN else Tone.MUTED
                    listOf(c(Fmt.pct(pct, 1) + " of Avg Income", t), c(Fmt.usd(re.rent(pct), 0) + "/mo", t), c(Fmt.usd(g.netAnnual, 0) + "/yr", t), c(Fmt.usd(g.vp, 0), if (band) Tone.GOOD else t),
                        c(Fmt.usd(h.vp, 0), if (band) Tone.ACCENT else t), c((if (h.vp >= g.vp) "+" else "") + Fmt.usd(h.vp - g.vp, 0), Tone.BAD),
                        c((if (diff >= 0) "+" else "") + Fmt.usd(diff, 0), if (diff >= 0) Tone.GOOD else Tone.WARN))
                }),
        )
    }

    private fun rent(f: Form, re: Re, md: Market): List<Block> {
        val shares = listOf(20, 25, 30, 35, 40, 45, 50, 55, 60)
        fun tier(p: Int) = when { p < 30 -> "Conservative (<30%)"; p == 30 -> "30% Standard Floor"; p <= 40 -> "Moderate Liveable"; p < 50 -> "Upper-Mid Stretch"; p == 50 -> "50% Max Liveable Cap"; else -> "Cost-Burdened (>50%)" }
        fun active(p: Int) = p >= re.minPct && p <= re.maxPct
        return listOf(
            Head("01 Area Average Income & Liveable Rent Ranges", "30% to 50% of average income, synced to Liveable Perpetual VP."),
            Inputs(listOf(f.choice("re-market-preset", "Area", "US", homeOptions(md)))),
            Actions(listOf(Act("btn-re-reset-3050", "Reset 30%-50% Band"), Act("btn-re-goto-liveable", "View Liveable Perpetual VP"))),
            Inputs(listOf(
                f.field("re-income-monthly", "Area Avg Monthly Income ($)", re.income), f.field("re-income-annual", "Area Avg Annual Income ($)", re.income * 12),
                f.field("re-earners", "Earners / Household Mult (x)", 1.0), f.field("re-rent-min-pct", "Min Rent Share (%)", 30.0, 15.0, 55.0), f.field("re-rent-max-pct", "Max Rent Share (%)", 50.0, 25.0, 70.0),
            )),
            Kpis(listOf(
                Kpi("Household Monthly Inc.", Fmt.usd(re.monthly, 0) + "/mo"),
                Kpi("Lower Rent (${Fmt.n(re.minPct, 0)}%)", Fmt.usd(re.rent(re.minPct), 0) + "/mo"),
                Kpi("Midpoint Rent (${Fmt.n(re.midPct, 0)}%)", Fmt.usd(re.rent(re.midPct), 0) + "/mo"),
                Kpi("Upper Rent (${Fmt.n(re.maxPct, 0)}%)", Fmt.usd(re.rent(re.maxPct), 0) + "/mo"),
                Kpi("Residual Income Band", Fmt.usd(max(0.0, re.monthly - re.rent(re.minPct)), 0) + " -> " + Fmt.usd(max(0.0, re.monthly - re.rent(re.maxPct)), 0)),
                Kpi("Housing-Rate VP Band", Fmt.compact(re.hsgVp(re.minPct).vp) + " - " + Fmt.compact(re.hsgVp(re.maxPct).vp)),
            )),
            Head("Monthly Rent Payment vs. Residual Household Income (20% to 60% Share)", "* marks the active rent range."),
            Chart(ChartKind.STACKED, shares.map { "$it%" + if (active(it)) "*" else "" },
                listOf(Series("Rent", shares.map { re.rent(it.toDouble()) }), Series("Remaining Disposable Income", shares.map { max(0.0, re.monthly - re.rent(it.toDouble())) }))),
            Head("Area Income Brackets vs. Monthly Rent", "P25 working households through P90 high-income earners. Tap a bracket to load its income."),
            grid(listOf("Area Income Bracket", "Monthly Inc", "30% Rent", "35% Rent", "40% Rent", "45% Rent", "50% Rent"),
                listOf("P25 Entry / Service" to 0.65, "P40 Lower-Mid Area" to 0.85, "Area Average (1.0x)" to 1.0, "P75 Professional" to 1.30, "P90 Dual-Earner Top" to 1.65).map { (name, mult) ->
                    val inc = kotlin.math.round(re.income * mult)
                    listOf(Cell(name, action = "reinc:${Fmt.plain(inc)}", selected = mult == 1.0), c(Fmt.usd(inc, 0), Tone.ACCENT)) + listOf(30, 35, 40, 45, 50).map { c(Fmt.usd(inc * re.earners * it / 100, 0)) }
                }),
            Head("03 Area Rent Burden & Perpetual Property Valuation (25% to 55%)", "Standard affordability zone: 30% healthy floor to 50% upper liveable limit."),
            grid(listOf("Income Share", "Affordability Tier", "Monthly Rent", "Annual Rent", "Residual Monthly Inc.", "Gov Bond Perpetual VP", "Housing Rate Perpetual VP"),
                listOf(25, 30, 35, 40, 45, 50, 55).map { p ->
                    val mo = re.rent(p.toDouble())
                    val t = if (active(p)) Tone.PLAIN else Tone.MUTED
                    listOf(c("$p%", t), c(tier(p), if (p > 50) Tone.BAD else if (p == 50) Tone.WARN else t), c(Fmt.usd(mo, 0) + "/mo", t), c(Fmt.usd(mo * 12, 0) + "/yr", t),
                        c(Fmt.usd(max(0.0, re.monthly - mo), 0) + "/mo", t), c(Fmt.usd(re.govVp(p.toDouble()).vp, 0), Tone.GOOD), c(Fmt.usd(re.hsgVp(p.toDouble()).vp, 0), Tone.ACCENT))
                }),
        )
    }
}
