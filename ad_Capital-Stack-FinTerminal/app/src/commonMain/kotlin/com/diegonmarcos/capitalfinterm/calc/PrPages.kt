package com.diegonmarcos.capitalfinterm.calc

import com.diegonmarcos.capitalfinterm.calc.Block.Chart
import com.diegonmarcos.capitalfinterm.calc.Block.Head
import com.diegonmarcos.capitalfinterm.calc.Block.Inputs
import com.diegonmarcos.capitalfinterm.calc.Block.Kpis
import com.diegonmarcos.capitalfinterm.calc.Block.Note
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** #2465 PR: bonds, equities, options and derivatives, structured products. The default inputs are example terms the user overtypes; % as typed. */
object PrPages {
    private val FREQ = listOf("1" to "Annual", "2" to "Semi-annual", "4" to "Quarterly", "12" to "Monthly")
    private fun money(v: Double) = Fmt.n(v, 4)
    private fun pct(v: Double) = if (v.isNaN()) "—" else Fmt.pct(v * 100, 4)

    fun bonds(f: Form, md: Market): List<Block> {
        val face = f.num("bd-face", 100.0)
        val coupon = f.num("bd-coupon", 5.0) / 100
        val freq = f.num("bd-freq", 2.0).toInt()
        val years = f.num("bd-years", 5.0).coerceIn(0.25, 100.0)
        val accrued = (f.num("bd-accrued", 0.0) / 100).coerceIn(0.0, 0.999)
        val solveYield = f.str("bd-mode", "yield") == "price"
        val flows = Pricing.flows(face, coupon, freq, years, accrued)
        val ai = Pricing.accruedInterest(face, coupon, freq, accrued)
        val y = if (solveYield) Pricing.yieldOf(flows, f.num("bd-price", 100.0) + ai, freq) else f.num("bd-yield", 5.0) / 100
        val dirty = Pricing.dirtyPrice(flows, y, freq)
        val clean = dirty - ai
        val risk = Pricing.risk(flows, y, freq, face * coupon, clean)
        val callYears = f.num("bd-call-years", 3.0).coerceIn(0.25, years)
        val callPrice = f.num("bd-call-price", 102.0)
        val ytc = Pricing.yieldOf(Pricing.flows(face, coupon, freq, callYears, accrued, callPrice), dirty, freq)
        val sov = md.curve("US")
        val curve = sov?.bonds?.map { it.years to it.yld / 100 }.orEmpty()
        val flat = f.num("bd-curve", 4.0) / 100
        val useCurve = curve.isNotEmpty() && f.str("bd-z-curve", "gov") == "gov"
        val z = Pricing.zSpread(flows, dirty, freq) { t -> if (useCurve) Pricing.interpolate(curve, t) else flat }
        val ys = (-4..4).map { y + it * 0.005 }.filter { it > -0.9 }
        val zeroPrice = face / (1 + y / freq).pow(years * freq)
        val ref = f.num("bd-frn-ref", 4.0) / 100
        val spread = f.num("bd-frn-spread", 1.0) / 100
        val dm = f.num("bd-frn-dm", 1.0) / 100
        return listOf(
            Head("Bond", "Face, coupon and term; price from yield or yield from clean price."),
            Inputs(listOf(
                f.field("bd-face", "Face", 100.0), f.field("bd-coupon", "Coupon (%)", 5.0), f.choice("bd-freq", "Frequency", "2", FREQ), f.field("bd-years", "Years", 5.0),
                f.field("bd-accrued", "Period elapsed (%)", 0.0), f.choice("bd-mode", "Solve for", "yield", listOf("yield" to "Price from yield", "price" to "Yield from price")),
                if (solveYield) f.field("bd-price", "Clean price", 100.0) else f.field("bd-yield", "Yield (%)", 5.0),
                f.field("bd-call-years", "Call in (years)", 3.0), f.field("bd-call-price", "Call price", 102.0),
                f.choice("bd-z-curve", "Z-spread over", "gov", listOf("gov" to "US government curve", "flat" to "Flat curve")), f.field("bd-curve", "Flat curve (%)", 4.0),
            )),
            Kpis(listOf(
                Kpi("Clean price", money(clean), tone = Tone.ACCENT), Kpi("Accrued interest", money(ai)), Kpi("Dirty price", money(dirty)),
                Kpi("Yield to maturity", pct(y), tone = Tone.ACCENT), Kpi("Yield to call", pct(ytc)), Kpi("Current yield", pct(risk.current)),
                Kpi("Z-spread (bps)", Fmt.n(z * 10000, 1), if (useCurve) "over ${sov?.name}" else "over a flat curve"),
                Kpi("Macaulay duration", Fmt.n(risk.macaulay, 4)), Kpi("Modified duration", Fmt.n(risk.modified, 4)), Kpi("Convexity", Fmt.n(risk.convexity, 4)), Kpi("DV01", Fmt.n(risk.dv01, 5)),
            )),
            Head("Price vs yield"),
            Chart(ChartKind.LINES, ys.map { Fmt.pct(it * 100) }, listOf(Series("Dirty price", ys.map { Pricing.dirtyPrice(flows, it, freq) })), ref = face, refLabel = "Par"),
            Head("Cashflows"),
            grid(listOf("Period", "Time (years)", "Cashflow", "Discount factor", "Present value"), flows.map {
                val df = 1 / (1 + y / freq).pow(it.t * freq)
                listOf(c(it.period.toString()), c(Fmt.n(it.t, 3)), c(money(it.amount)), c(Fmt.n(df, 6)), c(money(it.amount * df)))
            }),
            Head("Zero-coupon variant", "Same face, term and yield, no coupons."),
            Kpis(listOf(Kpi("Zero price", money(zeroPrice)), Kpi("Zero modified duration", Fmt.n(years / (1 + y / freq), 4)))),
            Head("Floating-rate variant", "Coupons at reference + quoted spread, discounted at reference + discount margin."),
            Inputs(listOf(f.field("bd-frn-ref", "Reference rate (%)", 4.0), f.field("bd-frn-spread", "Quoted spread (%)", 1.0), f.field("bd-frn-dm", "Discount margin (%)", 1.0))),
            Kpis(listOf(Kpi("FRN price", money(Pricing.floater(face, ref, spread, dm, freq, years)), tone = Tone.ACCENT))),
        )
    }

