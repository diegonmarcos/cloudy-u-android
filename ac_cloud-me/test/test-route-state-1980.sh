#!/usr/bin/env bash
# #1980 a recreated Cloud Me activity keeps the PAGE on screen, not only its section (page:pers/personal came back as Pers' first page,
# the Personal hub). Source checks on MainActivity and MeRouteState, each proven by a mutation on a scratch copy that must turn it red;
# MeRouteState1980Test (Robolectric, every Ship Cloud Me) runs the save / restore itself.
#   R1 onSaveInstanceState saves section AND page through MeRouteState.save
#   R2 onCreate restores both through MeRouteState.restore (never the section alone)
#   R3 MeRouteState saves the page and resolves both ids through LegacyRoutes; the Robolectric test exists
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"; APP="$(cd "$here/.." && pwd)"
check() { python3 -I - "$1" <<'PY'
import re, sys
root = sys.argv[1]; K = root + "/app/src/main/java/com/diegonmarcos/cloudme/"
def rd(p):
    try: return open(p, encoding="utf-8").read()
    except OSError: return ""
main, state, test = rd(K + "MainActivity.kt"), rd(K + "MeRouteState.kt"), rd(root + "/app/src/test/java/com/diegonmarcos/cloudme/MeRouteState1980Test.kt")
code = lambda t: re.sub(r"//[^\n]*|/\*.*?\*/", "", t, flags=re.S)
m = code(main); bad = []
if "MeRouteState.save(outState, currentSection, currentPage)" not in m: bad.append("R1 onSaveInstanceState does not save section and page")
if "MeRouteState.restore(savedInstanceState)?.let { (s, p) -> currentSection = s; currentPage = p }" not in m: bad.append("R2 onCreate does not restore section and page")
if re.search(r"currentSection\s*=\s*savedInstanceState\.getString", m): bad.append("R2 onCreate restores the section alone")
s = code(state)
if "out.putString(PAGE, page)" not in s: bad.append("R3 MeRouteState does not save the page")
if "LegacyRoutes.resolve(section, saved.getString(PAGE)" not in s: bad.append("R3 MeRouteState does not resolve the saved ids")
if "the page on screen survives a recreation" not in test: bad.append("R3 MeRouteState1980Test is missing")
print("\n".join(bad))
PY
}
fails=0
out=$(check "$APP"); if [ -z "$out" ]; then echo "  PASS: R1-R3 the page survives a recreation"; else echo "  FAIL: $out"; fails=$((fails+1)); fi
mutant() {  # NAME SED-SCRIPT FILE(relative to the app)
    local tmp; tmp=$(mktemp -d); mkdir -p "$tmp/app/src/main/java/com/diegonmarcos/cloudme" "$tmp/app/src/test/java/com/diegonmarcos/cloudme"
    cp "$APP/app/src/main/java/com/diegonmarcos/cloudme/MainActivity.kt" "$APP/app/src/main/java/com/diegonmarcos/cloudme/MeRouteState.kt" "$tmp/app/src/main/java/com/diegonmarcos/cloudme/"
    cp "$APP/app/src/test/java/com/diegonmarcos/cloudme/MeRouteState1980Test.kt" "$tmp/app/src/test/java/com/diegonmarcos/cloudme/"
    sed -i "$2" "$tmp/$3"
    if cmp -s "$APP/$3" "$tmp/$3"; then echo "  FAIL: mutant $1 did not apply"; fails=$((fails+1))
    elif [ -n "$(check "$tmp")" ]; then echo "  PASS: mutant $1 turns it red"; else echo "  FAIL: mutant $1 stayed green"; fails=$((fails+1)); fi
    rm -r "$tmp"
}
M=app/src/main/java/com/diegonmarcos/cloudme/MainActivity.kt; S=app/src/main/java/com/diegonmarcos/cloudme/MeRouteState.kt
mutant "save keeps the section only" 's/MeRouteState.save(outState, currentSection, currentPage)/outState.putString(STATE_SECTION, currentSection)/' "$M"
mutant "restore drops the page" 's/currentSection = s; currentPage = p }/currentSection = s }/' "$M"
mutant "the page is not written" 's/out.putString(PAGE, page)/Unit/' "$S"
mutant "saved ids skip LegacyRoutes" 's/LegacyRoutes.resolve(section, saved.getString(PAGE)/Pair(section, saved.getString(PAGE)/' "$S"
echo "== RESULT: $fails failed =="
[ "$fails" -eq 0 ]
