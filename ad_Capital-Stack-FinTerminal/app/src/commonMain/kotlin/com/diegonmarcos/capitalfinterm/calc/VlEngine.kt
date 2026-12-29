package com.diegonmarcos.capitalfinterm.calc

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** #2465 the arithmetic of the cashflow simulation calculator (4___ASSETS___/2465), rates in % a year as the page types them. */
object VlEngine {
    fun monthlyRate(annualPct: Double): Double = max(0.0, annualPct) / 100 / 12

    /** Present value of [n] monthly payments [cf]. */
    fun annuityPv(cf: Double, annualPct: Double, n: Int): Double {
        val r = monthlyRate(annualPct)
        return (1..n).sumOf { cf / (1 + r).pow(it) }
    }

    data class Row(val t: Int, val year: Int, val defaultCf: Double, val simCf: Double)

    data class Sim(
        val n: Int, val advance: Int, val cf: Double, val r1: Double, val r2: Double, val vp1: Double, val vp2: Double,
        val nominal1: Double, val nominal2: Double, val dur1: Double, val dur2: Double, val lump0: Double, val payment: Double,
        val negative: Boolean, val rows: List<Row>,
    ) {
        val deltaPct: Double get() = if (cf > 0) (payment - cf) / cf * 100 else 0.0
    }

    /** Default stream against Simulation 1: [advance] payments at t=0, the rest re-solved at i2 so both are worth the same. */
    fun simulate(months: Double, cf0: Double, i1: Double, i2: Double, advance0: Double): Sim {
        val n = max(2, min(480, months.roundToInt()))
        val a = max(0, min(n - 1, advance0.roundToInt()))
        val cf = max(0.0, cf0)
        val r1 = monthlyRate(i1)
        val r2 = monthlyRate(i2)
        var vp1 = 0.0
        var w1 = 0.0
        for (t in 1..n) { val pv = cf / (1 + r1).pow(t); vp1 += pv; w1 += t * pv }
        val lump = a * cf
        val factor = (a + 1..n).sumOf { 1 / (1 + r2).pow(it) }
        val remaining = vp1 - lump
        val payment = if (factor > 0) max(0.0, remaining / factor) else 0.0
        val rows = (0..n).map { t -> Row(t, if (t == 0) 0 else ceil(t / 12.0).toInt(), if (t == 0) 0.0 else cf, if (t == 0) lump else if (t > a) payment else 0.0) }
        val vp2 = rows.sumOf { it.simCf / (1 + r2).pow(it.t) }
        val w2 = rows.sumOf { it.t * it.simCf / (1 + r2).pow(it.t) }
        return Sim(
            n, a, cf, r1, r2, vp1, vp2, n * cf, rows.sumOf { it.simCf },
            if (vp1 > 0) w1 / vp1 / 12 else 0.0, if (vp2 > 0) w2 / vp2 / 12 else 0.0, lump, payment, remaining < -1e-6, rows,
        )
    }

    fun csv(s: Sim): String {
        fun f(v: Double) = Fmt.n(v).replace(",", "")
        val lines = s.rows.map { (if (it.t == 0) "t=0" else "M${it.t}") + "," + f(it.defaultCf) + "," + f(it.simCf) }
        return (listOf("Period,Default_Net_Payment,Simulation_1_Net_Payment") + lines + "TOTAL,${f(s.nominal1)},${f(s.nominal2)}").joinToString("\n")
    }

    fun capm(rf: Double, beta: Double, erp: Double, crp: Double): Double = max(0.0, rf + beta * erp + crp)

    fun marr(spreads: List<Double>, compound: Boolean): Double =
        max(0.0, if (compound) (spreads.fold(1.0) { a, s -> a * (1 + s / 100) } - 1) * 100 else spreads.sum())

    fun fisher(real: Double, inflation: Double): Double = ((1 + real / 100) * (1 + inflation / 100) - 1) * 100
    fun deflate(nominal: Double, inflation: Double): Double = ((1 + nominal / 100) / (1 + inflation / 100) - 1) * 100
    fun ear(apr: Double, periods: Int): Double = ((1 + apr / 100 / periods).pow(periods) - 1) * 100