    fun equities(f: Form, md: Market): List<Block> {
        val us = md.benchmarks.firstOrNull { it.code == "US" }
        val rfDefault = md.curve("US")?.let { it.bonds.getOrNull(it.selected)?.yld } ?: 4.0
        val rf = f.num("eq-rf", rfDefault)
        val beta = f.num("eq-beta", 1.0)
        val erp = f.num("eq-erp", us?.erp ?: 5.0)
        val ke = (rf + beta * erp) / 100
        val dps = f.num("eq-dps", 2.0)
        val g = f.num("eq-g", 4.0) / 100
        val g1 = f.num("eq-g1", 8.0) / 100
        val years = f.num("eq-n", 5.0).roundToInt().coerceIn(1, 30)
        val fcfe = f.num("eq-fcfe", 5.0)
        val eps = f.num("eq-eps", 5.0)
        val pe = f.num("eq-pe", 18.0)
        val ebitda = f.num("eq-ebitda", 1000.0)
        val multiple = f.num("eq-ev-ebitda", 10.0)
        val debt = f.num("eq-net-debt", 2000.0)
        val shares = max(1e-9, f.num("eq-shares", 100.0))
        val ks = listOf(-2, -1, 0, 1, 2).map { ke + it * 0.01 }
        val gs = listOf(-2, -1, 0, 1, 2).map { g + it * 0.01 }
        fun show(v: Double) = if (v.isNaN()) "g >= Ke" else money(v)
        return listOf(
            Head("Cost of equity (CAPM)"),
            Inputs(listOf(f.field("eq-rf", "Rf (%)", rfDefault), f.field("eq-beta", "Beta", 1.0), f.field("eq-erp", "ERP (%)", erp))),
            Kpis(listOf(Kpi("Cost of equity Ke", pct(ke), tone = Tone.ACCENT))),
            Head("Dividend discount"),
            Inputs(listOf(f.field("eq-dps", "DPS (last)", 2.0), f.field("eq-g", "Terminal growth (%)", 4.0), f.field("eq-g1", "Stage 1 growth (%)", 8.0), f.field("eq-n", "Stage 1 years", 5.0))),
            Kpis(listOf(Kpi("Gordon DDM", show(gordon(dps * (1 + g), ke, g))), Kpi("Two-stage DDM", show(twoStage(dps, g1, years, g, ke))))),
            Head("FCFE DCF", "Per-share free cashflow to equity, stage 1 then terminal growth."),
            Inputs(listOf(f.field("eq-fcfe", "FCFE per share (last)", 5.0))),
            Kpis(listOf(Kpi("FCFE value", show(twoStage(fcfe, g1, years, g, ke)), tone = Tone.ACCENT))),
            Head("Multiples"),
            Inputs(listOf(f.field("eq-eps", "EPS", 5.0), f.field("eq-pe", "P/E", 18.0), f.field("eq-ebitda", "EBITDA", 1000.0), f.field("eq-ev-ebitda", "EV/EBITDA", 10.0),
                f.field("eq-net-debt", "Net debt", 2000.0), f.field("eq-shares", "Shares", 100.0))),
            Kpis(listOf(Kpi("P/E price", money(eps * pe)), Kpi("Enterprise value", Fmt.n(ebitda * multiple)), Kpi("EV/EBITDA price", money((ebitda * multiple - debt) / shares)))),
            Head("Sensitivity: growth x Ke", "Gordon DDM value per share."),
            grid(listOf("g / Ke") + ks.map { pct(it) }, gs.map { gg -> listOf(c(pct(gg))) + ks.map { k -> val v = gordon(dps * (1 + gg), k, gg); c(show(v), if (abs(k - ke) < 1e-9 && abs(gg - g) < 1e-9) Tone.ACCENT else Tone.PLAIN) } }),
        )
    }

