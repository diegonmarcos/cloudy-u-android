package com.diegonmarcos.capitalfinterm.calc

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** #2465 capital-markets pricing. Rates and volatilities are decimals, times are years. Every formula has a closed-form test (PricingTest). */
object Pricing {
    fun npdf(x: Double): Double = exp(-x * x / 2) / sqrt(2 * PI)

    /** Standard normal CDF (Hart, as in West 2005): double precision. */
    fun ncdf(x: Double): Double {
        val a = abs(x)
        val c = if (a > 37) 0.0 else {
            val e = exp(-a * a / 2)
            if (a < 7.07106781186547) {
                var n = 3.52624965998911E-02 * a + 0.700383064443688
                n = n * a + 6.37396220353165; n = n * a + 33.912866078383; n = n * a + 112.079291497871
                n = n * a + 221.213596169931; n = n * a + 220.206867912376
                var d = 8.83883476483184E-02 * a + 1.75566716318264
                d = d * a + 16.064177579207; d = d * a + 86.7807322029461; d = d * a + 296.564248779674
                d = d * a + 637.333633378831; d = d * a + 793.826512519948; d = d * a + 440.413735824752
                e * n / d
            } else {
                var b = a + 0.65
                b = a + 4 / b; b = a + 3 / b; b = a + 2 / b; b = a + 1 / b
                e / b / 2.506628274631
            }
        }
        return if (x > 0) 1 - c else c
    }

