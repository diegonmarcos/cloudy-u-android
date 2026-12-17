#!/usr/bin/env bash
# #2006 the Auth sub-pages are wired in the NATIVE tabs (static guard beside the Robolectric AuthNativeTest, which CI runs):
#   A1 build.json::ui: api has Auth; sshd has Doors FIRST then Auth; subpages declares api+sshd auth routes served by app.rs
#   A2 Kotlin: SshdSection dispatches Doors (SshdPage) and Auth (AuthSubPage), Shell.kt calls SshdSection, the Auth pages refresh every 5 s
#   M  a mutation of each goes red.
set -uo pipefail
APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
K=src-tauri/gen/android/app/src/main/java/com/diegonmarcos/cloudwebserver/ui
FAILURES=0
pass() { echo "  PASS  $*"; }
fail() { echo "  FAIL  $*"; FAILURES=$((FAILURES + 1)); }
check() { python3 - "$1" <<'PY'
import json, sys
r = sys.argv[1]; e = []
bj = json.load(open(r + "/build.json")); secs = {s["id"]: s for s in bj["ui"]["sections"]}
svc = set(bj["ui"].get("service_pages", []))   # #2156 each service's own Status / Exposure pages follow the declared ones
if "auth" not in [p["id"] for p in secs["api"]["pages"]]: e.append("api tab has no Auth page")
if [p["id"] for p in secs["sshd"].get("pages", []) if p["id"] not in svc] != ["doors", "sshd-auth"]: e.append("sshd tab is not Doors, Auth (page id sshd-auth: unique in the app, N12)")
app = open(r + "/server/src/app.rs").read()
for tab in ("api", "sshd"):
    sp = [s for s in bj["subpages"] if s["tab"] == tab and s["id"] == "auth"]
    if not sp or ('path: "%s"' % sp[0]["route"]) not in app: e.append(tab + " auth subpage has no served route")
k = r + "/src-tauri/gen/android/app/src/main/java/com/diegonmarcos/cloudwebserver/ui/"
sshd = open(k + "SshdPage.kt").read(); shell = open(k + "Shell.kt").read(); pp = open(k + "PagesPage.kt").read(); api = open(k + "ApiPage.kt").read()
if "Decl.PAGE_DOORS, null -> SshdPage()" not in sshd or 'AuthSubPage("sshd")' not in sshd: e.append("SshdSection does not dispatch Doors and Auth")
if "SshdSection(page)" not in shell: e.append("Shell does not open SshdSection")
if "delay(5000)" not in pp or "AuthLive(bump)" not in pp or "AuthLive(bump)" not in api: e.append("the Auth pages do not refresh every 5 s")
print("\n".join("    " + x for x in e)); sys.exit(1 if e else 0)
PY
}
if check "$APP"; then pass "A1-A2 Auth is on the native API and SSHd tabs, Doors stays first on SSHd"; else fail "A1-A2"; fi
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mutate() { local t="$1" f="$2" a="$3" b="$4" d="$W/m$RANDOM"; mkdir -p "$d/server/src" "$d/$K"; cp "$APP/build.json" "$d/"; cp "$APP/server/src/app.rs" "$d/server/src/"; cp "$APP/$K"/*.kt "$d/$K/"
  python3 - "$d/$f" "$a" "$b" <<'PY' || { fail "M '$t' did not apply"; return; }
import sys
p, a, b = sys.argv[1:4]; s = open(p).read(); n = s.replace(a, b, 1); assert n != s; open(p, "w").write(n)
PY
  if check "$d" >/dev/null 2>&1; then fail "M '$t' stayed GREEN"; else pass "M '$t' goes red"; fi; }
mutate "api Auth tab dropped"     build.json '"id": "auth",
            "label": "Auth",
            "icon": "verified_user",
            "pages": []
          },
          {
            "id": "api_status"' '"id": "x",
            "label": "Auth",
            "icon": "verified_user",
            "pages": []
          },
          {
            "id": "api_status"'
mutate "sshd Doors dropped"       build.json '"id": "doors"' '"id": "doorz"'
mutate "sshd Auth route unserved" server/src/app.rs '"/__app__/api/sub/sshd-auth"' '"/__app__/api/sub/sshd-gone"'
mutate "Shell not opening SshdSection" "$K/Shell.kt" 'SshdSection(page)' 'SshdPage()'
mutate "SshdSection no Auth"      "$K/SshdPage.kt" 'Decl.PAGE_SSHD_AUTH -> AuthSubPage("sshd")' 'Decl.PAGE_SSHD_AUTH -> SshdPage()'
mutate "no 5 s refresh"           "$K/PagesPage.kt" 'delay(5000)' 'delay(5000000)'
[ "$FAILURES" -eq 0 ] && { echo "test-c3-webserver-auth-native: all green"; exit 0; } || { echo "test-c3-webserver-auth-native: $FAILURES FAILED"; exit 1; }
