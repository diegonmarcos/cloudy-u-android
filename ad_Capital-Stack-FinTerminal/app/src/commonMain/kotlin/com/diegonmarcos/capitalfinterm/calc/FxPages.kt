package com.diegonmarcos.capitalfinterm.calc

import com.diegonmarcos.capitalfinterm.calc.Block.Actions
import com.diegonmarcos.capitalfinterm.calc.Block.Chart
import com.diegonmarcos.capitalfinterm.calc.Block.Head
import com.diegonmarcos.capitalfinterm.calc.Block.Inputs
import com.diegonmarcos.capitalfinterm.calc.Block.Kpis
import com.diegonmarcos.capitalfinterm.calc.Block.Note
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.random.Random

/** #2465 PR > FX: the seven tabs of the pricing terminal. An edited pair field is the key `fx:<pair>:<field>` over the dataset's value. */
object FxPages {
    val TABS = listOf("currencies" to "Currencies", "market" to "Market", "ppp" to "PPP", "irp" to "IRP", "beerfeer" to "BEER/FEER", "micro" to "Microstructure", "technical" to "Technical")
    private val SEGMENTS = listOf("flowReal" to "Real Money", "flowCorp" to "Corporate", "flowHf" to "Hedge Fund", "flowCb" to "Sovereign/CB")
    private val BETAS = listOf("real" to "Real rate", "prod" to "Productivity", "nfa" to "NFA", "tot" to "Terms of trade")

    fun setup(f: Form) = FxEngine.Setup(
        f.str("fx-basis", "avg1m"), f.str("fx-ppp", "absolute"), f.num("fx-tenor", 1.0), f.str("fx-composite", "balanced"),
        FxEngine.DEFAULT_BETAS.mapValues { (k, v) -> f.num("fx-beta-$k", v) },
    )

    /** The dataset's pairs with the typed edits over them. */
    fun pairs(f: Form, md: Market): List<FxPair> {
        if (f.values.keys.none { it.startsWith("fx:") }) return md.pairs
        return md.pairs.map { p ->
            val prefix = "fx:${p.id}:"
            val edits = f.values.filterKeys { it.startsWith(prefix) }
            if (edits.isEmpty()) return@map p
            val nums = p.nums + edits.mapNotNull { (k, v) -> v.toDoubleOrNull()?.let { k.removePrefix(prefix) to it } }
            val history = edits[prefix + "history"]?.split(';')?.mapNotNull { it.toDoubleOrNull() } ?: p.history
            p.copy(nums = nums, history = history)
        }
    }

    private fun num(p: FxPair, k: String) = p.nums[k] ?: 0.0
    fun price(v: Double, p: FxPair): String = Fmt.n(v, p.decimals)
    private fun input(p: FxPair, k: String, f: Form) = Cell(f.values["fx:${p.id}:$k"] ?: Fmt.plain(num(p, k)), field = "fx:${p.id}:$k")
    private fun name(p: FxPair) = Cell(p.id, if (p.brics) "BRICS" else "")
    private fun tenorText(t: Double) = if (t < 1) Fmt.plain(t * 12) + "M" else Fmt.plain(t) + "Y"
    private fun tone(v: Double) = Fmt.tone(v)

    private fun filtered(f: Form, pairs: List<FxPair>): List<FxPair> {
        val q = f.str("fx-search", "").trim().lowercase()
        val g = f.str("fx-group", "ALL")
        return pairs.filter { p ->
            (g == "ALL" || (g == "BRICS" && p.brics) || (g != "BRICS" && p.group == g)) &&
                (q.isEmpty() || "${p.id} ${p.name} ${p.cb} ${p.regime} ${if (p.brics) "brics" else ""}".lowercase().contains(q))
        }
    }

    fun page(values: Map<String, String>, md: Market): List<Block> {
        val f = Form(values)
        if (md.pairs.isEmpty()) return listOf(Note("Market data not loaded yet (runtime dataset pricing-market).", Tone.WARN))
        val tab = f.str("fx-tab", "currencies")
        val s = setup(f)
        val pairs = pairs(f, md)
        val edits = values.keys.count { it.startsWith("fx:") && !it.endsWith(":history") } + values.keys.count { it.startsWith("fx-beta-") }
        val head = mutableListOf<Block>(
            Actions(TABS.map { Act("fx-tab:${it.first}", it.second, it.first == tab) }),
            Actions(listOf(
                Act("fx-reset", "Reset" + if (edits > 0) " ($edits edited)" else ""), Act("fx-ticks", if (f.bool("fx-ticks", false)) "Pause Simulated Ticks" else "Start Simulated Ticks"),
                Act("fx-shock:1", "+1% USD shock"), Act("fx-shock:-1", "-1% USD shock"), Act("fx-csv", "Export CSV"),
            )),
            Note(if (f.bool("fx-ticks", false)) "Simulated Live Feed Active" else md.asOf + " · Editable"),
        )
        f.values["fx-drawer"]?.let { id -> pairs.firstOrNull { it.id == id }?.let { head += drawer(it, s) } }
        return head + when (tab) {
            "market" -> market(f, pairs)
            "ppp" -> ppp(f, s, pairs)
            "irp" -> irp(f, s, pairs)
            "beerfeer" -> beerFeer(f, s, pairs)
            "micro" -> micro(f, s, pairs)
            "technical" -> technical(f, md, pairs)
            else -> currencies(f, s, pairs)
        }
    }

