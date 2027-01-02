#!/usr/bin/env bash
# test-superintel-router-page - #2544: Context > Cloudy Router reads list_servers (the probe's `list`) and drops nothing it showed.
#   R1  every field the page showed before the three views is still drawn: the status counts, the router note and tool names,
#       "Routes to" with connected/total per area, the denied lines, the auth line, Check again, the cause of no answer
#   R2  the approved mock's parts are drawn: live line, three views, connected servers, marketplace (filter, state chips,
#       connect text, endpoint source, Connect), routes bars and status line
#   R3  the page's strings exist
# then plants a mutation per part in a scratch copy and requires RED for each.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }
PAGE=app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel/ui/McpPages.kt
STR=app/src/commonMain/composeResources/values/strings.xml

check() {   # check <app root> [drop] -> prints FAIL lines, exit 1 on any; `drop` removes one needle first (the mutation)
  python3 -I - "$1/$PAGE" "$1/$STR" "${2:-}" <<'PY'
import re, sys
page, strings, drop = open(sys.argv[1]).read(), open(sys.argv[2]).read(), sys.argv[3]
NEEDLES = """counts(dir, all, up, why)
dir.router.note
dir.router.tools.joinToString
Res.string.mcp_routes_to
McpTags.AREA + a.page
${t.connected} / ${t.total}
onOpen(a.page)
"$name: $why"
Res.string.mcp_auth, dir.router.auth
Res.string.mcp_check_again
probe.failure
Res.string.mcp_no_answer
Res.string.mcp_answered
Res.string.mcp_live_counts
Res.string.mcp_tab_connected
Res.string.mcp_tab_market
Res.string.mcp_tab_routes
Res.string.mcp_tool_count
Res.string.mcp_addresses_down
Res.string.mcp_denied_line
McpTags.FILTER
Res.string.mcp_chip_needs_login
Res.string.mcp_chip_no_endpoint
Res.string.mcp_chip_down
dir.shelves(it, query, chip)
m.connect
Res.string.mcp_source, m.source
Res.string.mcp_connect
LinearProgressIndicator
Res.string.mcp_status_line
McpDirectory.listing(body)""".split("\n")
if drop: page = page.replace(drop, "")
bad = ["FAIL R1/R2 the page no longer has: " + n for n in NEEDLES if not re.search(re.escape(n) + r"(?![A-Za-z_])", page)]
have = set(re.findall(r'<string name="(mcp_[a-z_]+)"', strings))
bad += ["FAIL R3 no string " + n for n in sorted(set(re.findall(r"Res\.string\.(mcp_[a-z_]+)", page)) - have)]
for b in bad: print(b)
if drop == "?list": print("\n".join(NEEDLES))
sys.exit(1 if bad else 0)
PY
}

fail=0
if out=$(check "$APP"); then echo "ok   every field of before and every part of the mock is drawn"; else echo "$out"; fail=1; fi

mapfile -t PARTS < <(check "$APP" "?list")
for n in "${PARTS[@]}"; do
  [ -n "$n" ] || continue
  if check "$APP" "$n" >/dev/null; then echo "FAIL mutant survived: dropping $n"; fail=1; else echo "ok   mutant caught: $n"; fi
done
[ "${#PARTS[@]}" -gt 10 ] || { echo "FAIL no mutants ran"; fail=1; }
exit $fail