    fun gordon(nextDividend: Double, ke: Double, g: Double): Double = if (ke <= g) Double.NaN else nextDividend / (ke - g)

    /** [years] of growth [g1] on [last], then a Gordon terminal value at [g2], all discounted at [ke]. */
    fun twoStage(last: Double, g1: Double, years: Int, g2: Double, ke: Double): Double {
        if (ke <= g2) return Double.NaN
        var d = last
        var pv = 0.0
        for (t in 1..years) { d *= 1 + g1; pv += d / (1 + ke).pow(t) }
        return pv + d * (1 + g2) / (ke - g2) / (1 + ke).pow(years)
    }

    fun options(f: Form): List<Block> {
        val s = max(1e-6, f.num("op-spot", 100.0))
        val k = max(1e-6, f.num("op-strike", 100.0))
        val r = f.num("op-rate", 5.0) / 100
        val q = f.num("op-div", 0.0) / 100
        val vol = max(0.0001, f.num("op-vol", 20.0) / 100)
        val t = max(1e-6, f.num("op-expiry", 1.0))
        val call = Pricing.blackScholes(true, s, k, r, q, vol, t)
        val put = Pricing.blackScholes(false, s, k, r, q, vol, t)
        val steps = f.num("op-steps", 200.0).roundToInt().coerceIn(1, 1000)
        val isCall = f.str("op-iv-type", "call") == "call"
        val iv = Pricing.impliedVol(isCall, f.num("op-market", 10.0), s, k, r, q, t)
        val fwd = Pricing.forward(s, r, q, t)
        val f76 = f.num("op-fwd", fwd)
        val rf = f.num("op-foreign", 3.0) / 100
        val gkC = Pricing.garmanKohlhagen(true, s, k, r, rf, vol, t)
        val gkP = Pricing.garmanKohlhagen(false, s, k, r, rf, vol, t)
        val years = f.num("irs-years", 5.0).coerceIn(0.25, 50.0)
        val freq = f.num("irs-freq", 2.0).toInt()
        val zero = f.num("irs-zero", 4.0) / 100
        val notional = f.num("cds-notional", 10_000_000.0)
        val spread = f.num("cds-spread", 100.0) / 10000
        val contract = f.num("cds-contract", 100.0) / 10000
        val rec = (f.num("cds-recovery", 40.0) / 100).coerceIn(0.0, 0.99)
        val tenor = f.num("cds-tenor", 5.0).coerceIn(0.25, 30.0)
        val cdsR = f.num("cds-rate", 4.0) / 100
        val lambda = Pricing.hazard(spread, rec)
        val cds = Pricing.cds(contract, lambda, rec, cdsR, tenor)
        val spots = (0..12).map { s * (0.4 + it * 0.1) }
        fun greeks(name: String, g: Pricing.Greeks) = listOf(c(name), c(money(g.price), Tone.ACCENT), c(Fmt.n(g.delta, 4)), c(Fmt.n(g.gamma, 5)), c(Fmt.n(g.vega / 100, 4)), c(Fmt.n(g.theta / 365, 4)), c(Fmt.n(g.rho / 100, 4)))
        return listOf(
            Head("Option inputs"),
            Inputs(listOf(f.field("op-spot", "Spot", 100.0), f.field("op-strike", "Strike", 100.0), f.field("op-rate", "Rate (%)", 5.0), f.field("op-div", "Dividend yield (%)", 0.0),
                f.field("op-vol", "Volatility (%)", 20.0, 1.0, 100.0), f.field("op-expiry", "Expiry (years)", 1.0))),
            Head("Black-Scholes with Greeks", "Vega and rho per 1 point, theta per day."),
            grid(listOf("", "Price", "Delta", "Gamma", "Vega", "Theta", "Rho"), listOf(greeks("Call", call), greeks("Put", put))),
            Head("Put-call parity", "C - P = S e^-qT - K e^-rT"),
            Kpis(listOf(Kpi("C - P", money(call.price - put.price)), Kpi("S e^-qT - K e^-rT", money(s * exp(-q * t) - k * exp(-r * t))),
                Kpi("Parity gap", Fmt.n(Pricing.parityGap(call.price, put.price, s, k, r, q, t), 6), tone = Tone.GOOD))),
            Head("CRR binomial (American)"),
            Inputs(listOf(f.field("op-steps", "Steps", 200.0))),
            Kpis(listOf(Kpi("American call", money(Pricing.crr(true, s, k, r, q, vol, t, steps))), Kpi("American put", money(Pricing.crr(false, s, k, r, q, vol, t, steps))))),
            Head("Implied volatility from price"),
            Inputs(listOf(f.choice("op-iv-type", "Option", "call", listOf("call" to "Call", "put" to "Put")), f.field("op-market", "Market price", 10.0))),
            Kpis(listOf(Kpi("Implied vol", if (iv.isNaN()) "outside no-arbitrage bounds" else pct(iv), tone = Tone.ACCENT))),
            Head("Forward / futures carry", "F = S e^(r-q)T"),
            Kpis(listOf(Kpi("Forward price", money(fwd)))),
            Head("Black-76 (options on futures)"),
            Inputs(listOf(f.field("op-fwd", "Futures price", fwd))),
            Kpis(listOf(Kpi("Black-76 call", money(Pricing.black76(true, f76, k, r, vol, t))), Kpi("Black-76 put", money(Pricing.black76(false, f76, k, r, vol, t))))),
            Head("Garman-Kohlhagen (FX options)", "Rate above is the domestic rate."),
            Inputs(listOf(f.field("op-foreign", "Foreign rate (%)", 3.0))),
            Kpis(listOf(Kpi("FX call", money(gkC)), Kpi("FX put", money(gkP)), Kpi("FX parity gap", Fmt.n(Pricing.parityGap(gkC, gkP, s, k, r, rf, t), 6), tone = Tone.GOOD))),
            Head("Interest rate swap par rate"),
            Inputs(listOf(f.field("irs-years", "Tenor (years)", 5.0), f.choice("irs-freq", "Fixed payments", "2", FREQ), f.field("irs-zero", "Flat zero rate (%)", 4.0))),
            Kpis(listOf(Kpi("IRS par rate", pct(Pricing.parSwapRate(years, freq) { zero }), tone = Tone.ACCENT))),
            Head("Credit default swap", "Flat hazard = spread / (1 - recovery), continuous premium."),
            Inputs(listOf(f.field("cds-notional", "Notional", 10_000_000.0), f.field("cds-spread", "Market spread (bps)", 100.0), f.field("cds-contract", "Contract coupon (bps)", 100.0),
                f.field("cds-recovery", "Recovery (%)", 40.0), f.field("cds-tenor", "Tenor (years)", 5.0), f.field("cds-rate", "Risk-free (%)", 4.0))),
            Kpis(listOf(Kpi("Hazard rate", pct(lambda)), Kpi("Par spread (bps)", Fmt.n(cds.parSpread * 10000, 2), tone = Tone.ACCENT), Kpi("Default probability", pct(cds.defaultProb)),
                Kpi("Risky PV01", Fmt.n(cds.annuity * notional / 10000, 2)), Kpi("Protection leg", Fmt.n(cds.protection * notional, 0)),
                Kpi("Upfront (buyer pays)", Fmt.n(cds.upfront * notional, 0), tone = Fmt.tone(-cds.upfront * notional, 1.0)))),
            Head("Payoff and price vs spot"),
            Chart(ChartKind.LINES, spots.map { Fmt.n(it, 0) }, listOf(
                Series("Call price", spots.map { Pricing.blackScholes(true, it, k, r, q, vol, t).price }), Series("Call payoff", spots.map { max(it - k, 0.0) }),
                Series("Put price", spots.map { Pricing.blackScholes(false, it, k, r, q, vol, t).price }), Series("Put payoff", spots.map { max(k - it, 0.0) }),
            )),
        )
    }