    private val COLUMNS = listOf(
        "id" to "Pair", "value" to "Value", "deltaSpot" to "Spot", "deltaPpp" to "PPP", "deltaCip" to "CIP", "deltaUip" to "UIP", "deltaBeer" to "BEER",
        "deltaFeer" to "FEER", "deltaMicro" to "Micro", "deltaComp" to "Comp", "rangeSpanPct" to "Range",
    )

    private fun sortKey(key: String, m: FxEngine.Models): Double = when (key) {
        "value" -> m.value
        "deltaSpot" -> m.delta(m.spot)
        "deltaPpp" -> m.delta(m.ppp)
        "deltaCip" -> m.delta(m.cip)
        "deltaUip" -> m.delta(m.uip)
        "deltaBeer" -> m.delta(m.beer)
        "deltaFeer" -> m.delta(m.feer)
        "deltaMicro" -> m.delta(m.micro)
        "deltaComp" -> m.delta(m.composite)
        else -> m.delta(m.max) - m.delta(m.min)
    }

    private val BASIS = listOf("spot" to "Spot", "avg7d" to "7d av", "avg1m" to "1m av", "avg6m" to "6m av")

    private fun currencies(f: Form, s: FxEngine.Setup, pairs: List<FxPair>): List<Block> {
        val all = pairs.map { it to FxEngine.models(it, s) }
        val upside = all.maxBy { it.second.delta(it.second.composite) }
        val carry = all.maxBy { abs(it.second.rateDiffBps) }
        val flow = all.maxBy { abs(it.second.netFlow) }
        val short = BASIS.firstOrNull { it.first == s.basis }?.second ?: "1m av"
        val sort = f.str("fx-sort", "id")
        val asc = f.str("fx-dir", "asc") == "asc"
        val shown = filtered(f, pairs).map { it to FxEngine.models(it, s) }
        val sorted = if (sort == "id") shown.sortedBy { it.first.id } else shown.sortedBy { sortKey(sort, it.second) }
        val rows = if (asc) sorted else sorted.reversed()
        val counts = listOf("ALL" to pairs.size, "G10" to pairs.count { it.group == "G10" }, "BRICS" to pairs.count { it.brics }, "EM" to pairs.count { it.group == "EM" })
        val w = FxEngine.COMPOSITES[s.composite] ?: FxEngine.COMPOSITES.getValue("balanced")
        val out = mutableListOf<Block>()
        out += Inputs(listOf(
            f.choice("fx-group", "Filter", "ALL", counts.map { it.first to "${it.first} (${it.second})" }),
            Field("fx-search", "Search", f.str("fx-search", "")),
            f.choice("fx-basis", "Value", "avg1m", BASIS),
            f.choice("fx-ppp", "PPP basis", "absolute", listOf("absolute" to "Absolute", "relative" to "Relative")),
            f.choice("fx-tenor", "Tenor", "1", listOf("0.25" to "3M", "0.5" to "6M", "1" to "1Y", "2" to "2Y")),
            f.choice("fx-composite", "Composite", "balanced", FxEngine.COMPOSITES.map { it.key to it.value.first }),
        ))
        out += Kpis(listOf(
            Kpi("Active Universe", all.size.toString(), "Deltas anchored to $short"),
            Kpi("Largest Upside vs $short", upside.first.id, Fmt.signedPct(upside.second.delta(upside.second.composite), 1) + " · " + price(upside.second.value, upside.first) + " -> " + price(upside.second.composite, upside.first), Tone.GOOD, "fx-drawer:${upside.first.id}"),
            Kpi("Widest Rate Spread (IRP)", carry.first.id, Fmt.signed(carry.second.rateDiffBps.toDouble(), 0) + " bps", Tone.WARN, "fx-tab:irp"),
            Kpi("Strongest Order Flow", flow.first.id, Fmt.signed(flow.second.netFlow) + "B · " + Fmt.signed(flow.second.microBps, 0) + " bps", tone(flow.second.netFlow), "fx-tab:micro"),
        ))
        out += Actions(listOf("market" to "Spot", "ppp" to "PPP", "irp" to "CIP/UIP", "beerfeer" to "BEER/FEER", "micro" to "Micro").map { Act("fx-tab:${it.first}", it.second + " inputs") })
        val headers = COLUMNS.map { (key, label) ->
            val text = when (key) { "deltaPpp" -> "PPP(${if (s.pppMode == "absolute") "A" else "R"})"; "deltaCip" -> "CIP(${tenorText(s.tenor)})"; "deltaUip" -> "UIP(${tenorText(s.tenor)})"; else -> label }
            Cell(text + if (sort == key) (if (asc) " ▲" else " ▼") else "", action = "fx-sort:$key")
        }
        out += Block.Grid(headers, rows.map { (p, m) ->
            val span = max(0.000001, m.max - m.min)
            fun pos(v: Double) = max(0.04, min(0.96, (v - m.min) / span))
            fun model(v: Double) = Cell(price(v, p), Fmt.signedPct(m.delta(v), 1), tone(m.delta(v)))
            listOf(
                Cell(p.id, p.regime + if (p.brics) " · BRICS" else "", action = "fx-drawer:${p.id}"), Cell(price(m.value, p), short, Tone.ACCENT), model(m.spot), model(m.ppp), model(m.cip), model(m.uip),
                model(m.beer), model(m.feer), model(m.micro), model(m.composite),
                Cell(Fmt.signedPct(m.delta(m.min), 0), Fmt.signedPct(m.delta(m.max), 0), range = pos(m.value) to pos(m.composite)),
            )
        })
        if (rows.isEmpty()) out += Note("No currencies match your current filter.")
        out += Note("Weights (${w.first}): " + listOf("PPP", "CIP", "UIP", "BEER", "FEER", "Micro").mapIndexed { i, n -> "$n ${Fmt.n(w.second[i] * 100, 0)}%" }.joinToString(" · "))
        out += Head("Implied Delta vs $short (%) Across Active Filter", "Difference of each pricing model from the Value column, clamped to +/-50%.")
        fun clamp(v: Double) = max(-50.0, min(50.0, v))
        out += Chart(ChartKind.BARS, shown.map { it.first.id }, listOf(
            Series("PPP", shown.map { clamp(it.second.delta(it.second.ppp)) }), Series("CIP", shown.map { clamp(it.second.delta(it.second.cip)) }),
            Series("BEER", shown.map { clamp(it.second.delta(it.second.beer)) }), Series("Comp", shown.map { clamp(it.second.delta(it.second.composite)) }),
        ))
        return out
    }

