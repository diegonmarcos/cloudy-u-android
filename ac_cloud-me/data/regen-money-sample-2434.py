#!/usr/bin/env python3
"""#2434 Pers > Trackers > Money: the declared SAMPLE portfolio, data/web/trackers/money-sample-portfolio.json.

The page analyses it while no positions are imported. Holdings and weights follow the approved mock (cloud-me-pvt-tasks
4___ASSETS___/2409/money-mock.html): USD 527 840.12 today on USD 500 000 invested, growth / blue chips / EM fixed income. The daily
closes are MADE UP by a seeded factor model (an equity factor, a bond factor, a dip in March-April 2026), one value per weekday up to
`as_of`; the FX series are units of each currency per USD. A re-run writes the same bytes; `--check` exits 1 when the file differs.
"""
import json, math, os, random, sys
from datetime import date, timedelta

ASSET = os.path.join(os.path.dirname(os.path.abspath(__file__)), "web/trackers/money-sample-portfolio.json")
AS_OF = date(2026, 12, 24)
DAYS = 1106                      # weekdays: a bit over four years, so 3Y and Max differ
TOTAL, INVESTED, TODAY = 527840.12, 500000.0, -1212.0

# value today (base currency), P&L %, one-year return %, equity beta, bond beta, own daily vol, then the optional fields the page reads
def pos(ticker, sleeve, value, pnl, year, beta, bbeta, own, price, **fields):
    return dict(ticker=ticker, sleeve=sleeve, value=value, pnl=pnl, year=year, beta=beta, bbeta=bbeta, own=own, price=price, fields=fields)

