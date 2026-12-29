package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.calc.PrPages
import com.diegonmarcos.capitalfinterm.calc.Pricing
import com.diegonmarcos.capitalfinterm.calc.VlEngine
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2465 every PR and VL formula against its closed form. */
class PricingTest {
    private fun eq(want: Double, got: Double, tol: Double = 1e-8) = assertEquals(want, got, tol)

    @Test fun normalCdf() {
        eq(0.5, Pricing.ncdf(0.0))
        eq(0.9750021048517795, Pricing.ncdf(1.96), 1e-12)
        eq(1.0, Pricing.ncdf(2.3) + Pricing.ncdf(-2.3), 1e-14)
    }

    @Test fun bondPriceAccruedYieldCall() {
        val par = Pricing.flows(100.0, 0.05, 2, 5.0)
        eq(100.0, Pricing.dirtyPrice(par, 0.05, 2))
        // annuity form
        val v = (1 + 0.03).pow(-10)
        eq(2.5 * (1 - v) / 0.03 + 100 * v, Pricing.dirtyPrice(par, 0.06, 2))
        eq(1.25, Pricing.accruedInterest(100.0, 0.05, 2, 0.5))
        // half a period in: the dirty price at par yield is par grown half a period
        val half = Pricing.flows(100.0, 0.05, 2, 5.0, 0.5)
        eq(100 * sqrt(1.025), Pricing.dirtyPrice(half, 0.05, 2))
        eq(0.06, Pricing.yieldOf(par, 2.5 * (1 - v) / 0.03 + 100 * v, 2))
        // one annual period to call: (coupon + call price) / price - 1
        eq(107.0 / 101.0 - 1, Pricing.yieldOf(Pricing.flows(100.0, 0.05, 1, 1.0, 0.0, 102.0), 101.0, 1))
        eq(100 / 1.05.pow(10), Pricing.dirtyPrice(Pricing.flows(100.0, 0.0, 1, 10.0), 0.05, 1))
    }

    @Test fun durationConvexityAndDv01() {
        val zero = Pricing.flows(100.0, 0.0, 1, 10.0)
        val r = Pricing.risk(zero, 0.05, 1, 0.0, Pricing.dirtyPrice(zero, 0.05, 1))
        eq(10.0, r.macaulay)
        eq(10 / 1.05, r.modified)
        eq(110 / 1.05.pow(2), r.convexity)
        eq(10 / 1.05 * 100 / 1.05.pow(10) / 10000, r.dv01, 1e-6)
    }

    @Test fun zSpreadOverAFlatCurveIsTheYieldDifference() {
        val f = Pricing.flows(100.0, 0.05, 2, 7.0)
        eq(0.02, Pricing.zSpread(f, Pricing.dirtyPrice(f, 0.06, 2), 2) { 0.04 })
        eq(3.0, Pricing.interpolate(listOf(1.0 to 2.0, 3.0 to 4.0), 2.0))
    }

    @Test fun floaterIsParWhenTheMarginIsTheSpread() = eq(100.0, Pricing.floater(100.0, 0.04, 0.012, 0.012, 4, 3.0))

    @Test fun blackScholesBlack76GarmanKohlhagenAndParity() {
        val c = Pricing.blackScholes(true, 100.0, 100.0, 0.05, 0.0, 0.2, 1.0)
        val p = Pricing.blackScholes(false, 100.0, 100.0, 0.05, 0.0, 0.2, 1.0)
        eq(10.450583572185565, c.price)
        eq(5.573526022256971, p.price)
        eq(Pricing.ncdf(0.35), c.delta)
        eq(0.0, Pricing.parityGap(c.price, p.price, 100.0, 100.0, 0.05, 0.0, 1.0))
        eq(exp(-0.05) * 100 * (Pricing.ncdf(0.1) - Pricing.ncdf(-0.1)), Pricing.black76(true, 100.0, 100.0, 0.05, 0.2, 1.0))
        val gc = Pricing.garmanKohlhagen(true, 1.1, 1.1, 0.04, 0.02, 0.1, 0.5)
        val gp = Pricing.garmanKohlhagen(false, 1.1, 1.1, 0.04, 0.02, 0.1, 0.5)
        eq(1.1 * exp(-0.01) - 1.1 * exp(-0.02), gc - gp)
    }

