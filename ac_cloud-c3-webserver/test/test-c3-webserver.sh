#!/usr/bin/env bash
# ╔═════════════════════════════════════════════════════════════════╗
# ║ cloud-c3-webserver — the file view is the shared one, the app is  ║
# ║ five tabs around it, native Compose over the Rust core (#1682).   ║
# ╚═════════════════════════════════════════════════════════════════╝
#
# THE FAILURES THIS EXISTS FOR. (1) :8002 served a custom file browser and renderers the owner never
# asked for; the owner's rule is ONE web UI for the whole fleet, the Linux my-webserver's, served by
# ONE shared server (ab_cloud-libs-shared/libs/fleet-webserver). (2) The fix for (1) took the whole
# app with it: it opened straight onto the one served page and Pages, API, Home and Configs were
# gone, with every check still green. (3) An earlier APK in this family shipped pages that drew "not
# built yet" behind green checks. (4) A rename that leaves one copy of the old name behind publishes
# to the wrong asset, package or workflow, and the guard for that is a ledger, not a hope.
#
#   T1  THE FILE VIEW IS THE SHARED SERVER'S. server/ui holds diag.html (:8003) and shell.html
#       (/__app__/) only; server/src holds about, apis, app, auth, crashes, diag, dns, engines, lib, meshlogs, repos, serving and sub only; every
#       route this crate answers is under /__app__/ (or is the :8003 page); no file-browser code in the
#       shell; the crate depends on the shared server by path and serves the drive through
#       drive_handler over fleet_webserver::handler. (That the shared server IS the Linux UI is
#       test-c3-webserver-shared.sh's business, and that it renders is test-c3-webserver-render.sh's.)
#   T7  NAVIGATION STRUCTURE. The bottom nav is exactly Pages, API, Home, SSHd, ADB Shell (#1677; Configs is the top-bar gear's page), each routed at
#       /__app__/tab/<id> with a view in the shell; the SSHd tab embeds the file view at / below the SSH doors; the native
#       app (#1682) draws the same five from build.json::ui and opens on its shell, never straight onto one served page.
#   T4  NO PLACEHOLDER IN A SHIPPED PAGE: no not-built wording in ui/ or src/.
#   T5  NATIVE SHAPE (#1682 P1, was the Tauri shape). build.json::native maps every shipped ABI to a Rust
#       triple and an NDK clang prefix; the core crate's [lib] is the declared lib_name, a cdylib that links the
#       server crate, with no Tauri dependency and no tauri.conf.json; nativeAttach binds the servers before it
#       installs the bridge; lib.rs takes port and root from build.json via build.rs; the storage grant is asked
#       the fleet way (perms.needs storage_read, first_run libs:perms); MainActivity keeps the JNI binding; the gradle reads build.json for identity, SDK levels,
#       label, the nav declaration and the admin port; the one declared keep-alive service, no exec, no server
#       binary, no rootfs or Tauri residue. (Where Kotlin may live is test-c3-webserver-native.sh.)
#   T6  RENAME LEDGER. The retired spellings (the old cloud- id without the c3-
#       family, its asset and image names) appear nowhere in this app.
#   M   mutation-proof: each defect above is planted in a copy and shown red.
#
# OWN-SOURCE ONLY: reads this application's directory and nothing else.
# python3, grep, jq.
set -uo pipefail

APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
FAILURES=0
pass() { echo "  PASS  $*"; }
fail() { echo "  FAIL  $*"; FAILURES=$((FAILURES + 1)); }
for tool in python3 node grep jq; do
  command -v "$tool" >/dev/null 2>&1 || { echo "ERROR $tool absent — a verdict from a missing tool is not a verdict"; exit 1; }
done
for f in "$APP/build.json" "$APP/server/src/lib.rs" "$APP/server/src/app.rs" "$APP/server/ui/diag.html" "$APP/server/ui/shell.html" \
         "$APP/core/src/lib.rs" "$APP/core/Cargo.toml" "$APP/src-tauri/gen/android/app/build.gradle.kts"; do
  [ -f "$f" ] || { echo "ERROR missing source: $f — this tester is unrun, not passing"; exit 1; }