HOLDINGS = [
    pos("QQQM", "growth", 48210, 20.5, 26.0, 1.15, 0.0, .0040, 251.40, name="Nasdaq-100 ETF", yield_pct=0.6, fee_pct=0.15, country="United States", sector="Technology", pe=26.5, region="US", style="growth", next_income="2027-03-24", per_year=4),
    pos("VUG", "growth", 39880, 19.7, 21.5, 1.10, 0.0, .0040, 452.10, name="US growth ETF", yield_pct=0.5, fee_pct=0.04, country="United States", sector="Communication services", pe=29.0, region="US", style="growth", next_income="2027-03-26", per_year=4),
    pos("ARKK", "growth", 32640, 8.8, 14.0, 1.35, 0.0, .0120, 68.25, name="Innovation ETF", yield_pct=0.0, fee_pct=0.68, country="United States", sector="Multi-sector innovation", pe=29.5, region="other", style="growth"),
    pos("MSFT", "blue_chips", 33518, 9.6, 15.0, 1.05, 0.0, .0085, 438.60, name="Microsoft", yield_pct=0.7, fee_pct=0.0, country="United States", sector="Technology", pe=31.0, region="US", style="growth", next_income="2027-03-11", per_year=4),
    pos("JNJ", "blue_chips", 26880, 1.2, 5.0, 0.55, 0.0, .0070, 158.30, name="Johnson & Johnson", yield_pct=3.1, fee_pct=0.0, country="United States", sector="Health care", pe=15.5, region="US", style="value", next_income="2027-02-10", per_year=4),
    pos("KO", "blue_chips", 25002.12, 2.3, 6.0, 0.55, 0.0, .0065, 66.90, name="Coca-Cola", yield_pct=2.9, fee_pct=0.0, country="United States", sector="Consumer staples", pe=22.0, region="US", style="value", next_income="2027-04-01", per_year=4),
    pos("JPM", "blue_chips", 24450, 6.6, 13.0, 0.95, 0.0, .0070, 252.80, name="JPMorgan Chase", yield_pct=2.2, fee_pct=0.0, country="United States", sector="Financials", pe=13.0, region="US", style="value", next_income="2027-01-31", per_year=4),
    pos("EMB", "em_fixed_income", 98300, -1.7, 3.6, 0.12, 1.00, .0012, 89.45, name="USD EM sovereign ETF", yield_pct=6.2, duration=7.2, ytm=6.0, fee_pct=0.37, maturity="2038-06-15", rating="BBB", country="Diversified EM", next_income="2027-01-02", per_year=12),
    pos("EMLC", "em_fixed_income", 81720, -9.2, -9.2, 0.18, 0.70, .0035, 23.85, name="EM local currency ETF", yield_pct=6.9, duration=5.6, ytm=6.4, fee_pct=0.25, maturity="2032-09-15", rating="BB", country="Indonesia", next_income="2027-01-05", per_year=12),
    pos("CEMB", "em_fixed_income", 52410, 4.8, 11.0, 0.08, 0.60, .0012, 45.60, name="EM corporate ETF", yield_pct=7.4, duration=4.6, ytm=6.2, fee_pct=0.45, maturity="2034-03-15", rating="BBB", country="India", next_income="2027-02-01", per_year=12),
    pos("MBONO31", "em_fixed_income", 36920, 2.6, 13.0, 0.05, 0.60, .0030, 98.40, name="Mexico 7.75% 2031", currency="MXN", yield_pct=9.1, duration=4.4, ytm=9.2, fee_pct=0.0, maturity="2031-05-29", rating="A", country="Mexico", next_income="2027-01-15", per_year=2),
    pos("NTNF29", "em_fixed_income", 27910, -6.9, 13.0, 0.08, 0.60, .0045, 935.00, name="Brazil NTN-F 2029", currency="BRL", yield_pct=12.4, duration=3.2, ytm=12.4, fee_pct=0.0, maturity="2029-01-01", rating="B", country="Brazil", next_income="2027-03-01", per_year=2),
]
# the benchmark components and the market index of money-decl.json that are not holdings: one-year return, betas, own vol, last close
INDICES = {"QQQ": (16.0, 1.15, 0.0, .0015, 512.30), "DIA": (5.0, 0.85, 0.0, .0020, 447.90), "ACWI": (11.0, 1.0, 0.0, .0, 121.75)}
FX = {"MXN": (18.2500, .0050), "BRL": (5.6200, .0070)}
SPENDING = {
    "income_per_month": 2450,
    "method_default": "Card \u00b7\u00b721",
    "methods": {"Bakery Rosa": "Cash", "Cafe Luna": "Cash", "Corner Market": "Cash", "Metro ticket": "Cash", "Gym Monthly": "Bizum / transfer", "Phone Plan": "Bizum / transfer", "Fuel Station 24": "Bizum / transfer"},
}

def weekdays():
    out, d = [], AS_OF
    while len(out) < DAYS:
        if d.weekday() < 5: out.append(d)
        d -= timedelta(days=1)
    return out[::-1]

