#!/bin/bash
# test-c3-webserver-service-pages-2156.sh -- #2156 each service has its own Status and Exposure pages; the Summary is one list.
#
#   F1 FIELD PARITY: every label the old Summary page drew for Pages / API / SSHD / ADB Shell / Server / VPN (data/service-status-fields.json,
#      frozen from the tree before the move) is still drawn by that service's table, and the table is the one the service's Status page draws
#      (ServicePages.kt), so no field disappeared; the old Summary's own labels are still on the new Summary.
#   N1 NAV: every service page is DECLARED in build.json::ui under its service's section, handled by servicePage(), and ServicePages.kt draws no
#      tab row, chip row or custom navigation (the shared nav draws the pages).
#   S1 SUMMARY: one list of the five services, each row with a status pill, a toggle and a tap-through to its own Status page.
#   E1 EXPOSURE: the five modes, the real-listener read (no mode read from config alone), the confirmation for web without auth, persistence.
#   Each check is run against a planted defect and must go red.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; APP="$(cd "$HERE/.." && pwd)"
KDIR=src-tauri/gen/android/app/src/main/java/com/diegonmarcos/cloudwebserver
fail=0

check() {   # $1 = tree root (the ac_cloud-c3-webserver dir)
python3 - "$1" <<'PY'
import json, re, sys
root = sys.argv[1]
K = root + "/src-tauri/gen/android/app/src/main/java/com/diegonmarcos/cloudwebserver/"
sys.path.insert(0, root + "/data")
import gen_service_status_fields as g
fx = json.load(open(root + "/data/service-status-fields.json"))["tables"]
status = open(K + "ui/StatusPage.kt").read(); sp = open(K + "ui/ServicePages.kt").read()
home = open(K + "ui/HomePage.kt").read(); shell = open(K + "ui/Shell.kt").read(); decl = open(K + "Decl.kt").read()
ui = json.load(open(root + "/build.json"))["ui"]
bad = []
cur = {n: g.labels(g.body(status, fn) or "") for n, fn in g.TABLES.items()}
call = {"Pages": "PagesTable", "API": "ApiTable", "SSHD": "SshdTable", "ADB Shell": "AdbTable", "Server": "ServerTable"}
for t, labels in fx.items():
    if t == "Summary":
        have = set(cur["Summary"]) | set(g.labels(home))
        miss = [l for l in labels if l not in have and l != "Summary"]
    else:
        miss = [l for l in labels if l not in cur[t]]
    for l in miss: bad.append("F1 field %r of the old %s table is no longer drawn" % (l, t))
for t, fn in call.items():
    if not re.search(r'->\s*%s\(h\.data' % fn, sp): bad.append("F1 the %s table is not drawn by its service's Status page" % t)
if "VpnTable(data" not in home: bad.append("F1 the VPN table is no longer on Home")
# N1
sec = {s["id"]: s for s in ui["sections"]}
want = {"pages": ["pages_status", "pages_exposure"], "api": ["api_status", "api_exposure"], "sshd": ["sshd_status", "sshd_exposure"],
        "adb_shell": ["adb_home", "adb_exposure"], "configs": ["server_status", "server_exposure"]}
for s, ids in want.items():
    have = [p["id"] for p in sec[s]["pages"]]
    for i in ids:
        if i not in have: bad.append("N1 page %s is not declared under %s in build.json::ui" % (i, s))
        if '"%s"' % i not in decl: bad.append("N1 Decl.kt has no constant for %s" % i)
        if i.upper().replace("-", "_") and ("PAGE_" + i.upper()) not in sp and i not in sp: bad.append("N1 servicePage() does not handle %s" % i)
if "servicePage(page)" not in shell: bad.append("N1 the shell does not route service pages")
for pat in ("ChipRow", "Chip(", "TabRow", "ScrollableTabRow", "FilterChip", "NavigationBar"):
    if pat in sp: bad.append("N1 ServicePages.kt draws its own navigation (%s)" % pat)
# S1
sm = g.body(status, "SummaryTable") or ""
for n in ("Server", "Pages", "API", "SSHD", "ADB Shell"):
    if 'SumService("%s"' % n not in status: bad.append("S1 the Summary list lacks %s" % n)
for need in ("ServiceRow(", "h.open(svc.section, svc.page)", "onToggle"):
    if need not in sm: bad.append("S1 the Summary lacks %s" % need)
dn = open(K + "commonMain/ui/Dense.kt").read()
for need in ("fun BigToggle", "fun StatusPill", "toggleable("):
    if need not in dn: bad.append("S1 Dense.kt lacks %s" % need)
if re.search(r'^\s*(PagesTable|ApiTable|SshdTable|AdbTable|ServerTable)\(data\)', home, re.M): bad.append("S1 Home still draws a per-service table")
# E1
rs = open(root + "/server/src/exposure.rs").read()
for need in ("fn detect(", "connect_timeout", "Mode::WebOpen", "CONFIRM_WEB_OPEN", "exposure.json", "fn api_exposure"):
    if need not in rs: bad.append("E1 exposure.rs lacks %s" % need)
if "configured(s.id)" in rs.split("pub fn detect(")[1].split("pub fn all_json")[0].split("let want = configured")[0]: bad.append("E1 detect reads the setting before probing")
if "ExposureTable(" not in home: bad.append("E1 the Summary has no Exposure Mode table")
for sv in ("server", "pages", "api", "sshd", "adb_shell"):
    if '"%s"' % sv not in rs: bad.append("E1 service %s missing in exposure.rs" % sv)
for m in ("local", "mesh_open", "mesh_auth", "web_auth", "web_open"):
    if '"%s"' % m not in rs: bad.append("E1 mode %s missing" % m)
if "AlertDialog(" not in sp or "Expose without auth" not in sp: bad.append("E1 no confirmation step for web without auth")
print("\n".join(bad)); sys.exit(1 if bad else 0)
PY
}