done

# ── t1 <app> : the file view is the shared server's; the app's own pages live under /__app__/ ONLY ──
t1() {
  python3 - "$1" <<'PY'
import glob, os, re, sys
app = sys.argv[1]
bad = []
ui = sorted(os.listdir(os.path.join(app, "server/ui"))) if os.path.isdir(os.path.join(app, "server/ui")) else []
if ui != ["diag.html", "shell.html"]:
    bad.append("server/ui holds %r; the only pages this app may carry are diag.html (:8003) and shell.html (/__app__/): the file view at / is the shared Linux UI" % ui)
src = sorted(os.path.basename(p) for p in glob.glob(os.path.join(app, "server/src/*.rs")))
want = ["a11y.rs", "about.rs", "apis.rs", "app.rs", "auth.rs", "crashes.rs", "diag.rs", "dns.rs", "door.rs", "engines.rs", "exposure.rs", "ipc.rs", "jump.rs", "lib.rs", "meshlogs.rs", "meshmcp.rs", "peers.rs", "power.rs", "repos.rs", "roots.rs", "selfui.rs", "served.rs", "serving.rs", "sshd.rs", "sshd_status.rs", "sub.rs", "topology.rs"]   # a11y.rs (#2277): the accessibility path of the mesh screen tools, no file-view route; exposure.rs (#2156): the per-service Exposure Mode (real-listener read, mode changer, the Server / Pages mesh and web listeners; app routes under /__app__/ or the mesh listener, never the file view); peers.rs (#2156): the peers.* phone tools of the mesh MCP (forwarded to the IPC gateway and the SuperApp gateway); ipc.rs (#1495/#1580): the unified IPC holder — the mesh listener's /ipc/<app>/<route> gateway and its centralized per-peer, per-route ACL over the declared registry, not a file-view route; topology.rs: the mesh topology app page under /__app__/, not a file-view route; sshd_status.rs (#1746): the real sshd state probes (banner round trips, verdict), no route; sshd.rs: the webserver's own embedded russh sshd (mesh-gated, pubkey only), not an HTTP route; door.rs / jump.rs (#1565): the SSH door supervisor and the jump-host helpers, app logic under /__app__/ with no file-view route; crashes.rs: libs:core's local crash sink (#1122), an app route under /__app__/, not a file-view route; apis/sub/meshlogs/repos (#1490): the API and Pages sub-pages, the mesh /logs route and the repo sites (served.rs: the Pages tab list, add form and undeclared checker, app routes under /__app__/; power.rs #1503: the Server / Keep alive state machine; roots.rs #1677: the Pages tab roots, /__app__/api/roots, /__app__/root/<id>/ and the ADB Shell link, app routes under /__app__/ served through repos.rs), app routes under /__app__/ or the mesh listener's own /logs and /endpoints
if src != want:
    bad.append("server/src holds %r, want exactly %r (no routes/render/files of the file view: those are the shared server's)" % (src, want))
cargo = open(os.path.join(app, "server/Cargo.toml")).read()
if not re.search(r'^fleet-webserver\s*=\s*\{\s*path\s*=\s*"\.\./\.\./ab_cloud-libs-shared/libs/fleet-webserver"', cargo, re.M):
    bad.append("server/Cargo.toml does not depend on the shared web server by path")
for p in sorted(glob.glob(os.path.join(app, "server/src/*.rs"))):
    body = re.split(r"#\[cfg\(test\)\]", open(p).read())[0]
    body = re.sub(r"//.*", "", body)
    for lit in re.findall(r'"(/__[a-z_-]+__[^"]*)"', body):
        if os.path.basename(p) == "repos.rs" and lit.startswith("/__api__/ls?"):
            continue   # #1490 a CLIENT call to a terminal's own shared server (to list its repos), not a route this crate answers
        if lit.startswith("/__app__") or lit in ("/__diag__",) or lit.startswith("/__api__/diag/") or lit in ("/__api__/health", "/__api__/serving"):
            continue
        bad.append("%s spells the route %r: the file view's routes belong to the shared server, this crate answers /__app__/ only" % (os.path.relpath(p, app), lit))
    if re.search(r"include_str!\(\"\.\./ui/(?!diag\.html|shell\.html)", body):
        bad.append("%s embeds a page other than diag.html / shell.html" % os.path.relpath(p, app))
lib = open(os.path.join(app, "server/src/lib.rs")).read()
if "fleet_webserver::handler" not in lib or "drive_handler(" not in lib:
    bad.append("server/src/lib.rs does not serve the drive through drive_handler over fleet_webserver::handler")
appsrc = open(os.path.join(app, "server/src/app.rs")).read()
for path in re.findall(r'path: "([^"]+)"', re.split(r"#\[cfg\(test\)\]", appsrc)[0]):
    if not (path == "/__app__" or path.startswith("/__app__/")):
        bad.append("app.rs routes %r, outside /__app__/: it would shadow the shared file server" % path)
shell = open(os.path.join(app, "server/ui/shell.html")).read()
for needle in ("/__api__/ls", "/__api__/read", "/__api__/search", "loadDir("):
    if needle in shell:
        bad.append("shell.html carries file-browser code (%s): the file view is the shared UI, embedded unchanged" % needle)
for b in bad:
    print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# ── t7 <app> : NAVIGATION STRUCTURE. The app is five tabs, the file view is one of them ─────────────
# THE FAILURE THIS EXISTS FOR: a change made the app open straight onto the one served page and the
# rest of its structure (Pages, API, Home, Configs) vanished with no check going red.
t7() {
  python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]
bad = []
src = open(os.path.join(app, "server/src/app.rs")).read()
body = re.split(r"#\[cfg\(test\)\]", src)[0]
rows = re.findall(r'Route \{ kind: Kind::(\w+), path: "([^"]+)", tab: (None|Some\("([^"]+)"\))', body)
tabs = [r[3] for r in rows if r[3]]
# #1677 the bottom nav is Pages, API, Home, SSHd, ADB Shell; Configs is still a tab page, reached from the top bar's gear (TOP_BAR).
top = re.search(r'pub const TOP_BAR: &\[&str\] = &\[([^\]]*)\]', body)
top = re.findall(r'"([^"]+)"', top.group(1)) if top else []
bottom = [r[3] for r in rows if r[3] and r[1] not in top]
if bottom != ["Pages", "API", "Home", "SSHd", "ADB Shell"]:
    bad.append("the bottom nav is %r, want Pages, API, Home, SSHd, ADB Shell" % bottom)
if top != ["/__app__/tab/configs"] or "Configs" not in tabs:
    bad.append("Configs is not the top bar's tab page (TOP_BAR %r)" % top)
if "$gear.addEventListener('click', function () { show('configs', true); });" not in open(os.path.join(app, "server/ui/shell.html")).read():
    bad.append("the top bar's gear no longer opens Configs")
for r in rows:
    if r[3] and r[1] != "/__app__/tab/" + r[3].lower().replace(" ", "-"):
        bad.append("tab %s is routed at %s" % (r[3], r[1]))
shell = open(os.path.join(app, "server/ui/shell.html")).read()
if re.search(r'<iframe id="fileview"', shell) or "<h2>Files</h2>" in shell:
    bad.append("the stale Files table/iframe is back in the SSHd tab")
for view in ("pages:", "api:", "home:", "sshd:", "configs:", "'adb-shell':"):
    if view not in shell:
        bad.append("shell.html has no view for the %s tab" % view[:-1])
# #1682 the native app draws the same five bottom tabs (build.json::ui.bottom_nav, the shell's ids with '-' as '_') and opens on its
# shell (ui.default_section is a bottom section), never straight onto one served page; Configs is behind the top bar's gear.
ui = json.load(open(os.path.join(app, "build.json"))).get("ui") or {}
if ui.get("bottom_nav") != ["pages", "api", "sshd", "adb_shell"]:
    bad.append("the native bottom nav (build.json::ui.bottom_nav) is %r, not Pages, API, SSHd, ADB Shell (#2499 Home is in the first row)" % ui.get("bottom_nav"))
if ui.get("default_section") != "home" or "home" not in [x.get("id") for x in ui.get("sections") or []]:
    bad.append("the native app does not open on a bottom-nav section of its shell")
home_kt = open(os.path.join(app, "src-tauri/gen/android/app/src/main/java/com/diegonmarcos/cloudwebserver/ui/HomePage.kt")).read()
if "FleetHomeGrid(Decl.nav.sections" not in home_kt or any(k not in home_kt for k in ("SummaryTable(data)", "ExposureTable(h.tick, open)", "VpnTable(data, h.vpn)", "c3_home_export")):
    bad.append("Home must draw the generated grid above all of its former tables (#2499)")
if "configs" in (ui.get("bottom_nav") or []) or "configs" not in [x.get("id") for x in ui.get("sections") or []]:
    bad.append("Configs must be a declared section behind the top bar's gear, not a bottom tab")
for b in bad:
    print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# ── t4 <app> : no placeholder in a shipped tab ─────────────────────────────
t4() {
  local hits
  # `placeholder=` is the HTML attribute.
  hits="$(grep -rniE "not built( yet)?|coming soon|placeholder|TODO_PAGE|under construction|lorem ipsum" "$1/server/ui" "$1/server/src" 2>/dev/null | grep -v "^.*://" | grep -viE "placeholder=" || true)"
  if [ -n "$hits" ]; then printf '    %s\n' "$hits"; return 1; fi
  return 0
}

# ── t5 <app> : the native shape (#1682 P1) ────────────────────────────────
t5() {
  python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]
bj = json.load(open(os.path.join(app, "build.json")))
bad = []
def read(rel):
    p = os.path.join(app, rel)
    return open(p).read() if os.path.isfile(p) else ""
nat = bj.get("native") or {}
if "tauri" in bj:
    bad.append("build.json still carries a 'tauri' block - the Tauri host is retired (#1682)")
for v in bj["release"]["variants"]:
    for abi in v["abis"]:
        t = (nat.get("targets") or {}).get(abi) or {}
        if not str(t.get("rust", "")).endswith("-linux-android") or not str(t.get("clang", "")).endswith("-linux-android"):
            bad.append("build.json::native.targets[%s] = %r has no Android Rust triple / NDK clang prefix" % (abi, t))
for stale in ("server", "bake"):
    if stale in bj:
        bad.append("build.json still carries a %r block — the exec'd binary and the rootfs are retired" % stale)
crate = nat.get("crate_dir", "")
cargo = read(os.path.join(crate, "Cargo.toml"))
if not re.search(r'\[lib\][^\[]*name\s*=\s*"%s"' % re.escape(nat.get("lib_name", "\0")), cargo, re.S):
    bad.append("%s/Cargo.toml [lib] name is not build.json::native.lib_name — the app would load a library that is not there" % crate)
if not re.search(r'crate-type\s*=\s*\[[^\]]*"cdylib"', cargo):
    bad.append("%s/Cargo.toml does not build a cdylib — nothing for Android to load" % crate)
if not re.search(r'c3-webserver\s*=\s*\{\s*path\s*=\s*"\.\./%s"' % re.escape(nat.get("server_crate", "\0")), cargo):
    bad.append("%s/Cargo.toml does not link the server crate build.json::native.server_crate names" % crate)
if re.search(r'^\s*(tauri|tauri-build|wry)\s*=', cargo, re.M) or os.path.exists(os.path.join(app, "src-tauri/tauri.conf.json")) or os.path.exists(os.path.join(app, crate, "tauri.conf.json")):
    bad.append("a Tauri dependency or tauri.conf.json is back — the UI is the native Compose app (#1682)")
lib = re.sub(r"//.*", "", read(os.path.join(crate, "src/lib.rs")))
att = lib.split("MainActivity_nativeAttach(")[1] if "MainActivity_nativeAttach(" in lib else ""
if not att or att.find("start_servers()") < 0 or att.find("bridge::install(") < 0 or att.find("start_servers()") > att.find("bridge::install("):
    bad.append("core/src/lib.rs must export MainActivity_nativeAttach, binding the servers (start_servers) before installing the bridge")
if "c3_webserver::start(" not in lib:
    bad.append("core/src/lib.rs does not start the server crate")
if 'env!("C3_WEBSERVER_PORT")' not in lib or 'env!("C3_WEBSERVER_SERVE_ROOT")' not in lib:
    bad.append("core/src/lib.rs does not take port and root from build.json (env! set by build.rs)")
if re.search(r"\b%d\b" % bj["runtime"]["port"], lib) or bj["runtime"]["serve_root"] in lib:
    bad.append("core/src/lib.rs types the port or the root — they come from build.json::runtime")
if "build.json" not in read(os.path.join(crate, "build.rs")):
    bad.append("core/build.rs does not read build.json")
proj = nat.get("android_project", "")
pkg_dir = os.path.join(proj, "app/src/main/java", bj["android"]["application_id"].replace(".", "/"))
act = read(os.path.join(pkg_dir, "MainActivity.kt"))
perms = bj.get("perms") or {}
if "storage_read" not in (perms.get("needs") or []) or perms.get("first_run") != "libs:perms" or "requestPermissions" in act:
    bad.append("the storage grant is not asked the fleet way (build.json::perms.needs storage_read, first_run libs:perms, no ask in MainActivity) — the served root would be unreadable")
if "external fun nativeAttach" not in act or "fun syncKeepAlive" not in act:
    bad.append("MainActivity.kt lost the JNI binding (nativeAttach) or the keep-alive sync the core calls")
gradle = read(os.path.join(proj, "app/build.gradle.kts"))
for want, why in ((r'JsonSlurper\(\)\s*\.parse\(\s*file\("[^"]*build\.json"\)', "read build.json"),
                  (r'applicationId\s*=\s*androidJson\["application_id"\]', "take applicationId from build.json"),
                  (r'namespace\s*=\s*androidJson\["application_id"\]', "take the namespace from build.json"),
                  (r'targetSdk\s*=\s*\(androidJson\["target_sdk"\]', "take targetSdk from build.json"),
                  (r'resValue\("string",\s*"app_name",\s*buildJson\["display_name"\]', "set the launcher label from build.json::display_name"),
                  (r'useLegacyPackaging\s*=\s*true', "store the Rust library compressed (the size budget)"),
                  (r'manifestPlaceholders\["usesCleartextTraffic"\]\s*=\s*"true"', "allow cleartext to the loopback server in every build type"),
                  (r'id\("org\.jetbrains\.kotlin\.plugin\.compose"\)', "build the Compose UI"),
                  (r'buildConfigField\("int",\s*"ADMIN_PORT"', "bake the admin port from build.json::runtime.port"),
                  (r'buildConfigField\("String",\s*"UI_BOTTOM_NAV"', "bake the nav declaration build.json::ui")):
    if not re.search(want, gradle):
        bad.append("%s/app/build.gradle.kts does not %s" % (proj, why))
if not os.path.isdir(os.path.join(app, pkg_dir)):
    bad.append("%s is missing — the package dir must match the identifier" % pkg_dir)
manifest = read(os.path.join(proj, "app/src/main/AndroidManifest.xml"))
if "android.permission.READ_EXTERNAL_STORAGE" not in manifest:
    bad.append("the manifest does not declare READ_EXTERNAL_STORAGE")
# The one declared Android component pair: the keep-alive foreground service and its boot receiver
# (build.json::serving.keepalive). Anything else hand-written in the manifest is still refused.
ka = (json.loads(read("build.json")).get("serving") or {}).get("keepalive") or {}
services = re.findall(r'<service\b[^>]*android:name="([^"]+)"', manifest)
receivers = re.findall(r'<receiver\b[^>]*android:name="([^"]+)"', manifest)
pkg_id = bj["android"]["application_id"]
def full(n): return pkg_id + n if n.startswith(".") else n
# #2277: plus the owner-enabled accessibility service (bound by Android only), nothing else.
if [full(n) for n in services] != [ka.get("service"), pkg_id + ".C3AccessibilityService"]:
    bad.append("the manifest's services %r are not build.json::serving.keepalive.service %r and the #2277 accessibility service" % (services, ka.get("service")))
# #2156: plus the declared, non-exported host-action receiver (build.json::serving.host_action), nothing else.
ha = (json.loads(read("build.json")).get("serving") or {}).get("host_action") or {}
want_rx = [ka.get("receiver")] + ([ha["receiver"]] if ha.get("receiver") else [])
if sorted(full(n) for n in receivers) != sorted(want_rx):
    bad.append("the manifest's receivers %r are not exactly build.json::serving.keepalive.receiver + host_action.receiver %r" % (receivers, want_rx))
if ha.get("receiver") and ha.get("exported") is False:
    _m = re.search(r'<receiver\b[^>]*android:name="\.?%s"[^>]*>' % re.escape(ha["receiver"].rsplit(".", 1)[1]), manifest)
    if not _m or 'android:exported="false"' not in _m.group(0):
        bad.append("the host-action receiver must be declared android:exported=\"false\"")
for want in ("android.permission.FOREGROUND_SERVICE", "android.permission.RECEIVE_BOOT_COMPLETED",
             "android.intent.action.BOOT_COMPLETED", "android.intent.action.MY_PACKAGE_REPLACED"):
    if want not in manifest:
        bad.append("the manifest does not declare %s — the servers would not start at boot or after an update" % want)
_ka = re.search(r'<service\b[^>]*KeepAliveService"[^>]*>', manifest)
if ka.get("permission") and (not _ka or 'android:permission="%s"' % ka["permission"] not in _ka.group(0)):
    bad.append("the keep-alive service is not guarded by %s — any app could start it" % ka.get("permission"))
if "KeepAliveService_nativeStart" not in lib:
    bad.append("core/src/lib.rs does not export KeepAliveService_nativeStart — the service would have no servers to keep alive")
for stale in ("resolve_runtime.py", "test/test-webserver-rootfs.sh", "app", "settings.gradle", "build.gradle", "src-tauri/src", "src-tauri/Cargo.toml"):
    if os.path.exists(os.path.join(app, stale)):
        bad.append("%s still exists — the Kotlin shell / Route D / Tauri residue" % stale)
for b in bad:
    print("    " + b)
sys.exit(1 if bad else 0)
PY
}