def build():
    dates = weekdays()
    rng = random.Random(2434)
    market = [rng.gauss(0, .0088) for _ in dates]
    bond = [rng.gauss(0, .0036) for _ in dates]
    for i, d in enumerate(dates):                     # the spring 2026 dip and its recovery
        if date(2026, 3, 9) <= d <= date(2026, 4, 8): market[i] -= .0088; bond[i] -= .0037
        if date(2026, 4, 9) <= d <= date(2026, 6, 30): market[i] += .0035; bond[i] += .0014
    year_ago = date(AS_OF.year - 1, AS_OF.month, AS_OF.day)
    base = max(i for i, d in enumerate(dates) if d <= year_ago)

    def closes(year, beta, bbeta, own, price, last):
        r = [0.0] + [beta * market[i] + bbeta * bond[i] + rng.gauss(0, own) for i in range(1, DAYS)]
        # the last day is given (today's change); the rest of the year is drifted so the one-year return comes out as declared
        r[-1] = last
        drift = (math.log(1 + year / 100) - sum(r[base + 1:])) / (DAYS - base - 2)
        for i in range(base + 1, DAYS - 1): r[i] += drift
        older = (math.log(1.06) * base / 260 - sum(r[1:base + 1])) / base
        for i in range(1, base + 1): r[i] += older
        out = [price]
        for i in range(DAYS - 1, 0, -1): out.append(out[-1] / math.exp(r[i]))
        return out[::-1]

    fx = {}
    for cur, (rate, vol) in FX.items():
        s = [rate]
        for _ in range(DAYS - 1): s.append(s[-1] / math.exp(rng.gauss(0, vol)))
        fx[cur] = [round(v, 4) for v in s[::-1]]

    # today's change: each holding's share of TODAY, uneven, summing exactly
    weights = [h["value"] * w for h, w in zip(HOLDINGS, (1.6, 1.4, 2.6, 1.2, -.4, -.2, .9, .8, 1.5, .5, .7, 1.1))]
    moves = [TODAY * w / sum(weights) for w in weights]

    history = {}
    for h, move in zip(HOLDINGS, moves):
        prev = h["price"] * (1 - move / h["value"])
        s = closes(h["year"], h["beta"], h["bbeta"], h["own"], h["price"], math.log(h["price"] / prev))
        history[h["ticker"]] = [round(v, 4) for v in s]
    for sym, (year, beta, bbeta, own, price) in INDICES.items():
        history[sym] = [round(v, 4) for v in closes(year, beta, bbeta, own, price, -.0019 * beta)]

    # costs: the mock's P&L per holding; the blue chips share one offset so the invested total is the mock's
    def invested(offset):
        return sum(h["value"] / (1 + (h["pnl"] + (offset if h["sleeve"] == "blue_chips" else 0)) / 100) for h in HOLDINGS)
    lo, hi = -50.0, 200.0
    for _ in range(80):
        mid = (lo + hi) / 2
        lo, hi = (mid, hi) if invested(mid) > INVESTED else (lo, mid)

    positions = []
    for h in HOLDINGS:
        rate = 1.0 if "currency" not in h["fields"] else 1 / fx[h["fields"]["currency"]][-1]
        pnl = h["pnl"] + (lo if h["sleeve"] == "blue_chips" else 0)
        p = {"ticker": h["ticker"], "sleeve": h["sleeve"], "quantity": round(h["value"] / (h["price"] * rate), 8),
             "cost": round(h["price"] / (1 + pnl / 100), 6), "price": h["price"]}
        p.update({"currency": "USD", **h["fields"]})
        positions.append(p)

    return {
        "_doc": "#2434 SAMPLE portfolio of Pers > Trackers > Money: made-up holdings, closes and income, shown until positions are imported and labelled SAMPLE on the page (MoneySample.kt reads it). Generated by data/regen-money-sample-2434.py, do not edit. Closes: one per weekday up to as_of, oldest first; fx: units per USD; price is the last close.",
        "label": "SAMPLE", "as_of": AS_OF.isoformat(), "base": "USD",
        "spending": SPENDING, "positions": positions, "history": history, "fx": fx,
    }

def dump(o):
    """One line per holding and per series, so a diff is readable and the asset stays small."""
    j = lambda v: json.dumps(v, ensure_ascii=False, separators=(",", ":"))
    block = lambda m: "{\n" + ",\n".join(f"    {j(k)}: {j(v)}" for k, v in m.items()) + "\n  }"
    head = "".join(f"  {j(k)}: {j(o[k])},\n" for k in ("_doc", "label", "as_of", "base", "spending"))
    rows = "[\n" + ",\n".join("    " + j(p) for p in o["positions"]) + "\n  ]"
    return "{\n" + head + f"  \"positions\": {rows},\n  \"history\": {block(o['history'])},\n  \"fx\": {block(o['fx'])}\n}}\n"

def main(argv):
    text = dump(build())
    if "--check" in argv:
        if not os.path.exists(ASSET) or open(ASSET, encoding="utf-8").read() != text:
            print("stale:", ASSET); return 1
        return 0
    open(ASSET, "w", encoding="utf-8").write(text)
    print(f"{len(HOLDINGS)} sample holdings, {len(text)} bytes written")
    return 0

if __name__ == "__main__": sys.exit(main(sys.argv[1:]))
