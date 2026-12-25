#!/usr/bin/env bash
# #2119 Obsv > Alerts: the declared-app guard and the page's declaration, dispatch and bake.
#   A1  GUARD: every app of aa_cloud-superapp/data/constellation-fleet.json (label + package) has an `app:<label>` channel in
#       data/alert_channels.json (the byte copy of cloudy-u-containers infra-api_cloudy-c3-api/src/code/api/alert-channels.json,
#       generated there from the fleet declarations; a new app means: regenerate there, copy here)
#   A2  the copy is the generated catalogue: version 1, GENERATED header, apps / websites / infra all non-empty, counts add up
#   A3  no keyed (unguessable) topic is in the copy: those live only inside cloudy-c3-api
#   A7  the Logs pages that moved (Metrics -> Health; Observability = ntfy centre, Alerts, Notify -> Alerts) are declared in their new place, Logs keeps obs_logs
#   A4  Obsv reads Health | Logs | Analytics | Alerts; Alerts declares source, messages and Channels Apps | Websites | Infra
#   A5  OpsFragment dispatches the three sub-pages to AlertsFragment; the page draws with the shared libs:ops components only, as a channel reader (no uptime donut or table)
#   A8  the reader is one batched, cursor-based, cached read with a 429 back-off (AlertsFeed), the page declares its channel and post views, and no uptime column is left in the page
#   A6  app/build.gradle bakes the copy (ALERT_CHANNELS_B64) and Declarations decodes it
# Every check is proven red by its own planted mutation.
set -uo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/c3src.sh"
A="$(cd "$(dirname "$0")/.." && pwd)"
R="$(cd "$A/.." && pwd)"

