#!/usr/bin/env bash
# Tester (#2409): every formula of money/MoneyMath.kt is held by MoneyMathTest, proved by mutation: the two files compile alone (plain Kotlin +
# JUnit, no Android), the real file is green, and each planted defect turns the suite RED. The same suite also runs in :app:testDebugUnitTest.
# Needs kotlinc and java (the CI runner has both). On a machine without kotlinc it says so and passes; in CI a missing kotlinc FAILS.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$APP/app/src/commonMain/kotlin/com/diegonmarcos/cloudme/money/MoneyMath.kt"
PLATFORM="$APP/../ab_cloud-libs-shared/libs/platform/src/commonMain/kotlin/com/diegonmarcos/fleet/platform"
TEST="$APP/app/src/test/java/com/diegonmarcos/cloudme/MoneyMathTest.kt"
MIRROR="https://maven-central.storage-download.googleapis.com/maven2"

if ! command -v kotlinc >/dev/null 2>&1; then
  if [ -n "${GITHUB_ACTIONS:-}" ]; then echo "FAIL: kotlinc is not on this CI runner, the money formulas were not proved"; exit 1; fi
  echo "NOT RUN here (no kotlinc): the mutants run in CI"; exit 0
fi

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
for j in junit/junit/4.13.2/junit-4.13.2.jar org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar; do
  curl -fsSL --retry 3 -o "$W/$(basename "$j")" "$MIRROR/$j" || { echo "FAIL: could not fetch $j"; exit 1; }
done
CP="$W/junit-4.13.2.jar:$W/hamcrest-core-1.3.jar"
printf 'package com.diegonmarcos.fleet.platform\nobject FleetClock { fun nowMs(): Long = 0L; var offsetMs: (Long) -> Long = { 0L } }\n' >"$W/FleetClock.kt"
LIBSRC="$PLATFORM/FleetDate.kt $PLATFORM/FleetFmt.kt $W/FleetClock.kt"

# run <dir> <MoneyMath.kt>: 0 green, 1 the suite is red, 2 it does not compile
run() {
  kotlinc -nowarn -include-runtime -cp "$CP" "$2" $LIBSRC "$TEST" -d "$1/t.jar" >"$1/log" 2>&1 || return 2
  java -cp "$1/t.jar:$CP" org.junit.runner.JUnitCore com.diegonmarcos.cloudme.MoneyMathTest >"$1/log" 2>&1 || return 1
}

mkdir -p "$W/real"
run "$W/real" "$SRC" || { echo "FAIL: the real MoneyMath.kt is not green"; cat "$W/real/log"; exit 1; }
echo "  PASS: the real formulas are green"

N=0
mutant() { # description sed-expression
  N=$((N + 1)); local d="$W/m$N"; mkdir -p "$d"; cp "$SRC" "$d/MoneyMath.kt"; sed -i "$2" "$d/MoneyMath.kt"
  if cmp -s "$SRC" "$d/MoneyMath.kt"; then echo "  FAIL: the defect was not planted: $1" >"$d/out"; return; fi
  ( run "$d" "$d/MoneyMath.kt"; case $? in 1) echo "  PASS: red: $1" ;; 0) echo "  FAIL: NOT red: $1" ;; *) echo "  FAIL: the mutant does not compile: $1"; cat "$d/log" ;; esac ) >"$d/out" &
  [ $((N % 4)) -eq 0 ] && wait
}

mutant "savings rate is the spent share"          's|(income - spent) / income \* 100|spent / income * 100|'
mutant "the forecast assumes 30-day months"       's|\* anchor.lengthOfMonth()|* 30|'
mutant "the median of an even list is one value"  's|(s\[m - 1\] + s\[m\]) / 2|s[m]|'
mutant "a missing previous period reads as data"  's|isAfter(p.start)) Fig(null, NO_EARLIER)|isAfter(p.start) \&\& false) Fig(null, NO_EARLIER)|'
mutant "Sharpe ignores the risk-free rate"        's| \* 100 - riskFreePct) / v)| * 100) / v)|'
mutant "Sharpe is not annualised"                 's|average() \* TRADING_DAYS \* 100|average() * 100|'
mutant "volatility divides by n"                  's|(it - m) } / (x.size - 1)|(it - m) } / x.size|'
mutant "drawdown is measured from the first day"  's|if (p.v > peak) peak = p.v|Unit|'
mutant "duration is not value weighted"           's|with.sumOf { it.value \* field(it.p)!! } / total|with.sumOf { field(it.p)!! } / with.size|'
mutant "the rebalance band is ignored"            's|abs(it.drift) > bandPt }|abs(it.drift) > -1.0 }|'
mutant "the rebalance trades are reversed"        's|total \* it.sleeve.target / 100 - it.value|it.value - total * it.sleeve.target / 100|'
mutant "a rate cut lowers bond prices"            's|h.value \* -(h.p.duration|h.value * (h.p.duration|'
wait

cat "$W"/m*/out
FAILED=$(cat "$W"/m*/out | grep -c "FAIL:")
echo "== RESULT: $((N - FAILED)) of $N mutants red, $FAILED failed =="
[ "$FAILED" -eq 0 ]