# ── t6 <app> : rename ledger ───────────────────────────────────────────────
t6() {
  # The retired spellings, assembled so this file does not itself trip the grep.
  local old_id="cloud-web""server" old_asset="Cloud-Web""Server" hits
  hits="$(grep -rnI --exclude-dir=test --exclude-dir=target --exclude-dir=build --exclude-dir=dist --exclude-dir=.gradle \
           -e "$old_id" -e "$old_asset" "$1" 2>/dev/null || true)"
  if [ -n "$hits" ]; then printf '    %s\n' "$hits"; return 1; fi
  jq -e --arg n "$(basename "$1" | sed 's/^ac_//')" '.name == $n' "$1/build.json" >/dev/null 2>&1 \
    || { echo "    build.json::name is not the directory's name without ac_ — the fleet id would not match"; return 1; }
  return 0
}

echo "── cloud-c3-webserver ──"
t1 "$APP" && pass "T1 the file view is the shared server's: the app's own pages answer /__app__/ only, no file-browser code of its own" || fail "T1 the app shadows or reimplements the file view"
t7 "$APP" && pass "T7 navigation structure: five bottom tabs Pages, API, Home, SSHd, ADB Shell and Configs behind the top-bar gear, the file view is inside the SSHd tab, the app opens on the shell" || fail "T7 the app lost its navigation structure"
t4 "$APP" && pass "T4 no placeholder wording in a shipped tab" || fail "T4 a shipped tab can render a placeholder"
t5 "$APP" && pass "T5 native shape (#1682): ABIs mapped, the Rust core a cdylib linking the server crate, no Tauri, bind before bridge, identity and nav from build.json, storage asked, no residue" || fail "T5 the native shape is broken"
t6 "$APP" && pass "T6 rename ledger clean: no retired spelling anywhere in this app" || fail "T6 a retired spelling survives"