    private fun drawer(p: FxPair, s: FxEngine.Setup): List<Block> {
        val m = FxEngine.models(p, s)
        val t = tenorText(s.tenor)
        data class Row(val name: String, val v: Double, val tab: String, val desc: String)
        val models = listOf(
            Row("PPP (${if (s.pppMode == "absolute") "Absolute" else "Relative"})", m.ppp, "ppp", if (s.pppMode == "absolute") "Basket ${Fmt.plain(num(p, "basketQuote"))} / ${Fmt.plain(num(p, "basketBase"))}" else "CPI ${Fmt.plain(num(p, "cpiBase"))}% vs ${Fmt.plain(num(p, "cpiQuote"))}%"),
            Row("CIP Forward ($t)", m.cip, "irp", "Rates ${Fmt.plain(num(p, "rateBase"))}%/${Fmt.plain(num(p, "rateQuote"))}%, Basis ${Fmt.plain(num(p, "xccyBasisBps"))}bp"),
            Row("UIP Expected ($t)", m.uip, "irp", "Unhedged + ${Fmt.plain(num(p, "riskPremBps"))}bp risk prem"),
            Row("BEER Equilibrium", m.beer, "beerfeer", "Real delta ${Fmt.signed(m.realDiff, 1)}%, NFA ${Fmt.plain(num(p, "nfaDiff"))}, ToT ${Fmt.plain(num(p, "totDiff"))}"),
            Row("FEER Equilibrium", m.feer, "beerfeer", "CA Gap ${Fmt.signed(m.caGap, 1)}% / elasticity ${Fmt.plain(num(p, "tradeElast"))}"),
            Row("Microstructure", m.micro, "micro", "Net Flow ${Fmt.signed(m.netFlow)}B x lambda ${Fmt.plain(num(p, "lambdaBps"))}bp"),
        )
        val chart = models + Row("Composite", m.composite, "", "")
        return listOf(
            Head("${p.id} · ${p.name}", "${p.cb} · ${p.regime}" + if (p.brics) " · BRICS" else ""),
            Actions(listOf(Act("fx-close", "Close detail"))),
            Kpis(listOf(
                Kpi("Current Spot", price(m.spot, p), Fmt.signedPct(num(p, "chg1m")) + " (1M)", tone(num(p, "chg1m"))),
                Kpi("Composite Fair Value", price(m.composite, p), Fmt.signedPct(m.implied(m.composite), 1) + " vs Spot", Tone.ACCENT),
                Kpi("Last 7d av", price(m.avg7d, p)), Kpi("Last 1m av", price(m.avg1m, p)), Kpi("Last 6m av", price(m.avg6m, p)),
            )),
            Head("Valuation Football Field vs Spot"),
            Chart(ChartKind.HBARS, chart.map { it.name.substringBefore(' ') }, listOf(Series("Fair value", chart.map { it.v })), base = m.spot, refLabel = "Spot"),
            grid(listOf("Model", "Inputs", "Value", "vs Spot", "Edit"), models.map {
                listOf(c(it.name), c(it.desc, Tone.MUTED), c(price(it.v, p)), c(Fmt.signedPct(m.implied(it.v), 1), tone(m.implied(it.v))), Cell("Edit ↗", action = "fx-tab:${it.tab}"))
            }),
        )
    }