    /** Root of a monotone [f] in [lo, hi] by bisection; NaN when the ends do not bracket it. */
    fun solve(lo0: Double, hi0: Double, f: (Double) -> Double): Double {
        var lo = lo0
        var hi = hi0
        val flo = f(lo)
        if (flo * f(hi) > 0) return Double.NaN
        repeat(100) {
            val mid = (lo + hi) / 2
            if (f(mid) * flo > 0) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    // ── bonds ──────────────────────────────────────────────────────────────
    data class Flow(val t: Double, val amount: Double, val period: Int)

    /** The remaining coupons of a bond [accrued] of a period after the last coupon; the last one carries [redemption]. */
    fun flows(face: Double, coupon: Double, freq: Int, years: Double, accrued: Double = 0.0, redemption: Double = face): List<Flow> {
        val n = max(1, (years * freq).roundToInt())
        return (1..n).map { k -> Flow((k - accrued) / freq, face * coupon / freq + if (k == n) redemption else 0.0, k) }
    }

    fun dirtyPrice(flows: List<Flow>, y: Double, freq: Int): Double = flows.sumOf { it.amount / (1 + y / freq).pow(it.t * freq) }

    fun accruedInterest(face: Double, coupon: Double, freq: Int, accrued: Double): Double = face * coupon / freq * accrued

    /** Yield to maturity (or, with a call date and price as the redemption, to call) from the dirty price. */
    fun yieldOf(flows: List<Flow>, dirty: Double, freq: Int): Double = solve(-0.99, 5.0) { dirtyPrice(flows, it, freq) - dirty }

    data class Risk(val current: Double, val macaulay: Double, val modified: Double, val convexity: Double, val dv01: Double)

    fun risk(flows: List<Flow>, y: Double, freq: Int, annualCoupon: Double, clean: Double): Risk {
        val p = dirtyPrice(flows, y, freq)
        val mac = flows.sumOf { it.t * it.amount / (1 + y / freq).pow(it.t * freq) } / p
        val conv = flows.sumOf { it.amount * it.t * (it.t + 1.0 / freq) / (1 + y / freq).pow(it.t * freq + 2) } / p
        val mod = mac / (1 + y / freq)
        return Risk(annualCoupon / clean, mac, mod, conv, (dirtyPrice(flows, y - 0.0001, freq) - dirtyPrice(flows, y + 0.0001, freq)) / 2)
    }

    /** Z-spread over a zero curve: the constant added to every spot rate so the flows are worth [dirty]. */
    fun zSpread(flows: List<Flow>, dirty: Double, freq: Int, spot: (Double) -> Double): Double =
        solve(-0.5, 3.0) { z -> flows.sumOf { it.amount / (1 + (spot(it.t) + z) / freq).pow(it.t * freq) } - dirty }

    /** Linear interpolation of (years, rate), flat beyond the ends. */
    fun interpolate(curve: List<Pair<Double, Double>>, t: Double): Double {
        if (curve.isEmpty()) return 0.0
        if (t <= curve.first().first) return curve.first().second
        for (i in 1 until curve.size) if (t <= curve[i].first) {
            val (a, ra) = curve[i - 1]
            val (b, rb) = curve[i]
            return ra + (rb - ra) * (t - a) / (b - a)
        }
        return curve.last().second
    }

    /** Floating-rate note: projected coupons at reference + quoted spread, discounted at reference + discount margin. */
    fun floater(face: Double, ref: Double, spread: Double, dm: Double, freq: Int, years: Double): Double =
        dirtyPrice(flows(face, ref + spread, freq, years), ref + dm, freq)

    // ── options ────────────────────────────────────────────────────────────
    data class Greeks(val price: Double, val delta: Double, val gamma: Double, val vega: Double, val theta: Double, val rho: Double)

    /** Black-Scholes-Merton with a continuous yield [q]; Garman-Kohlhagen is this with q = the foreign rate. Vega and rho per 1.00, theta per year. */
    fun blackScholes(call: Boolean, s: Double, k: Double, r: Double, q: Double, vol: Double, t: Double): Greeks {
        val sign = if (call) 1.0 else -1.0
        if (t <= 0 || vol <= 0) {
            val fwd = s * exp(-q * max(t, 0.0)) - k * exp(-r * max(t, 0.0))
            return Greeks(max(sign * fwd, 0.0), if (sign * fwd > 0) sign else 0.0, 0.0, 0.0, 0.0, 0.0)
        }
        val d1 = (ln(s / k) + (r - q + vol * vol / 2) * t) / (vol * sqrt(t))
        val d2 = d1 - vol * sqrt(t)
        val dq = exp(-q * t)
        val dr = exp(-r * t)
        val price = sign * (s * dq * ncdf(sign * d1) - k * dr * ncdf(sign * d2))
        val theta = -s * dq * npdf(d1) * vol / (2 * sqrt(t)) - sign * (r * k * dr * ncdf(sign * d2) - q * s * dq * ncdf(sign * d1))
        return Greeks(price, sign * dq * ncdf(sign * d1), dq * npdf(d1) / (s * vol * sqrt(t)), s * dq * npdf(d1) * sqrt(t), theta, sign * k * t * dr * ncdf(sign * d2))
    }

    fun black76(call: Boolean, f: Double, k: Double, r: Double, vol: Double, t: Double): Double = blackScholes(call, f, k, r, r, vol, t).price

    fun garmanKohlhagen(call: Boolean, s: Double, k: Double, domestic: Double, foreign: Double, vol: Double, t: Double): Double =
        blackScholes(call, s, k, domestic, foreign, vol, t).price

    /** C - P - (S e^{-qT} - K e^{-rT}): zero when parity holds. */
    fun parityGap(callPrice: Double, putPrice: Double, s: Double, k: Double, r: Double, q: Double, t: Double): Double =
        callPrice - putPrice - (s * exp(-q * t) - k * exp(-r * t))

    /** Cox-Ross-Rubinstein, American exercise. */
    fun crr(call: Boolean, s: Double, k: Double, r: Double, q: Double, vol: Double, t: Double, steps: Int, american: Boolean = true): Double {
        val n = max(1, steps)
        val dt = t / n
        val u = exp(vol * sqrt(dt))
        val pu = (exp((r - q) * dt) - 1 / u) / (u - 1 / u)
        val disc = exp(-r * dt)
        val sign = if (call) 1.0 else -1.0
        val v = DoubleArray(n + 1) { i -> max(sign * (s * u.pow(2 * i - n) - k), 0.0) }
        for (step in n - 1 downTo 0) for (i in 0..step) {
            v[i] = disc * (pu * v[i + 1] + (1 - pu) * v[i])
            if (american) v[i] = max(v[i], sign * (s * u.pow(2 * i - step) - k))
        }
        return v[0]
    }

    fun impliedVol(call: Boolean, price: Double, s: Double, k: Double, r: Double, q: Double, t: Double): Double =
        solve(1e-4, 5.0) { blackScholes(call, s, k, r, q, it, t).price - price }

    fun forward(s: Double, r: Double, q: Double, t: Double): Double = s * exp((r - q) * t)

    /** Par swap rate from discount factors at [freq] payments a year on a zero curve (annual compounding). */
    fun parSwapRate(years: Double, freq: Int, zero: (Double) -> Double): Double {
        val n = max(1, (years * freq).roundToInt())
        fun df(t: Double) = (1 + zero(t)).pow(-t)
        val annuity = (1..n).sumOf { df(it.toDouble() / freq) / freq }
        return (1 - df(n.toDouble() / freq)) / annuity
    }

    // ── credit ─────────────────────────────────────────────────────────────
    data class Cds(val parSpread: Double, val annuity: Double, val protection: Double, val upfront: Double, val defaultProb: Double)

    /** Flat hazard [lambda], continuous premium: par spread = (1 - R) lambda exactly. Legs and upfront per unit notional. */
    fun cds(contract: Double, lambda: Double, recovery: Double, r: Double, t: Double): Cds {
        val k = r + lambda
        val annuity = if (abs(k) < 1e-12) t else (1 - exp(-k * t)) / k
        val protection = (1 - recovery) * lambda * annuity
        return Cds(protection / annuity, annuity, protection, protection - contract * annuity, 1 - exp(-lambda * t))
    }

    fun hazard(spread: Double, recovery: Double): Double = spread / (1 - recovery)

    // ── structured ─────────────────────────────────────────────────────────
    /** A CDO tranche's loss share for a pool default rate and recovery. */
    fun trancheLoss(defaultRate: Double, recovery: Double, attach: Double, detach: Double): Double =
        if (detach <= attach) 0.0 else min(max(defaultRate * (1 - recovery) - attach, 0.0), detach - attach) / (detach - attach)

    /**
     * Autocallable note on S/S0: at each of [obs] equally spaced dates it redeems 1 + k x coupon when S >= [call] x S0; at the last one it otherwise
     * repays 1, or S/S0 when S < [knockIn] x S0. The last step is closed form; earlier ones integrate on a log grid whose edge is the call barrier.
     */
    fun autocallable(coupon: Double, call: Double, knockIn: Double, obs: Int, t: Double, r: Double, q: Double, vol: Double, cells: Int = 600): Double {
        val n = max(1, obs)
        val dt = t / n
        val sd = vol * sqrt(dt)
        val drift = (r - q - vol * vol / 2) * dt
        val disc = exp(-r * dt)
        val bac = ln(call)
        val bki = ln(min(knockIn, call))
        fun above(x: Double, level: Double) = ncdf((x + drift - level) / sd)
        fun last(x: Double): Double {
            val pc = above(x, bac)
            val pk = above(x, bki)
            val stockBelow = exp(x + (r - q) * dt) * ncdf((bki - x - drift - sd * sd) / sd)
            return disc * ((1 + n * coupon) * pc + (pk - pc) + stockBelow)
        }
        if (n == 1) return last(0.0)
        // from the call barrier down past today and the knock-in; the last cell takes the tail below
        val h = (bac - minOf(bac, bki, 0.0) + 6 * vol * sqrt(t)) / cells
        val nodes = DoubleArray(cells) { bac - (it + 0.5) * h }
        var v = DoubleArray(cells) { last(nodes[it]) }
        fun step(x: Double, k: Int, next: DoubleArray): Double {
            var sum = (1 + k * coupon) * above(x, bac)
            var upper = ncdf((bac - x - drift) / sd)
            for (i in 0 until cells) {
                val lower = if (i == cells - 1) 0.0 else ncdf((bac - (i + 1) * h - x - drift) / sd)
                sum += next[i] * (upper - lower)
                upper = lower
            }
            return disc * sum
        }
        for (k in n - 1 downTo 2) { val prev = v; v = DoubleArray(cells) { step(nodes[it], k, prev) } }
        return step(0.0, 1, v)
    }
}
