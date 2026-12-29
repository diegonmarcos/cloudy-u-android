package com.diegonmarcos.capitalfinterm.calc

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** #2465 the FX multi-model pricing terminal's engine (4___ASSETS___/2465). Rates and CPI in %, spreads in bps, flows in $bn. */
object FxEngine {
    val DEFAULT_BETAS = mapOf("real" to 2.0, "prod" to 0.25, "nfa" to 0.16, "tot" to 0.30)

    /** ppp, cip, uip, beer, feer, micro. */
    val COMPOSITES = mapOf(
        "balanced" to Pair("Balanced", listOf(0.20, 0.15, 0.10, 0.25, 0.20, 0.10)),
        "equal" to Pair("Equal Weight", List(6) { 1.0 / 6 }),
        "macro" to Pair("Macro-Heavy", listOf(0.30, 0.05, 0.05, 0.30, 0.25, 0.05)),
        "short" to Pair("Short-Term", listOf(0.05, 0.25, 0.20, 0.10, 0.05, 0.35)),
    )

    data class Setup(
        val basis: String = "avg1m", val pppMode: String = "absolute", val tenor: Double = 1.0, val composite: String = "balanced",
        val betas: Map<String, Double> = DEFAULT_BETAS,
    )

    data class Models(
        val spot: Double, val avg7d: Double, val avg1m: Double, val avg6m: Double, val value: Double, val pppAbs: Double, val pppRel: Double, val ppp: Double,
        val cip: Double, val uip: Double, val rateDiffBps: Int, val fwdPts: Double, val realDiff: Double, val beer: Double, val cReal: Double, val cProd: Double,
        val cNfa: Double, val cTot: Double, val caGap: Double, val feer: Double, val netFlow: Double, val microBps: Double, val micro: Double, val composite: Double,
        val min: Double, val max: Double,
    ) {
        fun implied(v: Double) = (v - spot) / spot * 100
        fun delta(v: Double) = max(0.00001, value).let { (v - it) / it * 100 }
    }

    fun covered(spot: Double, rateQuote: Double, rateBase: Double, basisBps: Double, t: Double): Double =
        spot * ((1 + rateQuote / 100 + basisBps / 10000) / (1 + rateBase / 100)).pow(t)

    fun uncovered(spot: Double, rateQuote: Double, rateBase: Double, riskPremBps: Double, t: Double): Double =
        spot * ((1 + rateQuote / 100 - riskPremBps / 10000) / (1 + rateBase / 100)).pow(t)

    fun relativePpp(spot: Double, cpiQuote: Double, cpiBase: Double): Double = spot * (1 + cpiQuote / 100) / (1 + cpiBase / 100)

    fun models(p: FxPair, s: Setup): Models {
        fun n(k: String) = p.nums[k] ?: 0.0
        val spot = max(0.00001, p.nums["spot"] ?: 1.0)
        val hist = p.history.ifEmpty { listOf(spot) }
        val avg7d = hist.takeLast(3).average()
        val avg1m = hist.average()
        val avg6m = n("avg6m").takeIf { it != 0.0 } ?: avg1m
        val value = when (s.basis) { "spot" -> spot; "avg7d" -> avg7d; "avg6m" -> avg6m; else -> avg1m }
        val pppAbs = n("basketQuote") / max(0.0001, n("basketBase"))
        val pppRel = relativePpp(spot, n("cpiQuote"), n("cpiBase"))
        val ppp = if (s.pppMode == "absolute") pppAbs else pppRel
        val cip = covered(spot, n("rateQuote"), n("rateBase"), n("xccyBasisBps"), s.tenor)
        val uip = uncovered(spot, n("rateQuote"), n("rateBase"), n("riskPremBps"), s.tenor)
        val realDiff = (n("rateBase") - n("cpiBase")) - (n("rateQuote") - n("cpiQuote"))
        val cReal = realDiff * s.betas.getValue("real") / 100
        val cProd = n("prodDiff") / 10 * s.betas.getValue("prod") / 100 * 10
        val cNfa = n("nfaDiff") / 10 * s.betas.getValue("nfa") / 100 * 10
        val cTot = n("totDiff") / 10 * s.betas.getValue("tot") / 100 * 10
        val beer = spot * (1 + max(-0.55, min(0.85, cReal + cProd + cNfa + cTot)))
        val caGap = n("caActualNet") - n("caNormNet")
        val feer = spot * (1 + max(-0.55, min(0.85, caGap / (100 * max(0.08, n("tradeElast"))))))
        val netFlow = n("flowReal") + n("flowCorp") + n("flowHf") + n("flowCb")
        val microBps = netFlow * n("lambdaBps")
        val micro = spot * (1 + microBps / 10000)
        val w = (COMPOSITES[s.composite] ?: COMPOSITES.getValue("balanced")).second
        val all = listOf(ppp, cip, uip, beer, feer, micro)
        val composite = all.indices.sumOf { all[it] * w[it] }
        val ends = all + spot + value
        return Models(spot, avg7d, avg1m, avg6m, value, pppAbs, pppRel, ppp, cip, uip, ((n("rateBase") - n("rateQuote")) * 100).roundToInt(),
            (cip - spot) / (p.nums["pipSize"] ?: 0.0001), realDiff, beer, cReal, cProd, cNfa, cTot, caGap, feer, netFlow, microBps, micro, composite, ends.min(), ends.max())
    }