    private fun market(f: Form, pairs: List<FxPair>): List<Block> {
        val free = pairs.count { it.regime == "Free Float" }
        val managed = pairs.count { it.regime == "Managed Float" }
        fun names(filter: (FxPair) -> Boolean) = pairs.filter(filter).joinToString(", ") { if (it.base == "USD") it.quote else it.base }
        return listOf(
            Kpis(listOf(
                Kpi("Free Floating", "$free pairs", names { it.regime == "Free Float" }),
                Kpi("Managed Float", "$managed pairs", names { it.regime == "Managed Float" }),
                Kpi("Pegs & Restricted", "${pairs.size - free - managed} pairs", names { it.regime != "Free Float" && it.regime != "Managed Float" }),
                Kpi("Mean Spread", Fmt.n(pairs.sumOf { num(it, "spreadPips") } / pairs.size, 1) + " pips", if (f.bool("fx-ticks", false)) "Simulated ticks active" else "Static baseline snapshot"),
            )),
            grid(listOf("Pair", "Bank", "Regime", "Spot", "Spread (pips)", "Bid / Ask", "1M Chg", "Trend"), pairs.map { p ->
                val half = num(p, "spreadPips") * num(p, "pipSize") / 2
                listOf(Cell(p.id, p.name), c(p.cb), c(p.regime), input(p, "spot", f), input(p, "spreadPips", f), c(price(num(p, "spot") - half, p) + " / " + price(num(p, "spot") + half, p)),
                    c(Fmt.signedPct(num(p, "chg1m")), tone(num(p, "chg1m"))), Cell("", tone = if (num(p, "chg1m") >= 0) Tone.GOOD else Tone.BAD, spark = p.history))
            }),
            Head("Regime notes"),
            Note("Free Float: the rate is set by the market. Managed Float: the central bank leans against moves. USD Peg: held at a fixed rate and left out of the simulated shocks. Dual / Restricted: an official and a market rate coexist under capital controls; the quote is the market rate."),
        )
    }

    private fun ppp(f: Form, s: FxEngine.Setup, pairs: List<FxPair>): List<Block> {
        val rows = pairs.map { it to FxEngine.models(it, s) }
        val chart = rows.map { it.first.id to it.second.implied(it.second.ppp) }.sortedByDescending { it.second }
        return listOf(
            Inputs(listOf(f.choice("fx-ppp", "Mode", "absolute", listOf("absolute" to "Absolute Basket", "relative" to "Relative 1Y CPI")))),
            Note("Absolute: S = P(quote) / P(base). Relative: S1 = S0 x (1 + CPI quote) / (1 + CPI base)."),
            grid(listOf("Pair", "Spot", "Base basket", "Quote basket", "CPI base", "CPI quote", "PPP abs", "PPP rel", "Active vs spot"), rows.map { (p, m) ->
                listOf(name(p), c(price(m.spot, p)), input(p, "basketBase", f), input(p, "basketQuote", f), input(p, "cpiBase", f), input(p, "cpiQuote", f),
                    c(price(m.pppAbs, p), if (s.pppMode == "absolute") Tone.ACCENT else Tone.MUTED), c(price(m.pppRel, p), if (s.pppMode == "relative") Tone.ACCENT else Tone.MUTED),
                    c(Fmt.signedPct(m.implied(m.ppp), 1), tone(m.implied(m.ppp))))
            }),
            Head("Valuation gap vs spot (%)", "Clamped to +/-75%."),
            Chart(ChartKind.HBARS, chart.map { it.first }, listOf(Series("PPP gap %", chart.map { max(-75.0, min(75.0, it.second)) }))),
        )
    }