    /** The rate at which the default stream is worth [target]; 0 when the target is above the nominal sum. */
    fun impliedRate(target: Double, months: Int, cf: Double): Double {
        if (target >= months * cf) return 0.0
        var lo = 0.0
        var hi = 100.0
        repeat(40) {
            val mid = (lo + hi) / 2
            val r = mid / 100 / 12
            var pv = 0.0
            for (t in 1..months) pv += cf / (1 + r).pow(t)
            if (pv > target) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    data class Wacc(val we: Double, val wd: Double, val wp: Double, val kdAfter: Double, val wacc: Double)

    fun wacc(e: Double, d: Double, p: Double, ke: Double, kd: Double, tax: Double, kp: Double): Wacc {
        val v = max(1e-9, max(0.0, e) + max(0.0, d) + max(0.0, p))
        val we = max(0.0, e) / v
        val wd = max(0.0, d) / v
        val wp = max(0.0, p) / v
        val after = kd * (1 - tax / 100)
        return Wacc(we, wd, wp, after, we * ke + wd * after + wp * kp)
    }

    data class LboRow(val year: Int, val ebitda: Double, val interest: Double, val taxCapex: Double, val cash: Double, val paydown: Double, val debt: Double, val equity: Double, val ev: Double)
    data class Lbo(val entryEv: Double, val debt0: Double, val equity0: Double, val exitEv: Double, val endDebt: Double, val exitEquity: Double, val moic: Double, val irr: Double, val rows: List<LboRow>)

    fun lbo(ebitda0: Double, entryMult: Double, debtPct: Double, debtRate: Double, years: Int, growth: Double, exitMult: Double, tax: Double): Lbo {
        val ev = ebitda0 * entryMult
        val debt0 = ev * debtPct / 100
        val eq0 = max(0.01, ev - debt0)
        var debt = debt0
        val rows = (1..years).map { y ->
            val ebitda = ebitda0 * (1 + growth / 100).pow(y)
            val interest = debt * debtRate / 100
            val tc = max(0.0, (ebitda - interest) * tax / 100)
            val cash = max(0.0, ebitda - interest - tc)
            val pay = min(debt, cash)
            debt = max(0.0, debt - pay)
            val exit = ebitda * exitMult
            LboRow(y, ebitda, interest, tc, cash, pay, debt, max(0.0, exit - debt), exit)
        }
        val last = rows.last()
        val moic = last.equity / eq0
        return Lbo(ev, debt0, eq0, last.ev, last.debt, last.equity, moic, if (moic > 0) (moic.pow(1.0 / years) - 1) * 100 else -100.0, rows)
    }

    fun irr(cfs: List<Double>): Double {
        fun npv(r: Double) = cfs.foldIndexed(0.0) { t, a, cf -> a + cf / (1 + r).pow(t) }
        var lo = -0.9
        var hi = 3.0
        if (npv(lo) * npv(hi) > 0) return Double.NaN
        repeat(50) { val mid = (lo + hi) / 2; if (npv(mid) > 0) lo = mid else hi = mid }
        return (lo + hi) / 2 * 100
    }

    data class DcfRow(val year: Int, val revenue: Double, val ebitda: Double, val taxes: Double, val capex: Double, val fcf: Double, val df: Double, val pv: Double, val cumFcf: Double, val cumPv: Double)
    data class Dcf(val npv: Double, val pvOps: Double, val irr: Double, val payback: Double?, val cumFcf: Double, val rows: List<DcfRow>)

    /** Operating DCF; growth, margin, tax, capexPct and rate are decimals. D&A is 4 % of revenue for the tax base. */
    fun dcf(invest: Double, revenue1: Double, growth: Double, margin: Double, tax: Double, capexPct: Double, rate: Double, years: Int): Dcf {
        var cum = -invest
        var cumPv = -invest
        var pvOps = 0.0
        var payback: Double? = null
        val rows = (1..years).map { y ->
            val rev = revenue1 * (1 + growth).pow(y - 1)
            val ebitda = rev * margin
            val taxes = max(0.0, (ebitda - rev * 0.04) * tax)
            val capex = rev * capexPct
            val fcf = ebitda - taxes - capex
            val df = 1 / (1 + rate).pow(y)
            val before = cum
            cum += fcf
            if (payback == null && cum >= 0 && fcf > 0) payback = (y - 1) + abs(before) / fcf
            pvOps += fcf * df
            cumPv += fcf * df
            DcfRow(y, rev, ebitda, taxes, capex, fcf, df, fcf * df, cum, cumPv)
        }
        return Dcf(-invest + pvOps, pvOps, irr(listOf(-invest) + rows.map { it.fcf }), payback, cum, rows)
    }

    data class Profile(val cogsShare: Double, val da: Double, val interest: Double, val rd: Double, val other: Double)

    val PROFILES = mapOf(
        "saas" to Profile(0.22, 0.035, 0.015, 0.035, 0.025),
        "manufacturing" to Profile(0.54, 0.075, 0.025, 0.012, 0.010),
        "retail" to Profile(0.48, 0.045, 0.035, 0.005, 0.015),
    )

    /** The statement's lines in order, with their keys. */
    val LINES = listOf(
        "Primary Operating Revenue" to "opRev", "Recurring Service & Ancillary Income" to "otherInc", "TOTAL GROSS INCOME" to "totalRev",
        "Cost of Goods & Direct Delivery (COGS)" to "cogs", "SG&A and R&D Operating Expenses" to "opex", "EBITDA (Operating Cash Margin)" to "ebitda",
        "Depreciation & Amortization (D&A)" to "da", "Interest & Debt Financing Cost" to "interest", "EBT (Pre-Tax Accounting Income)" to "ebt",
        "Gross Statutory Corporate Tax Cost" to "statTax", "Tax Gain: D&A Depreciation Tax Shield" to "gainDa", "Tax Gain: Debt Interest Tax Shield" to "gainInt",
        "Tax Gain: R&D / Investment Tax Credits" to "gainRd", "NET EFFECTIVE TAX EXPENSE" to "netTax", "NET INCOME (Bottom-Line Profit)" to "netIncome",
        "Capital Expenditures (CapEx Outflow)" to "capex", "NET FREE CASH FLOW (Incl. D&A Add-Back)" to "fcf",
    )

    fun statement(revenue1: Double, growth: Double, margin: Double, tax: Double, capexPct: Double, years: Int, profile: Profile): List<Map<String, Double>> =
        (1..years).map { y ->
            val opRev = revenue1 * (1 + growth).pow(y - 1)
            val other = opRev * profile.other
            val total = opRev + other
            val ebitda = total * margin
            val costs = total - ebitda
            val da = total * profile.da
            val interest = total * profile.interest
            val ebt = ebitda - da - interest
            val stat = -max(0.0, ebitda * tax)
            val net = min(0.0, stat + da * tax + interest * tax + total * profile.rd)
            val ni = ebt + net
            val capex = -total * capexPct
            mapOf(
                "opRev" to opRev, "otherInc" to other, "totalRev" to total, "cogs" to -costs * profile.cogsShare, "opex" to -costs * (1 - profile.cogsShare),
                "ebitda" to ebitda, "da" to -da, "interest" to -interest, "ebt" to ebt, "statTax" to stat, "gainDa" to da * tax, "gainInt" to interest * tax,
                "gainRd" to total * profile.rd, "netTax" to net, "netIncome" to ni, "capex" to capex, "fcf" to ni + da + capex,
            )
        }

    data class Vp(val netMonthly: Double, val netAnnual: Double, val spreadPct: Double, val vp: Double)

    /** Perpetuity: annual net rent / (rate - growth), the spread floored at 0.25 %. */
    fun perpetual(monthlyRent: Double, rate: Double, growth: Double, opex: Double): Vp {
        val net = monthlyRent * (1 - max(0.0, min(80.0, opex)) / 100)
        val spread = max(0.25, rate - growth)
        return Vp(net, net * 12, spread, net * 12 / (spread / 100))
    }
}