    fun signal(buy: Int, sell: Int, neutral: Int = 0): String {
        val total = buy + sell + neutral
        val diff = buy - sell
        return when {
            total == 0 -> "Neutral"
            diff >= total * 0.45 -> "Strong Buy"
            diff > 0 -> "Buy"
            diff <= -total * 0.45 -> "Strong Sell"
            diff < 0 -> "Sell"
            else -> "Neutral"
        }
    }

    data class Arbitrage(val gapBps: Double, val profit: Double, val verdict: String, val strategy: String)

    fun arbitrage(p: FxPair, cip: Double, marketForward: Double, notional: Double, price: (Double) -> String): Arbitrage {
        val gap = (marketForward - cip) / cip * 10000
        val profit = abs(gap / 10000) * notional
        val rb = Fmt.pct(p.nums["rateBase"] ?: 0.0)
        val rq = Fmt.pct(p.nums["rateQuote"] ?: 0.0)
        return when {
            abs(gap) < 5 -> Arbitrage(gap, profit, "No Arbitrage (At Fair CIP)", "Market forward sits within 5 bps of theoretical CIP (${price(cip)}). Transaction costs eliminate risk-free profit.")
            marketForward > cip -> Arbitrage(gap, profit, "Arbitrage Opportunity (+${Fmt.n(gap, 0)} bps)",
                "Forward is rich: Borrow ${p.quote}, buy ${p.base} Spot, invest at $rb, and lock forward sale at ${price(marketForward)}.")
            else -> Arbitrage(gap, profit, "Arbitrage Opportunity (${Fmt.n(gap, 0)} bps)",
                "Forward is cheap: Borrow ${p.base}, sell Spot into ${p.quote}, invest at $rq, and buy ${p.base} forward at ${price(marketForward)}.")
        }
    }