    private val CURVE = listOf("Spot" to 0.0, "3M" to 0.25, "6M" to 0.5, "1Y" to 1.0, "18M" to 1.5, "2Y" to 2.0)

    /** The arbitrage checker's market forward: typed, else fair CIP + 0.8 % (the attachment's demo mispricing). */
    private fun arbForward(f: Form, p: FxPair, cip: Double): Double = f.num("fx-arb-fwd", round(cip * 1.008, p.decimals))
    private fun round(v: Double, d: Int): Double { val k = 10.0.pow(d); return (v * k).roundToLong() / k }

    private fun irp(f: Form, s: FxEngine.Setup, pairs: List<FxPair>): List<Block> {
        val focus = pairs.firstOrNull { it.id == f.str("fx-irp-pair", "USD/JPY") } ?: pairs.first()
        val arb = pairs.firstOrNull { it.id == f.str("fx-arb-pair", "EUR/USD") } ?: pairs.first()
        val am = FxEngine.models(arb, s)
        val notional = max(0.0, f.num("fx-arb-notional", 1_000_000.0))
        val fwd = arbForward(f, arb, am.cip)
        val a = FxEngine.arbitrage(arb, am.cip, fwd, notional) { price(it, arb) }
        val options = pairs.map { it.id to it.id }
        return listOf(
            Inputs(listOf(f.choice("fx-tenor", "Tenor", "1", listOf("0.25" to "3M", "0.5" to "6M", "1" to "1Y", "2" to "2Y")))),
            Note("CIP: F = S x ((1 + r quote + basis) / (1 + r base))^T. UIP: E[S] = S x ((1 + r quote - risk premium) / (1 + r base))^T."),
            grid(listOf("Pair", "Spot", "r base", "r quote", "Spread (bps)", "Basis (bps)", "CIP fwd", "Fwd pts", "UIP"), pairs.map { p ->
                val m = FxEngine.models(p, s)
                listOf(name(p), c(price(m.spot, p)), input(p, "rateBase", f), input(p, "rateQuote", f), c(Fmt.signed(m.rateDiffBps.toDouble(), 0), tone(m.rateDiffBps.toDouble())),
                    input(p, "xccyBasisBps", f), c(price(m.cip, p), Tone.WARN), c(Fmt.signed(m.fwdPts, 1), Tone.MUTED), c(price(m.uip, p), Tone.ACCENT))
            }),
            Head("CIP vs UIP curve"),
            Inputs(listOf(f.choice("fx-irp-pair", "Curve pair", "USD/JPY", options))),
            Chart(ChartKind.LINES, CURVE.map { it.first }, listOf(
                Series("CIP Forward", CURVE.map { FxEngine.covered(num(focus, "spot"), num(focus, "rateQuote"), num(focus, "rateBase"), num(focus, "xccyBasisBps"), it.second) }),
                Series("UIP", CURVE.map { FxEngine.uncovered(num(focus, "spot"), num(focus, "rateQuote"), num(focus, "rateBase"), num(focus, "riskPremBps"), it.second) }),
            )),
            Head("Arbitrage checker (${tenorText(s.tenor)})"),
            Inputs(listOf(f.choice("fx-arb-pair", "Pair", "EUR/USD", options), f.field("fx-arb-notional", "Notional", 1_000_000.0), f.field("fx-arb-fwd", "Market forward", fwd))),
            Actions(listOf(Act("fx-arb:0.015", "+1.5%"), Act("fx-arb:-0.015", "-1.5%"))),
            Kpis(listOf(Kpi("Fair CIP", price(am.cip, arb)), Kpi("Result", a.verdict, a.strategy, if (abs(a.gapBps) < 5) Tone.MUTED else if (a.gapBps > 0) Tone.GOOD else Tone.WARN),
                Kpi("Est. Risk-Free Gross Profit", Fmt.n(a.profit, 0) + " " + arb.base, tone = Tone.GOOD))),
        )
    }

