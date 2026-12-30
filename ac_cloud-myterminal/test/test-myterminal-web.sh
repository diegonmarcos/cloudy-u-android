#!/usr/bin/env bash
# #2490 the web build carries the APK's Configs page. Statically, every card ConfigsScreen draws is one the APK drew before the page
# moved to commonMain (field parity); when the wasm job hands over a built dist (CLOUD_WEB_DIST), both pages of AppRoot (#terminal,
# #configs) open in headless Chromium (Playwright: this word makes the job install it).
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP" <<'PY' || exit 1
import json, re, sys
app = sys.argv[1]
src = app + "/hub/src"
screen = open(src + "/commonMain/kotlin/com/diegonmarcos/ide/ConfigsScreen.kt").read()
apk = open(src + "/main/java/com/diegonmarcos/ide/ConfigsActivity.kt").read()
# the cards and headers of the page as it was before #2490, in order
BEFORE = ["configs_title", "cfg_autoupdate", "cfg_check_updates", "cfg_terminal_status_title", "cfg_terminal_setup_title",
          "cfg_terminal_setup_steps", "cfg_terminal_backend", "cfg_terminal_backend_sub", "cfg_terminal_conn", "cfg_terminal_conn_sub",
          "cfg_wake_lock", "Terminal engine token", "Update terminal engine", "cfg_terminal_ssh_key", "generalLabel", "aboutLabel",
          "Diagnostics"]
def lost(text):
    page = text[text.index("fun ConfigsScreen("):text.index("private fun terminalSetupBlocks")]
    at, out = 0, []
    for key in BEFORE:
        i = page.find(key if key.endswith("Label") else '"%s"' % key, at)
        if i < 0:
            out.append(key)
        else:
            at = i
    return out
if lost(screen):
    sys.exit("FAIL ConfigsScreen lost or reordered %s" % lost(screen))
if "Diagnostics" not in lost(screen.replace('"Diagnostics"', '"x"')):
    sys.exit("FAIL the mutant (the Diagnostics card dropped) stayed green")
for action in ("startUpdateCheck", "toggleWakeLock", "copySshKey", "EngineDelivery.update", "FleetConfigsPage.General", "FleetConfigsPage.About", "AboutActivity"):
    if action not in apk:
        sys.exit("FAIL ConfigsActivity no longer performs %s" % action)
if "ConfigsScreen(" not in apk:
    sys.exit("FAIL the APK does not draw the shared ConfigsScreen")
# #2484 the APK and the web page both draw the shared first row (HubShell), and the old Configs screen only redirects to it
web = open(src + "/wasmJsMain/kotlin/com/diegonmarcos/ide/AppRoot.kt").read()
main = open(src + "/main/java/com/diegonmarcos/ide/MainActivity.kt").read()
shell = open(src + "/commonMain/kotlin/com/diegonmarcos/ide/HubShell.kt").read()
if "NavBarTopFirstRowScaffold(" not in shell or "HubShell(" not in web or "HubShell(" not in main:
    sys.exit("FAIL #2484 the APK or the web page does not draw the shared first row")
if "setContent" in apk[apk.index("class ConfigsActivity"):apk.index("abstract class ConfigsHostActivity")]:
    sys.exit("FAIL #2484 ConfigsActivity draws a screen of its own again")
print("ok  %d page parts of Configs kept, in order (mutant red)" % len(BEFORE))
PY
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the headless browser walk runs in the wasm job"
    exit 0
fi
# web-walk.mjs opens the pages of <dir>/build.json::ui.sections. The APK's navigation declares none (the home is the terminal), so the
# walk is handed the two pages AppRoot draws rather than build.json claiming a navigation the APK does not have.
WALK="$(mktemp -d)/$(basename "$APP")"
mkdir -p "$WALK"
echo '{"ui":{"sections":[{"id":"terminal"},{"id":"configs"}]}}' > "$WALK/build.json"
exec node "$APP/../ab_cloud-libs-shared/web-host/web-walk.mjs" "$WALK"
