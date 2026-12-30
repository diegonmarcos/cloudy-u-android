#!/usr/bin/env bash
# Tester (#2434): the SAMPLE portfolio. (1) the generator reproduces the asset; (2) the page's wiring: the source choice, the SAMPLE badge on
# every hero the sample drives, the notice, the real statement keeping no income; (3) MoneySampleChecks on a plain JVM (needs kotlinc:
# the CI runner has it, a missing one FAILS there). Each of (2) and (3) is proved by planted defects that must turn it RED.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
MAIN="app/src/commonMain/kotlin/com/diegonmarcos/cloudme/money"
CHECKS="app/src/test/java/com/diegonmarcos/cloudme/MoneySampleChecks.kt"
MIRROR="https://maven-central.storage-download.googleapis.com/maven2"
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
FAILED=0
pass() { echo "  PASS: $1"; }
fail() { echo "  FAIL: $1"; FAILED=$((FAILED + 1)); }

python3 -I "$APP/data/regen-money-sample-2434.py" --check && pass "the sample asset is the generator's" || fail "regen-money-sample-2434.py --check"

cat >"$W/wiring.py" <<'PY'
import sys
main = sys.argv[1] + "/"
src = {n: open(main + n + ".kt", encoding="utf-8").read() for n in ("MoneyPortfolio", "MoneyPage", "MoneyData")}
need = [
    ("MoneyPortfolio", "val sample = Sample.shown(positions.isNotEmpty(), asked)"),
    ("MoneyPortfolio", "if (sample) SampleBadge()"),
    ("MoneyPortfolio", 'if (sample) Text("Sample portfolio \\u2014 import your positions to replace it"'),
    ("MoneyPortfolio", "priced?.takeIf { it.first == sample }"),
    ("MoneyPortfolio", "asked = false\n        priced = null"),
    ("MoneyPortfolio", 'testTag("me:money:showsample")'),
    ("MoneyPage", 'if (sample) SampleBadge("SAMPLE \\u00b7 no statement imported")'),
    ("MoneyPage", "if (sample) SampleBadge()\n        BigAmount(currency, -latest"),
    ("MoneyPage", "Sample.rules(decl.rules, sample, "),
    ("MoneyData", ".let(declared::method)"),
]
bad = [f"{f}: {n}" for f, n in need if n not in src[f]]
print("\n".join(bad))
sys.exit(1 if bad else 0)
PY
python3 -I "$W/wiring.py" "$APP/$MAIN" && pass "the page is wired to the sample and badges it" || fail "the page's sample wiring"
N=0
wiring_mutant() { # description file sed-expression
  N=$((N + 1)); local d="$W/w$N"; mkdir -p "$d"; cp "$APP/$MAIN"/*.kt "$d/"; sed -i "$3" "$d/$2.kt"
  if cmp -s "$APP/$MAIN/$2.kt" "$d/$2.kt"; then fail "the defect was not planted: $1"; return; fi
  if python3 -I "$W/wiring.py" "$d" >/dev/null; then fail "NOT red: $1"; else pass "red: $1"; fi
}
wiring_mutant "the Portfolio sample figures lose their badge" MoneyPortfolio 's|if (sample) SampleBadge()|Unit|'
wiring_mutant "the Analytics hero loses its badge"            MoneyPage      's|if (sample) SampleBadge("SAMPLE .u00b7 no statement imported")|Unit|'
wiring_mutant "the Statements hero loses its badge"           MoneyPage      's|        if (sample) SampleBadge()$|        Unit|'
wiring_mutant "the notice is gone"                            MoneyPortfolio 's|import your positions to replace it|yours|'
wiring_mutant "an empty portfolio shows no sample"            MoneyPortfolio 's|Sample.shown(positions.isNotEmpty(), asked)|asked|'

if ! command -v kotlinc >/dev/null 2>&1; then
  if [ -n "${GITHUB_ACTIONS:-}" ]; then echo "FAIL: kotlinc is not on this CI runner, the sample was not proved"; exit 1; fi
  echo "NOT RUN here (no kotlinc): the sample checks run in CI"; [ "$FAILED" -eq 0 ]; exit
fi
for j in junit/junit/4.13.2/junit-4.13.2.jar org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar org/jetbrains/kotlinx/kotlinx-serialization-core-jvm/1.6.3/kotlinx-serialization-core-jvm-1.6.3.jar org/jetbrains/kotlinx/kotlinx-serialization-json-jvm/1.6.3/kotlinx-serialization-json-jvm-1.6.3.jar; do
  curl -fsSL --retry 3 -o "$W/$(basename "$j")" "$MIRROR/$j" || { echo "FAIL: could not fetch $j"; exit 1; }
done
CP="$W/junit-4.13.2.jar:$W/hamcrest-core-1.3.jar:$W/kotlinx-serialization-core-jvm-1.6.3.jar:$W/kotlinx-serialization-json-jvm-1.6.3.jar"
PLATFORM="$APP/../ab_cloud-libs-shared/libs/platform/src/commonMain/kotlin/com/diegonmarcos/fleet/platform"
printf 'package com.diegonmarcos.fleet.platform\nobject FleetClock { fun nowMs(): Long = 0L; var offsetMs: (Long) -> Long = { 0L } }\n' >"$W/FleetClock.kt"
LIBSRC="$PLATFORM/FleetDate.kt $PLATFORM/FleetFmt.kt $W/FleetClock.kt"
printf 'package com.diegonmarcos.cloudme\nclass SampleRun : MoneySampleChecks()\n' >"$W/SampleRun.kt"

# run <dir>: 0 green, 1 the suite is red, 2 it does not compile (the test reads ../data from the app module, as under gradle)
run() {
  kotlinc -nowarn -include-runtime -cp "$CP" "$1/MoneyMath.kt" "$1/MoneySample.kt" "$APP/$MAIN/MoneyJson.kt" "$APP/$MAIN/../MeJson.kt" $LIBSRC "$APP/$CHECKS" "$W/SampleRun.kt" -d "$1/t.jar" >"$1/log" 2>&1 || return 2
  (cd "$APP/app" && java -cp "$1/t.jar:$CP" org.junit.runner.JUnitCore com.diegonmarcos.cloudme.SampleRun) >"$1/log" 2>&1 || return 1
}
prepare() { mkdir -p "$1"; cp "$APP/$MAIN/MoneyMath.kt" "$APP/$MAIN/MoneySample.kt" "$1/"; }

prepare "$W/real"
run "$W/real" || { echo "FAIL: the real sample is not green"; cat "$W/real/log"; exit 1; }
pass "the real sample is green"
mutant() { # description sed-expression (on MoneySample.kt)
  N=$((N + 1)); local d="$W/m$N"; prepare "$d"; sed -i "$2" "$d/MoneySample.kt"
  if cmp -s "$APP/$MAIN/MoneySample.kt" "$d/MoneySample.kt"; then fail "the defect was not planted: $1"; return; fi
  run "$d"; case $? in 1) pass "red: $1" ;; 0) fail "NOT red: $1" ;; *) fail "the mutant does not compile: $1"; cat "$d/log" ;; esac
}
mutant "no sample without an import"            's|!imported \|\| asked|asked|'
mutant "an import does not replace the sample"  's|!imported \|\| asked|true|'
mutant "the sample income reaches real spending" 's|if (sample) declared.copy|if (true) declared.copy|'
mutant "today is measured against the same day" 's|s\[s.size - 2\].v|s.last().v|'
mutant "a foreign price is not converted"       's|else rates.getValue(p.currency))|else 1.0)|'
mutant "the history runs over weekends"         's|it.dayOfWeek.value < 6|true|'
mutant "the maturities are lost"                's|day("maturity")|null|'

echo "== RESULT: $FAILED failed =="
[ "$FAILED" -eq 0 ]