    private fun beerFeer(f: Form, s: FxEngine.Setup, pairs: List<FxPair>): List<Block> {
        val beer = f.str("fx-bf-view", "beer") == "beer"
        val focus = pairs.firstOrNull { it.id == f.str("fx-beer-pair", "EUR/USD") } ?: pairs.first()
        val m = FxEngine.models(focus, s)
        val steps = listOf(m.cReal, m.cProd, m.cNfa, m.cTot).map { m.spot * it }
        val lo = mutableListOf(0.0)
        val hi = mutableListOf(m.spot)
        var acc = m.spot
        for (d in steps) { lo += min(acc, acc + d); hi += max(acc, acc + d); acc += d }
        lo += 0.0
        hi += m.beer
        val floor = (lo.filter { it > 0 } + hi).min() * 0.98
        val grid = if (beer) grid(listOf("Pair", "Spot", "Real Rate delta (%)", "Rel. Prod delta (%)", "NFA delta (% GDP)", "ToT delta (idx)", "BEER Fair", "vs Spot"), pairs.map { p ->
            val x = FxEngine.models(p, s)
            listOf(name(p), c(price(x.spot, p)), c(Fmt.signedPct(x.realDiff), tone(x.realDiff)), input(p, "prodDiff", f), input(p, "nfaDiff", f), input(p, "totDiff", f),
                c(price(x.beer, p), Tone.ACCENT), c(Fmt.signedPct(x.implied(x.beer), 1), tone(x.implied(x.beer))))
        }) else grid(listOf("Pair", "Spot", "Actual CA Net (% GDP)", "CA Norm Net (% GDP)", "CA Gap (%)", "Trade Elast", "FEER Fair", "vs Spot"), pairs.map { p ->
            val x = FxEngine.models(p, s)
            listOf(name(p), c(price(x.spot, p)), input(p, "caActualNet", f), input(p, "caNormNet", f), c(Fmt.signedPct(x.caGap, 1), tone(x.caGap)), input(p, "tradeElast", f),
                c(price(x.feer, p), Tone.ACCENT), c(Fmt.signedPct(x.implied(x.feer), 1), tone(x.implied(x.feer))))
        })
        val top = mapOf("real" to 5.0, "prod" to 1.0, "nfa" to 0.5, "tot" to 1.0)
        return listOf(
            Head("BEER factor elasticities"),
            Inputs(BETAS.map { (k, label) -> f.field("fx-beta-$k", "$label beta", FxEngine.DEFAULT_BETAS.getValue(k), 0.0, top.getValue(k)) }),
            Actions(listOf(Act("fx-beta-reset", "Reset betas"), Act("fx-bf:beer", "BEER inputs", beer), Act("fx-bf:feer", "FEER inputs", !beer))),
            grid,
            Head("Attribution bridge", "Spot, the four BEER factors, BEER fair; bars start at ${price(floor, focus)}."),
            Inputs(listOf(f.choice("fx-beer-pair", "Pair", "EUR/USD", pairs.map { it.id to it.id }))),
            Chart(ChartKind.FLOAT, listOf("Spot", "Real Rate", "Productivity", "NFA", "Terms of Trade", "BEER Fair"),
                listOf(Series("low", lo.map { max(it, floor) }), Series("high", hi.toList())), ref = m.spot, refLabel = "Spot " + price(m.spot, focus)),
            Note(listOf("Real Rate", "Productivity", "NFA", "Terms of Trade").mapIndexed { i, n -> "$n ${Fmt.signedPct(steps[i] / m.spot * 100, 1)}" }.joinToString(" · ")),
        )
    }

    private fun micro(f: Form, s: FxEngine.Setup, pairs: List<FxPair>): List<Block> {
        val rows = pairs.map { it to FxEngine.models(it, s) }
        val tape = f.str("fx-tapelog", "").split('\n').filter { it.isNotEmpty() }.map { it.split('|') }
        val running = f.bool("fx-tape", false)
        return listOf(
            Actions(listOf(Act("fx-tape", if (running) "Pause Tape Stream" else "Start Tape Stream", running), Act("fx-ticket", "+1 Ticket"), Act("fx-zero", "Zero flows"))),
            Note(if (running) "Streaming" else "Paused"),
            grid(listOf("Pair", "Real money", "Corporate", "Hedge fund", "Sovereign/CB", "Net (\$B)", "Lambda (bps)", "Impact (bps)", "Micro price"), rows.map { (p, m) ->
                listOf(name(p), input(p, "flowReal", f), input(p, "flowCorp", f), input(p, "flowHf", f), input(p, "flowCb", f), c(Fmt.signed(m.netFlow), tone(m.netFlow)),
                    input(p, "lambdaBps", f), c(Fmt.signed(m.microBps, 0), tone(m.microBps)), c(price(m.micro, p), Tone.ACCENT))
            }),
            Head("Order flow impact (bps)"),
            Chart(ChartKind.BARS, rows.map { it.first.id }, listOf(Series("Impact bps", rows.map { it.second.microBps }))),
            Head("Order tape"),
            if (tape.isEmpty()) Note("Tap Start Tape Stream or +1 Ticket to simulate signed interbank order flow.")
            else grid(listOf("Side", "Pair", "Segment", "Size", "Impact"), tape.map { t ->
                listOf(c(t[0], if (t[0] == "BUY") Tone.GOOD else Tone.BAD), c(t[1]), c(t[2]), c("$" + t[3] + "B"), c(t[4] + "bp", if (t[4].startsWith("-")) Tone.BAD else Tone.GOOD))
            }),
        )
    }

