#!/usr/bin/env bash
# #2318 the fleet-token entry and the shell-broker page that left with #2271 are back as Configs > General's two rows, with
# every field they had: each user-visible string of the pre-#2271 code (read from git history) is in today's sources. Then each
# rule is broken in a copy and required RED. git + python3; no build.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
K=ac_cloud-store/app/src/main/java/com/diegonmarcos/cloudstore
OLD=1f420ecaa5
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
git -C "$ROOT" cat-file -e "$OLD^:$K/ConfigsPage.kt" 2>/dev/null || git -C "$ROOT" fetch -q --depth=2 origin "$(git -C "$ROOT" rev-parse --verify -q "$OLD^{commit}" || echo 1f420ecaa5e5284bc6a3ada11bbabbef63603aa9)" 2>/dev/null || true
git -C "$ROOT" show "$OLD^:$K/ConfigsPage.kt" > "$W/old.kt" && git -C "$ROOT" show "$OLD^:$K/ShellBrokerPage.kt" > "$W/oldbroker.kt" \
  || { echo "ERROR the pre-#2271 sources are not in this clone -- unrun, not passing"; exit 1; }

check() { # check <dir holding FleetRows.kt ShellBrokerPage.kt ConfigsPage.kt>
python3 - "$W" "$1" <<'PY'
import re, sys
w, d = sys.argv[1:3]
old = open(w + "/old.kt").read()
cut = old[old.index('Head("Fleet token")'):]
token = cut[:cut.index("// ── AI ")]   # the token entry and the ADB Shell page
want = set(re.findall(r'"([^"\n]*)"', token)) | set(re.findall(r'"([^"\n]*)"', open(w + "/oldbroker.kt").read()))
want -= {"Fleet token", "shell-broker-arm"}
now = "".join(open(f"{d}/{f}").read() for f in ("FleetRows.kt", "ShellBrokerPage.kt"))
missing = sorted(s for s in want if f'"{s}"' not in now)
bad = [f"lost: {s}" for s in missing]
for need, why in (("Head(\"Fleet access\")", "no Fleet access row"), ("Head(\"Shell broker\")", "no Shell broker row"),
                  ("\"GH_TOKEN_REPO\"", "the GitHub token is not named GH_TOKEN_REPO"), ("PasswordVisualTransformation()", "the token is shown in clear"),
                  ("own.token = it", "the bearer entry is not saved"), ("gh.token = it", "GH_TOKEN_REPO is not saved"),
                  ("ShellClient.status(ctx)", "no live broker status"), ("ShellClient.openArmPage(ctx)", "no arm"), ("\"shell-broker-arm\"", "arm tag gone")):
    if need not in now: bad.append(why)
if "FleetAccessRow(); ShellBrokerRow()" not in open(d + "/ConfigsPage.kt").read(): bad.append("General does not draw the two rows")
if len(want) < 10: bad.append(f"only {len(want)} strings read from history")
print("\n".join(bad)); sys.exit(1 if bad else 0)
PY
}

FAILURES=0
if check "$ROOT/$K"; then echo "ok     nothing lost, both rows drawn"; else echo "FAIL   parity"; FAILURES=1; fi
mutant() { # label file find replace
    rm -rf "$W/m"; mkdir "$W/m"; cp "$ROOT/$K"/{FleetRows.kt,ShellBrokerPage.kt,ConfigsPage.kt} "$W/m/"
    python3 -c 'import sys; p,a,b=sys.argv[1:]; s=open(p).read(); assert a in s; open(p,"w").write(s.replace(a,b,1))' "$W/m/$2" "$3" "$4" \
        || { echo "FAIL   $1: mutation did not apply"; FAILURES=1; return; }
    if check "$W/m" >/dev/null 2>&1; then echo "FAIL   $1 stayed green"; FAILURES=1; else echo "ok     red: $1"; fi
}
mutant "a source message lost"   FleetRows.kt '"Using the token entered below."' '""'
mutant "arm button lost"         FleetRows.kt 'ShellClient.openArmPage(ctx)' 'Unit'
mutant "a broker line lost"      ShellBrokerPage.kt '"Installs and updates carry no confirmation tap."' '""'
mutant "bearer field lost"       FleetRows.kt '"Bearer token"' '""'
mutant "token name lost"         FleetRows.kt '"GH_TOKEN_REPO"' '"Token"'
mutant "rows not drawn"          ConfigsPage.kt 'FleetAccessRow(); ShellBrokerRow()' 'ShellBrokerRow()'
exit "$FAILURES"