# ── M: mutation-proof ──────────────────────────────────────────────────────
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
mutate() {
  local title="$1" check="$2" mut="$3" copy="$WORK/m$RANDOM$RANDOM"
  mkdir -p "$copy"; cp -R "$APP/." "$copy/"
  rm -rf "$copy/server/target" "$copy/core/target" "$copy/build" "$copy/dist" \
         "$copy/src-tauri/gen/android/app/build" "$copy/src-tauri/gen/android/build" "$copy/src-tauri/gen/android/.gradle"
  "$mut" "$copy" || { fail "M: mutation '$title' did not apply — a mutation that does not mutate proves nothing"; return; }
  if "$check" "$copy" >/dev/null 2>&1; then fail "M: '$title' stayed GREEN — the check is vacuous"; else pass "M: '$title' goes red"; fi
}
m_placeholder() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/server/ui/diag.html"; s=open(p).read()
new=s.replace('<body>', '<body><div>not built yet</div>',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_custom_page() { printf '<!doctype html><nav>Pages API Home</nav>' > "$1/server/ui/browse.html"; }
m_drop_adb_tab() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/server/src/app.rs"; s=open(p).read()
new=s.replace('tab: Some("ADB Shell")','tab: None',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_configs_bottom() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/server/src/app.rs"; s=open(p).read()
new=s.replace('pub const TOP_BAR: &[&str] = &["/__app__/tab/configs"];','pub const TOP_BAR: &[&str] = &[];',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_drop_files_tab() { python3 - "$1" <<'PY'
import sys,re; p=sys.argv[1]+"/server/src/app.rs"; s=open(p).read()
new=s.replace('tab: Some("SSHd")','tab: None',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_open_on_file_view() { python3 - "$1" <<'PY'
import sys,json; p=sys.argv[1]+"/build.json"; d=json.load(open(p))
d["ui"]["bottom_nav"]=[x for x in d["ui"]["bottom_nav"] if x!="sshd"]; json.dump(d,open(p,"w"),indent=2)
PY
}
m_route_outside_prefix() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/server/src/app.rs"; s=open(p).read()
new=s.replace('path: "/__app__/api/config"','path: "/__api__/ls"',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_fileview_copy() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/server/ui/shell.html"; s=open(p).read()
new=s.replace("(data.other.length ? renderOther(data.other) : '') +","(data.other.length ? renderOther(data.other) : '') + '<section><h2>Files</h2><iframe id=\"fileview\" class=\"inline\" title=\"Files\" src=\"/\"></iframe></section>' +",1)
assert new!=s; open(p,"w").write(new)
PY
}
m_route_in_lib() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/server/src/lib.rs"; s=open(p).read()
new=s.replace('"/__api__/health" =>', '"/__tab__/pages" => Resp::text(200, "planted"),\n        "/__api__/health" =>')
assert new!=s; open(p,"w").write(new)
PY
}
m_own_renderer() { printf 'pub fn page() {}\n' > "$1/server/src/render.rs"; }
m_drop_shared_dep() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/server/Cargo.toml"; s=open(p).read()
new=s.replace('fleet-webserver = {','fleet-webserver-gone = {')
assert new!=s; open(p,"w").write(new)
PY
}
m_no_legacy_packaging() { python3 - "$1" <<'PY'
import sys,re; p=sys.argv[1]+"/src-tauri/gen/android/app/build.gradle.kts"; s=open(p).read()
new=re.sub(r"useLegacyPackaging\s*=\s*true", "useLegacyPackaging = false", s)
assert new!=s; open(p,"w").write(new)
PY
}
m_extra_service() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/src-tauri/gen/android/app/src/main/AndroidManifest.xml"; s=open(p).read()
new=s.replace('<provider','<service android:name=".Evil" android:exported="true" />\n        <provider',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_no_boot() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/src-tauri/gen/android/app/src/main/AndroidManifest.xml"; s=open(p).read()
new=s.replace('android.intent.action.BOOT_COMPLETED','android.intent.action.NOPE',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_unguarded_service() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/src-tauri/gen/android/app/src/main/AndroidManifest.xml"; s=open(p).read()
new=s.replace('android:permission="com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"','',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_old_asset() { python3 - "$1" <<'PY'
import sys,json; p=sys.argv[1]+"/build.json"; d=json.load(open(p))
d["release"]["gh_release"]["asset_name"]="Cloud-Web"+"Server.apk"; json.dump(d,open(p,"w"),indent=2)
PY
}
m_rust_port() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/core/src/lib.rs"; s=open(p).read()
new=s.replace('env!("C3_WEBSERVER_PORT").parse()?', '"8002".parse()?')
assert new!=s; open(p,"w").write(new)
PY
}
m_tauri_back() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/core/Cargo.toml"; s=open(p).read()
new=s.replace('c3-webserver = { path','tauri = { version = "2" }\nc3-webserver = { path',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_bridge_before_bind() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/core/src/lib.rs"; s=open(p).read()
a='    let port = start_servers().unwrap_or(0);\n    bridge::install(&mut env, &activity);'
new=s.replace(a,'    bridge::install(&mut env, &activity);\n    let port = start_servers().unwrap_or(0);',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_identifier_drift() { python3 - "$1" <<'PY'
import sys; p=sys.argv[1]+"/src-tauri/gen/android/app/build.gradle.kts"; s=open(p).read()
new=s.replace('applicationId = androidJson["application_id"] as String','applicationId = "com.diegonmarcos.cloudc3webserver"',1)
assert new!=s; open(p,"w").write(new)
PY
}
m_no_storage_ask() { python3 - "$1" <<'PY'
import sys,json; p=sys.argv[1]+"/build.json"; d=json.load(open(p))
d["perms"]["needs"]=[x for x in d["perms"]["needs"] if x!="storage_read"]; json.dump(d,open(p,"w"),indent=2)
PY
}
mutate "a custom page next to the shared UI"                 t1 m_custom_page
mutate "a route outside /__app__/ (shadows the file server)" t1 m_route_outside_prefix
mutate "the SSHd tab removed from the nav"                 t7 m_drop_files_tab
mutate "the app opens straight onto the file view"          t7 m_open_on_file_view
mutate "the stale Files table put back in the SSHd tab"     t7 m_fileview_copy
mutate "the ADB Shell tab dropped from the nav"            t7 m_drop_adb_tab
mutate "Configs back in the bottom nav (no top-bar entry)"  t7 m_configs_bottom
mutate "a :8002 route spelled in this crate"                t1 m_route_in_lib
mutate "a renderer of its own in this crate"                t1 m_own_renderer
mutate "the shared server dependency dropped"               t1 m_drop_shared_dep
mutate "a not-built body in the diagnostics page"           t4 m_placeholder
mutate "the Rust library stored uncompressed"               t5 m_no_legacy_packaging
mutate "the port typed into the Rust core"                  t5 m_rust_port
mutate "a Tauri dependency back in the core"                t5 m_tauri_back
mutate "the bridge installed before the servers bind"       t5 m_bridge_before_bind
mutate "the applicationId typed, drifting from build.json"  t5 m_identifier_drift
mutate "the storage permission no longer asked"             t5 m_no_storage_ask
mutate "a second, undeclared service"                       t5 m_extra_service
mutate "the boot start dropped from the receiver"           t5 m_no_boot
mutate "the keep-alive service open to any app"             t5 m_unguarded_service
mutate "the retired asset name put back"                    t6 m_old_asset

echo
if [ "$FAILURES" -eq 0 ]; then echo "── test-c3-webserver: all green ──"; else echo "── test-c3-webserver: $FAILURES FAILED ──"; exit 1; fi