    private fun actionTone(a: String) = if (a.endsWith("Buy")) Tone.GOOD else if (a.endsWith("Sell")) Tone.BAD else if (a.endsWith("Volatility")) Tone.WARN else Tone.MUTED

    fun techData(f: Form, md: Market, pairs: List<FxPair>): TechSnapshot {
        val id = f.str("fx-tech-pair", "EUR/USD")
        val tf = f.str("fx-tech-tf", "Daily")
        md.tech.firstOrNull { it.pair == id && it.timeframe == tf }?.let { return it }
        val p = pairs.firstOrNull { it.id == id } ?: pairs.first()
        return FxEngine.technical(p, tf, md.asOf) { price(it, p) }
    }

    private fun technical(f: Form, md: Market, pairs: List<FxPair>): List<Block> {
        val d = techData(f, md, pairs)
        val dec = pairs.firstOrNull { it.id == d.pair }?.decimals ?: 4
        val ib = d.indicators.count { it.third == "Buy" }
        val isell = d.indicators.count { it.third == "Sell" }
        val ineu = d.indicators.count { it.third == "Neutral" }
        val actions = d.averages.flatMap { listOf(it[2], it[4]) }
        val mb = actions.count { it == "Buy" }
        val ms = actions.size - mb
        val indSum = FxEngine.signal(ib, isell, ineu)
        val maSum = FxEngine.signal(mb, ms)
        val overall = FxEngine.signal(ib + mb, isell + ms, ineu)
        val classic = d.pivots.firstOrNull()
        return listOf(
            Inputs(listOf(f.choice("fx-tech-pair", "Pair", "EUR/USD", pairs.map { it.id to it.id }), f.choice("fx-tech-tf", "Timeframe", "Daily", listOf("15m", "1H", "Daily", "Weekly").map { it to it }))),
            Kpis(listOf(
                Kpi(d.pair + " quote", Fmt.n(d.price, dec), Fmt.signed(d.chgAbs, dec) + " (" + Fmt.signedPct(d.chgPct) + ") · " + d.timestamp, Fmt.tone(d.chgPct)),
                Kpi("Combined Technical Signal", overall, "Buy: ${ib + mb} · Neutral: $ineu · Sell: ${isell + ms}", actionTone(overall)),
                Kpi("Technical Indicators (12)", indSum, "Buy: $ib · Neutral: $ineu · Sell: $isell", actionTone(indSum)),
                Kpi("Moving Averages (12)", maSum, "Buy: $mb · Sell: $ms", actionTone(maSum)),
                Kpi("Classic Pivot Reference", classic?.getOrNull(4).orEmpty(), "S1 ${classic?.getOrNull(3)} · R1 ${classic?.getOrNull(5)}", Tone.ACCENT),
            )),
            Head("Technical Indicators", indSum),
            grid(listOf("Name", "Value", "Action"), d.indicators.map { listOf(c(it.first), c(it.second), c(it.third, actionTone(it.third))) }),
            Head("Moving Averages", maSum),
            grid(listOf("Period", "Simple (SMA)", "Exponential (EMA)"), d.averages.map { listOf(c(it[0]), Cell(it[1], it[2], actionTone(it[2])), Cell(it[3], it[4], actionTone(it[4]))) }),
            Head("Pivot Points", "Ref ${d.pair}: ${Fmt.n(d.price, dec)}"),
            grid(listOf("Method", "S3", "S2", "S1", "P", "R1", "R2", "R3"), d.pivots.map { row -> row.mapIndexed { i, v -> c(v, if (i == 4) Tone.ACCENT else Tone.PLAIN) } }),
        )
    }

    // ── writes ─────────────────────────────────────────────────────────────
    fun csv(f: Form, md: Market): String {
        val s = setup(f)
        val header = "Pair,Group,BRICS,Regime,Value,Spot,Spot_vs_Value_%,PPP(${s.pppMode}),CIP(${Fmt.plain(s.tenor)}Y),UIP(${Fmt.plain(s.tenor)}Y),BEER,FEER,Microstructure,Composite,Composite_vs_Value_%"
        return (listOf(header) + filtered(f, pairs(f, md)).map { p ->
            val m = FxEngine.models(p, s)
            fun x(v: Double) = Fmt.n(v, p.decimals).replace(",", "")
            listOf(p.id, p.group, if (p.brics) "Yes" else "No", p.regime, x(m.value), Fmt.plain(m.spot), Fmt.n(m.delta(m.spot)), x(m.ppp), x(m.cip), x(m.uip), x(m.beer), x(m.feer), x(m.micro), x(m.composite), Fmt.n(m.delta(m.composite))).joinToString(",")
        }).joinToString("\n")
    }