echo "== real tree"
out=$(check "$APP") || { echo "$out"; fail=1; }
[ -z "$out" ] && echo "  ok   F1 N1 S1 E1 hold on the real tree"

TMP=$(mktemp -d "${TMPDIR:-/tmp}/svcpages.XXXXXX"); trap 'rm -rf "$TMP"' EXIT
mut() {   # $1 name, $2 file (relative to APP), $3 python expression turning text into text
  rm -rf "$TMP/t"; mkdir -p "$TMP/t"; cp -R "$APP/." "$TMP/t/" 2>/dev/null
  python3 - "$TMP/t/$2" "$3" <<'PY'
import sys
p, expr = sys.argv[1], sys.argv[2]
s = open(p).read(); n = eval(expr, {"s": s})
assert n != s, "mutation did not change " + p
open(p, "w").write(n)
PY
  if [ $? -ne 0 ]; then echo "  FAIL mutation $1 could not be planted"; fail=1; return; fi
  if check "$TMP/t" >/dev/null 2>&1; then echo "  FAIL mutation $1 stayed green"; fail=1; else echo "  ok   mutation $1: red"; fi
}
echo "== mutations"
mut "a field dropped from the Pages table" "$KDIR/ui/StatusPage.kt" 's.replace("\"Depends on\", \"Server ON (switch above)", "\"Dep\", \"Server ON (switch above)")'
mut "the Status page stops drawing the API table" "$KDIR/ui/ServicePages.kt" 's.replace("Svc.API -> ApiTable(h.data)", "Svc.API -> Unit")'
mut "a page undeclared in build.json" "build.json" 's.replace("\"id\": \"sshd_exposure\"", "\"id\": \"sshd_x\"")'
mut "a custom chip row in a service page" "$KDIR/ui/ServicePages.kt" 's.replace("DActs { DAct(\"Refresh\"", "ChipRow { }\n        DActs { DAct(\"Refresh\"")'
mut "the Summary loses the toggle" "$KDIR/ui/StatusPage.kt" 's.replace("onToggle = { flip(svc.name, it) }", "onToggle = { }").replace("onToggle", "onTog")'
mut "the confirmation step removed" "$KDIR/ui/ServicePages.kt" 's.replace("Expose without auth", "Go")'
mut "Home draws the Pages table again beside the list" "$KDIR/ui/HomePage.kt" 's.replace("ExposureTable(h.tick, open)", "ExposureTable(h.tick, open)\n        PagesTable(data)")'
[ $fail -eq 0 ] && echo "test-c3-webserver-service-pages-2156: all green" || { echo "test-c3-webserver-service-pages-2156: FAILED"; exit 1; }