check() {  # $1 app dir, $2 fleet manifest
python3 - "$1" "$2" <<'PY'
from c3src import at
import json, re, sys, os
app, fleet_p = sys.argv[1], sys.argv[2]
bad = []
cat_txt = open(os.path.join(app, "data/alert_channels.json")).read()
cat = json.loads(cat_txt)
ids = {c["id"] for c in cat.get("channels", [])}
fleet = json.load(open(fleet_p))
apps = [a["label"] for a in fleet.get("apps", []) if a.get("label") and a.get("package")]
miss = [a for a in apps if f"app:{a}" not in ids]
if miss: bad.append(f"A1 declared apps without an alert channel: {miss}")
secs = {s: [c for c in cat["channels"] if c["section"] == s] for s in ("apps", "websites", "infra")}
c = cat.get("counts", {})
if cat.get("version") != 1 or not str(cat.get("_doc", "")).startswith("GENERATED - DO NOT EDIT") or not all(secs.values()) \
   or [c.get(s) for s in secs] != [len(v) for v in secs.values()] or c.get("total") != len(cat["channels"]):
    bad.append("A2 data/alert_channels.json is not the generated catalogue (header, version, sections, counts)")
if re.search(r'"topic": "al-', cat_txt): bad.append("A3 a keyed topic is written in the copy")
b = json.load(open(os.path.join(app, "build.json")))
ops = [s for s in b["ui"]["sections"] if s["id"] == "ops"][0]
al = [p for p in ops["pages"] if p["id"] == "alerts"]
if [p["label"] for p in ops["pages"]] != ["Alerts", "Health", "Self Healing System", "Analytics", "Logs"] or not al or al[0].get("source") != "/alerts/channels" \
   or al[0].get("messages") != "/alerts/channels/{id}/messages" \
   or [(p["label"], p.get("section")) for p in al[0].get("pages", [])] != [("Channels Apps", "apps"), ("Channels Websites", "websites"), ("Channels Infra", "infra"), ("Channels Network", "network"), ("Channels Stores", "stores"), ("Channels Obsv", "obsv")]:
    bad.append("A4 Obsv is not Alerts | Health | Self Healing System | Analytics | Logs with Channels Apps | Websites | Infra | Network | Stores | Obsv (#2206)")
# A7 (#2119 move, #2155): Logs keeps only its own page; Alerts is only the three channel pages; Health is exactly Summary | Infra | Services | Containers | Engines (Metrics is deleted, its id an alias of Infra)
logs = [p for p in ops["pages"] if p["id"] == "obs"]
if not logs or [p["id"] for p in logs[0].get("pages", [])] != ["obs_logs", "obs_logcat"] \
   or [p["id"] for p in al[0].get("pages", [])] != ["alerts_apps", "alerts_websites", "alerts_infra", "alerts_network", "alerts_stores", "alerts_obsv"] \
   or [p["id"] for p in [q for q in ops["pages"] if q["id"] == "ops_health"][0].get("pages", [])] != ["ops_health_summary", "ops_health_infra", "ops_health_network", "ops_health_stores", "ops_health_webs", "ops_health_apps", "ops_health_containers", "ops_health_sec", "ops_health_engines", "ops_health_apps_proj", "ops_health_apps_host"]:
    bad.append("A7 Logs is not reduced to Logs, Health is not its five pages, or Alerts is not ONLY the three channel pages (#2152 removed Observability, Alerts, Notify; #2155 Health redesign)")
tf = open(at(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudc3/pages/TabFragments.kt"))).read()
sc = open(at(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudc3/pages/AlertsScreens.kt"))).read()
if not all(re.search(r'^\s*"%s" -> (if \(parentId == HealthBoard\.PARENT\) HealthPageFragment\.newInstance\(HealthBoard\.[A-Z]+\) else )?alertsPage\(leafId\)$' % v, tf, re.M) for v in ("apps", "websites", "infra", "network", "stores")) \
   or not re.search(r'Alerts\.decl\(Declarations\.uiSectionsJson\)\.pages\.firstOrNull \{ it\.id == leafId \}\?\.let \{ AlertsFragment\.newInstance\(it\.section\) \}', tf) \
   or not all(k in sc for k in ("OpsKpiCard(", "OpsBarList(", "OpsPanel(", "KitSearchBar(")) or any(k in sc for k in ("OpsDonut(", "OpsDataTable(")) \
   or re.search(r"Color\(0x|FontFamily\.Monospace", sc):
    bad.append("A5 the Alerts sub-pages are not dispatched to AlertsFragment, or the page does not draw with libs:ops components only")
g = open(os.path.join(app, "app/build.gradle")).read()
d = open(at(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudc3/Declarations.kt"))).read() + open(at(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudc3/cloud/PlatformDataSource.kt"))).read()   # #2207 Declarations asks C3Doc, the Android source decodes the BuildConfig blob
if 'buildConfigField "String[]", "ALERT_CHANNELS_B64", alertChannelsB64Array' not in g or "BuildConfig.ALERT_CHANNELS_B64" not in d:
    bad.append("A6 the catalogue copy is not baked and decoded")
feed = open(at(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudc3/pages/AlertsFeed.kt"))).read() if os.path.exists(at(os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudc3/pages/AlertsFeed.kt"))) else ""
if feed and (not all(k in feed for k in ("const val BATCH", "fun sinceFor(", "fun backoffS(", "fun retryAfterS(", "notBeforeS", "poll=1&since="))):
    bad.append("A8 the ntfy read is not batched with a cursor, a cache and a Retry-After back-off")
if [v.get("id") for v in al[0].get("views", [])] != ["channels", "channel", "post"]:
    bad.append("A8 the Alerts page does not declare its channels, channel and post views")
if re.search(r"alerts_col_(status|latency|http|tls|crashes)|OpsDonut|latency", sc):
    bad.append("A8 an uptime column or chart is back in the Alerts reader")
for x in bad: print("  FAIL  " + x)
sys.exit(1 if bad else 0)
PY
}

fails=0
if check "$A" "$R/aa_cloud-superapp/data/constellation-fleet.json"; then echo "  PASS  A1-A7 alert channels: guard, copy, declaration, dispatch, bake"; else fails=$((fails+1)); fi

T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mutate() {  # name, python edit over the copy at $T/app (+ $T/fleet.json)
  rm -rf "$T/app" && mkdir -p "$T/app/data" "$T/app/app/src/main/java/com/diegonmarcos/cloudc3/pages" "$T/app/app/src/main/java/com/diegonmarcos/cloudc3/cloud"
  cp "$A/data/alert_channels.json" "$T/app/data/"; cp "$A/build.json" "$A/app/build.gradle" "$T/app/" 2>/dev/null
  mkdir -p "$T/app/app" && cp "$A/app/build.gradle" "$T/app/app/build.gradle"
  cp "$(at "$A/app/src/main/java/com/diegonmarcos/cloudc3/Declarations.kt")" "$T/app/app/src/main/java/com/diegonmarcos/cloudc3/"; cp "$A/app/src/main/java/com/diegonmarcos/cloudc3/cloud/PlatformDataSource.kt" "$T/app/app/src/main/java/com/diegonmarcos/cloudc3/cloud/"
  cp "$A/app/src/main/java/com/diegonmarcos/cloudc3/pages/TabFragments.kt" "$A/app/src/main/java/com/diegonmarcos/cloudc3/pages/AlertsScreens.kt" "$(at "$A/app/src/main/java/com/diegonmarcos/cloudc3/pages/AlertsFeed.kt")" "$T/app/app/src/main/java/com/diegonmarcos/cloudc3/pages/"
  cp "$R/aa_cloud-superapp/data/constellation-fleet.json" "$T/fleet.json"
  python3 - "$T" <<PY
import json, sys, re
T = sys.argv[1]
def rd(p): return open(T + "/" + p).read()
def wr(p, s): open(T + "/" + p, "w").write(s)
$2
PY
  if check "$T/app" "$T/fleet.json" >/dev/null; then echo "  HOLLOW  $1 (stayed green)"; fails=$((fails+1)); else echo "  RED     $1"; fi
}
P=app/src/main/java/com/diegonmarcos/cloudc3/pages
mutate "an app channel is dropped from the copy" 'c=json.loads(rd("app/data/alert_channels.json")); c["channels"]=[x for x in c["channels"] if x["section"]!="apps" or x is not [y for y in c["channels"] if y["section"]=="apps"][0]]; wr("app/data/alert_channels.json", json.dumps(c))'
mutate "a new app is declared without regenerating the catalogue" 'f=json.loads(rd("fleet.json")); f["apps"].append({"label":"cloud-new-app","package":"com.diegonmarcos.cloudnewapp"}); wr("fleet.json", json.dumps(f))'
mutate "the copy is hand-edited (counts no longer add up)" 'c=json.loads(rd("app/data/alert_channels.json")); c["counts"]["infra"]+=1; wr("app/data/alert_channels.json", json.dumps(c))'
mutate "a keyed topic is written into the copy" 'c=json.loads(rd("app/data/alert_channels.json")); c["channels"][0]["topic"]="al-app-x-0123456789abcdef0123"; wr("app/data/alert_channels.json", json.dumps(c, indent=2))'
mutate "Alerts moves before Analytics" 'b=json.loads(rd("app/build.json")); o=[s for s in b["ui"]["sections"] if s["id"]=="ops"][0]; o["pages"][2],o["pages"][3]=o["pages"][3],o["pages"][2]; wr("app/build.json", json.dumps(b))'
mutate "the Notify page comes back under Alerts" 'b=json.loads(rd("app/build.json")); o=[s for s in b["ui"]["sections"] if s["id"]=="ops"][0]; a=[p for p in o["pages"] if p["id"]=="alerts"][0]; a["pages"].append({"id":"alerts_notify","label":"Notify"}); wr("app/build.json", json.dumps(b))'
mutate "a Metrics page comes back under Health" 'b=json.loads(rd("app/build.json")); o=[s for s in b["ui"]["sections"] if s["id"]=="ops"][0]; h=o["pages"][0]; h["pages"].append({"id":"ops_health_metrics","label":"Metrics"}); wr("app/build.json", json.dumps(b))'
mutate "Channels Infra is dropped" 'b=json.loads(rd("app/build.json")); o=[s for s in b["ui"]["sections"] if s["id"]=="ops"][0]; a=[p for p in o["pages"] if p["id"]=="alerts"][0]; a["pages"]=a["pages"][:2]; wr("app/build.json", json.dumps(b))'
mutate "the sub-pages lose their dispatch" "wr('app/$P/TabFragments.kt', rd('app/$P/TabFragments.kt').replace('else alertsPage(leafId)', 'else null'))"
mutate "the uptime donut comes back" "wr('app/$P/AlertsScreens.kt', rd('app/$P/AlertsScreens.kt').replace('OpsBarList(', 'OpsDonut(OpsBarList('))"
mutate "the uptime table comes back" "wr('app/$P/AlertsScreens.kt', rd('app/$P/AlertsScreens.kt') + '\\nval t = OpsDataTable(')"
mutate "the read loses its Retry-After back-off" "wr('app/$P/AlertsFeed.kt', rd('app/$P/AlertsFeed.kt').replace('fun retryAfterS(', 'fun retryAfterX('))"
mutate "the read loses its cursor" "wr('app/$P/AlertsFeed.kt', rd('app/$P/AlertsFeed.kt').replace('fun sinceFor(', 'fun sinceX('))"
mutate "the channel view is no longer declared" 'b=json.loads(rd("app/build.json")); o=[s for s in b["ui"]["sections"] if s["id"]=="ops"][0]; a=[p for p in o["pages"] if p["id"]=="alerts"][0]; a["views"]=a["views"][:1]; wr("app/build.json", json.dumps(b))' 
mutate "the copy is not baked" "wr('app/app/build.gradle', rd('app/app/build.gradle').replace('\"ALERT_CHANNELS_B64\"', '\"X_B64\"'))"

[ "$fails" -eq 0 ] && { echo "PASS  test-c3-alert-channels"; exit 0; } || { echo "FAIL  test-c3-alert-channels: $fails"; exit 1; }