    /** A timer's step: ticks move three random unpegged spots, the tape books one ticket. */
    fun timer(values: Map<String, String>, md: Market, random: Random = Random.Default): Map<String, String> {
        var out = values
        if (Form(values).bool("fx-ticks", false)) repeat(3) {
            val p = pairs(Form(out), md).randomOrNull(random) ?: return out
            if (p.regime != "USD Peg") {
                val spot = round(num(p, "spot") * (1 + (random.nextDouble() - 0.5) * 0.0022), p.decimals)
                out = out + ("fx:${p.id}:spot" to Fmt.plain(spot)) + ("fx:${p.id}:history" to (p.history.drop(1) + spot).joinToString(";"))
            }
        }
        if (Form(values).bool("fx-tape", false)) out = ticket(out, md, random)
        return out
    }

    private fun ticket(values: Map<String, String>, md: Market, random: Random): Map<String, String> {
        val p = pairs(Form(values), md).randomOrNull(random) ?: return values
        val (field, label) = SEGMENTS.random(random)
        val side = if (random.nextDouble() > 0.48) 1 else -1
        val size = round(0.05 + random.nextDouble() * 0.45, 2)
        val line = listOf(if (side > 0) "BUY" else "SELL", p.id, label, Fmt.n(size), Fmt.n(side * size * num(p, "lambdaBps"), 1).replace(",", "")).joinToString("|")
        val log = (listOf(line) + values["fx-tapelog"].orEmpty().split('\n').filter { it.isNotEmpty() }).take(25)
        return values + ("fx:${p.id}:$field" to Fmt.plain(round(num(p, field) + side * size, 2))) + ("fx-tapelog" to log.joinToString("\n"))
    }

    fun act(values: Map<String, String>, action: String, md: Market, random: Random = Random.Default): Map<String, String> {
        val f = Form(values)
        val p = action.split(':', limit = 2)
        val arg = p.getOrElse(1) { "" }
        fun edits(v: Map<String, String>) = v.filterKeys { !it.startsWith("fx:") && !it.startsWith("fx-beta-") }
        return when (p[0]) {
            "fx-tab" -> values - "fx-drawer" + ("fx-tab" to arg)
            "fx-drawer" -> values + ("fx-drawer" to arg)
            "fx-close" -> values - "fx-drawer"
            "fx-sort" -> if (f.str("fx-sort", "id") == arg) values + ("fx-dir" to if (f.str("fx-dir", "asc") == "asc") "desc" else "asc")
                else values + ("fx-sort" to arg) + ("fx-dir" to if (arg == "id") "asc" else "desc")
            "fx-reset" -> edits(values) - "fx-tapelog" + (Calc.MESSAGE to "All ${md.pairs.size} pairs & model parameters reset to the ${md.asOf} baseline")
            "fx-ticks" -> values + ("fx-ticks" to (!f.bool("fx-ticks", false)).toString())
            "fx-tape" -> { val on = !f.bool("fx-tape", false); (if (on) ticket(values, md, random) else values) + ("fx-tape" to on.toString()) }
            "fx-ticket" -> ticket(values, md, random)
            "fx-zero" -> values + md.pairs.flatMap { pair -> SEGMENTS.map { "fx:${pair.id}:${it.first}" to "0" } } + (Calc.MESSAGE to "All desk order flows zeroed")
            "fx-shock" -> {
                val pct = arg.toDouble()
                values + pairs(f, md).filter { it.regime != "USD Peg" }.map { x ->
                    "fx:${x.id}:spot" to Fmt.plain(round(num(x, "spot") * if (x.base == "USD") 1 + pct / 100 else 1 - pct / 100, x.decimals))
                } + (Calc.MESSAGE to "Applied ${Fmt.signed(pct, 0)}% broad USD spot shock (excluding USD pegs)")
            }
            "fx-arb" -> {
                val pairs = pairs(f, md)
                val x = pairs.firstOrNull { it.id == f.str("fx-arb-pair", "EUR/USD") } ?: return values
                values + ("fx-arb-fwd" to Fmt.plain(round(FxEngine.models(x, setup(f)).cip * (1 + arg.toDouble()), x.decimals)))
            }
            "fx-beta-reset" -> values.filterKeys { !it.startsWith("fx-beta-") } + (Calc.MESSAGE to "BEER factor elasticities reset")
            "fx-bf" -> values + ("fx-bf-view" to arg)
            "fx-csv" -> values + (Calc.EXPORT to csv(f, md)) + (Calc.EXPORT_NAME to "fx_pricing_matrix_${f.str("fx-group", "ALL").lowercase()}.csv")
            else -> values
        }
    }
}