    /** The computed technical view of a pair without a declared snapshot (deterministic from its history, as the attachment). */
    fun technical(p: FxPair, timeframe: String, asOf: String, price: (Double) -> String): TechSnapshot {
        val s0 = p.nums["spot"] ?: 1.0
        val d = p.decimals
        val scale = when (timeframe) { "15m" -> 0.35; "1H" -> 0.65; "Weekly" -> 2.1; else -> 1.0 }
        val hist = p.history.ifEmpty { listOf(s0) }
        val hi = hist.max()
        val lo = hist.min()
        val avg = hist.average()
        val mom = (s0 - hist.first()) / max(0.00001, hist.first()) * 100 * when (timeframe) { "15m" -> 0.5; "1H" -> 0.8; "Weekly" -> 1.3; else -> 1.0 }
        val chgPct = mom * 0.28
        fun clamp(v: Double, a: Double, b: Double) = max(a, min(b, v))
        fun f(v: Double, k: Int) = Fmt.n(v, k).replace(",", "")
        fun act(v: Double, up: Double, dn: Double) = if (v > up) "Buy" else if (v < dn) "Sell" else "Neutral"
        fun sign(v: Double) = if (v > 0) "Buy" else if (v < 0) "Sell" else "Neutral"
        val fine = if (d >= 4) 4 else 3
        val rsi = clamp(50 + mom * 6.5, 18.0, 84.0)
        val stoch = clamp(50 + mom * 8.2, 10.0, 92.0)
        val stochRsi = clamp(50 + mom * 9.5, 8.0, 96.0)
        val macd = (s0 - avg) * 0.45 * scale
        val adx = clamp(22 + abs(mom) * 4.2, 12.0, 58.0)
        val will = clamp(-50 + mom * 8.0, -95.0, -5.0)
        val cci = clamp(mom * 34, -220.0, 220.0)
        val range = max(s0 * 0.0012, (hi - lo) * 0.35) * scale
        val atr = range * 0.65
        val hl = (s0 - (hi + lo) / 2) * 0.6
        val ult = clamp(50 + mom * 5.8, 22.0, 82.0)
        val roc = mom * 0.42
        val bull = (s0 - avg) * 0.55
        val indicators = listOf(
            Triple("RSI(14)", f(rsi, 3), act(rsi, 54.0, 46.0)), Triple("STOCH(9,6)", f(stoch, 3), act(stoch, 56.0, 44.0)),
            Triple("STOCHRSI(14)", f(stochRsi, 3), act(stochRsi, 54.0, 46.0)), Triple("MACD(12,26)", f(macd, fine), sign(macd)),
            Triple("ADX(14)", f(adx, 3), if (adx >= 25) (if (mom >= 0) "Buy" else "Sell") else "Neutral"), Triple("Williams %R", f(will, 3), act(will, -42.0, -58.0)),
            Triple("CCI(14)", f(cci, 4), act(cci, 40.0, -40.0)), Triple("ATR(14)", f(atr, if (d >= 4) 4 else 2), if (atr / s0 < 0.0035) "Less Volatility" else "High Volatility"),
            Triple("Highs/Lows(14)", f(hl, fine), sign(hl)), Triple("Ultimate Oscillator", f(ult, 3), act(ult, 54.0, 46.0)),
            Triple("ROC", f(roc, 3), act(roc, 0.05, -0.05)), Triple("Bull/Bear Power(13)", f(bull, fine), sign(bull)),
        )
        val trend = if (mom >= 0) 1.0 else -1.0
        val avg6 = p.nums["avg6m"] ?: avg
        val averages = listOf(Triple("MA5", -0.0005, -0.0003), Triple("MA10", -0.0012, -0.0008), Triple("MA20", -0.0024, -0.0018),
            Triple("MA50", -0.0046, -0.0035), Triple("MA100", -0.0072, -0.0056), Triple("MA200", -0.0110, -0.0085)).mapIndexed { i, (name, sm, em) ->
            val tilt = if (i == 0) -trend else trend
            val sv = s0 * (1 + sm * tilt * scale) + if (i >= 4) (avg6 - s0) * 0.35 else 0.0
            val ev = s0 * (1 + em * tilt * scale) + if (i >= 4) (avg6 - s0) * 0.25 else 0.0
            listOf(name, price(sv), if (s0 >= sv) "Buy" else "Sell", price(ev), if (s0 >= ev) "Buy" else "Sell")
        }
        val h = s0 + range * 0.55
        val l = s0 - range * 0.45
        val r = h - l
        val pc = (h + l + s0) / 3
        val pw = (h + l + 2 * s0) / 4
        val x = if (s0 >= avg) 2 * h + l + s0 else h + 2 * l + s0
        fun row(name: String, v: List<Double?>) = listOf(name) + v.map { it?.let(price) ?: "-" }
        fun std(p0: Double) = listOf(l - 2 * (h - p0), p0 - r, 2 * p0 - h, p0, 2 * p0 - l, p0 + r, h + 2 * (p0 - l))
        val pivots = listOf(
            row("Classic", std(pc)),
            row("Fibonacci", listOf(pc - r, pc - 0.618 * r, pc - 0.382 * r, pc, pc + 0.382 * r, pc + 0.618 * r, pc + r)),
            row("Camarilla", listOf(s0 - r * 1.1 / 4, s0 - r * 1.1 / 6, s0 - r * 1.1 / 12, pc, s0 + r * 1.1 / 12, s0 + r * 1.1 / 6, s0 + r * 1.1 / 4)),
            row("Woodie's", std(pw)),
            row("DeMark's", listOf(null, null, x / 2 - h, x / 4, x / 2 - l, null, null)),
        )
        return TechSnapshot(p.id, timeframe, s0, s0 * chgPct / 100, chgPct, "$asOf · $timeframe Computed", indicators, averages, pivots)
    }
}