    @Test fun binomialImpliedVolForwardAndSwap() {
        val bs = Pricing.blackScholes(true, 100.0, 100.0, 0.05, 0.0, 0.2, 1.0).price
        // an American call without dividends is the European one
        eq(bs, Pricing.crr(true, 100.0, 100.0, 0.05, 0.0, 0.2, 1.0, 800), 0.01)
        // a deep put is exercised at once
        eq(60.0, Pricing.crr(false, 40.0, 100.0, 0.05, 0.0, 0.2, 1.0, 200))
        eq(0.2, Pricing.impliedVol(true, bs, 100.0, 100.0, 0.05, 0.0, 1.0), 1e-7)
        eq(100 * exp(0.03 * 2), Pricing.forward(100.0, 0.05, 0.02, 2.0))
        // a flat annually compounded curve: the annual par rate is the zero rate
        eq(0.04, Pricing.parSwapRate(5.0, 1) { 0.04 })
    }

    @Test fun cdsOnAFlatHazard() {
        val c = Pricing.cds(0.01, 0.02, 0.4, 0.03, 5.0)
        val annuity = (1 - exp(-0.25)) / 0.05
        eq(0.6 * 0.02, c.parSpread)
        eq(annuity, c.annuity)
        eq((0.012 - 0.01) * annuity, c.upfront)
        eq(1 - exp(-0.1), c.defaultProb)
        eq(0.02, Pricing.hazard(0.012, 0.4))
    }

    @Test fun trancheLoss() {
        eq(0.45, Pricing.trancheLoss(0.08, 0.4, 0.03, 0.07))
        eq(0.0, Pricing.trancheLoss(0.02, 0.4, 0.03, 0.07))
        eq(1.0, Pricing.trancheLoss(0.5, 0.0, 0.03, 0.07))
    }

    @Test fun autocallableAgainstItsClosedForm() {
        val (r, q, v, t) = listOf(0.04, 0.02, 0.2, 3.0)
        fun d2(level: Double) = (ln(1 / level) + (r - q - v * v / 2) * t) / (v * sqrt(t))
        fun closed(coupon: Double, call: Double, ki: Double) =
            exp(-r * t) * ((1 + coupon) * Pricing.ncdf(d2(call)) + Pricing.ncdf(d2(ki)) - Pricing.ncdf(d2(call))) + exp(-q * t) * Pricing.ncdf(-(d2(ki) + v * sqrt(t)))
        eq(closed(0.24, 1.0, 0.6), Pricing.autocallable(0.24, 1.0, 0.6, 1, t, r, q, v))
        // a barrier never reached early leaves the one-date note: the backward recursion gives the same
        eq(closed(0.0, 50.0, 0.6), Pricing.autocallable(0.0, 50.0, 0.6, 3, t, r, q, v, 1500), 1e-4)
        // no volatility, a rising spot: called at the first date
        eq(1.08 * exp(-r), Pricing.autocallable(0.08, 1.0, 0.6, 3, t, r, q, 0.0001), 1e-6)
        // the grid has converged
        eq(Pricing.autocallable(0.08, 1.0, 0.6, 3, t, r, q, v, 1200), Pricing.autocallable(0.08, 1.0, 0.6, 3, t, r, q, v, 300), 5e-4)
    }

    @Test fun equityModels() {
        eq(2.08 / 0.06, PrPages.gordon(2.08, 0.10, 0.04))
        // equal stage and terminal growth is Gordon
        eq(2.0 * 1.04 / 0.06, PrPages.twoStage(2.0, 0.04, 5, 0.04, 0.10))
    }

    @Test fun valuationFormulas() {
        eq(1000 * (1 - 1.01.pow(-12)) / 0.01, VlEngine.annuityPv(1000.0, 12.0, 12))
        eq(9.955, VlEngine.capm(4.78, 1.15, 4.5, 0.0))
        eq((1.05 * 1.02 - 1) * 100, VlEngine.marr(listOf(5.0, 2.0), true))
        eq(5.60590, VlEngine.fisher(3.0, 2.53), 1e-5)
        eq((1.01.pow(12) - 1) * 100, VlEngine.ear(12.0, 12))
        eq(12.0, VlEngine.impliedRate(VlEngine.annuityPv(100.0, 12.0, 24), 24, 100.0), 1e-6)
        val w = VlEngine.wacc(70.0, 30.0, 0.0, 9.96, 5.8, 25.0, 7.5)
        eq(0.7 * 9.96 + 0.3 * 5.8 * 0.75, w.wacc)
        eq(10.0, VlEngine.irr(listOf(-100.0, 110.0)), 1e-6)
        eq(12_000.0 / 0.04, VlEngine.perpetual(1000.0, 4.0, 0.0, 0.0).vp)
    }
}