    fun structured(f: Form): List<Block> {
        val n = f.num("st-notional", 1000.0)
        val s = max(1e-6, f.num("st-spot", 100.0))
        val r = f.num("st-rate", 4.0) / 100
        val q = f.num("st-div", 2.0) / 100
        val vol = max(0.0001, f.num("st-vol", 20.0) / 100)
        val t = f.num("st-years", 3.0).coerceIn(0.25, 30.0)
        val df = exp(-r * t)
        val protection = f.num("st-protect", 100.0) / 100
        val participation = f.num("st-part", 70.0) / 100
        val atm = Pricing.blackScholes(true, s, s, r, q, vol, t).price
        val zero = n * protection * df
        val callLeg = participation * n / s * atm
        val coupon = f.num("st-rc-coupon", 8.0) / 100
        val strike = max(1e-6, f.num("st-rc-strike", 100.0))
        val bond = n * (df + coupon * (1..max(1, t.roundToInt())).sumOf { exp(-r * min(it.toDouble(), t)) })
        val putLeg = n / strike * Pricing.blackScholes(false, s, strike, r, q, vol, t).price
        val defaults = f.num("st-default", 8.0) / 100
        val recovery = f.num("st-recovery", 40.0) / 100
        val attach = f.num("st-attach", 3.0) / 100
        val detach = f.num("st-detach", 7.0) / 100
        val loss = Pricing.trancheLoss(defaults, recovery, attach, detach)
        val acCoupon = f.num("ac-coupon", 8.0) / 100
        val acCall = f.num("ac-barrier", 100.0) / 100
        val acKi = f.num("ac-knockin", 60.0) / 100
        val obs = f.num("ac-obs", 3.0).roundToInt().coerceIn(1, 12)
        val acT = f.num("ac-years", 3.0).coerceIn(0.25, 12.0)
        val ac = Pricing.autocallable(acCoupon * acT / obs, acCall, acKi, obs, acT, r, q, vol, 300)
        val levels = (0..10).map { 0.4 + it * 0.12 }
        return listOf(
            Head("Market inputs"),
            Inputs(listOf(f.field("st-notional", "Notional", 1000.0), f.field("st-spot", "Spot", 100.0), f.field("st-rate", "Rate (%)", 4.0), f.field("st-div", "Dividend yield (%)", 2.0),
                f.field("st-vol", "Volatility (%)", 20.0), f.field("st-years", "Maturity (years)", 3.0))),
            Head("Capital-protected note", "Zero-coupon bond + participation x at-the-money call."),
            Inputs(listOf(f.field("st-protect", "Protection (%)", 100.0), f.field("st-part", "Participation (%)", 70.0))),
            grid(listOf("Leg", "Value"), listOf(listOf(c("Zero-coupon bond"), c(money(zero))), listOf(c("Call participation"), c(money(callLeg))), listOf(c("Note value"), c(money(zero + callLeg), Tone.ACCENT)),
                listOf(c("Participation for par"), c(pct(if (atm > 0) (n - zero) / (n / s * atm) else Double.NaN))))),
            Head("Reverse convertible", "Bond with coupon - put."),
            Inputs(listOf(f.field("st-rc-coupon", "Coupon a year (%)", 8.0), f.field("st-rc-strike", "Put strike", 100.0))),
            grid(listOf("Leg", "Value"), listOf(listOf(c("Coupon bond"), c(money(bond))), listOf(c("Short put"), c("-" + money(putLeg), Tone.BAD)), listOf(c("Note value"), c(money(bond - putLeg), Tone.ACCENT)))),
            Head("Payoff at maturity"),
            Chart(ChartKind.LINES, levels.map { Fmt.n(it * s, 0) }, listOf(
                Series("Protected note", levels.map { n * protection + participation * n * max(it - 1, 0.0) }),
                Series("Reverse convertible", levels.map { n * (1 + coupon * t) - n / strike * max(strike - it * s, 0.0) }),
            ), ref = n, refLabel = "Notional"),
            Head("CDO-style tranching", "Pool loss = default rate x (1 - recovery); tranche loss between attachment and detachment."),
            Inputs(listOf(f.field("st-default", "Pool default rate (%)", 8.0), f.field("st-recovery", "Recovery (%)", 40.0), f.field("st-attach", "Attach (%)", 3.0), f.field("st-detach", "Detach (%)", 7.0))),
            Kpis(listOf(Kpi("Pool loss", pct(defaults * (1 - recovery))), Kpi("Tranche loss", pct(loss), tone = if (loss > 0) Tone.BAD else Tone.GOOD), Kpi("Tranche value at maturity (PV)", money(n * (1 - loss) * df)))),
            grid(listOf("Tranche", "Attach", "Detach", "Loss"), listOf(Triple("Equity", 0.0, attach), Triple("Selected", attach, detach), Triple("Senior", detach, 1.0)).map {
                listOf(c(it.first), c(pct(it.second)), c(pct(it.third)), c(pct(Pricing.trancheLoss(defaults, recovery, it.second, it.third))))
            }),
            Head("Autocallable", "Uses the market inputs; redeems with the coupons due when S >= the call barrier at an observation; knock-in observed at maturity."),
            Inputs(listOf(f.field("ac-coupon", "Coupon a year (%)", 8.0), f.field("ac-barrier", "Call barrier (%)", 100.0), f.field("ac-knockin", "Knock-in (%)", 60.0),
                f.field("ac-obs", "Observations", 3.0), f.field("ac-years", "Maturity (years)", 3.0))),
            Kpis(listOf(Kpi("Autocallable value", money(n * ac), Fmt.pct(ac * 100) + " of notional", Tone.ACCENT))),
        )
    }

    fun note() = Note("Model values from the typed terms; not a quote.")
}
