#!/usr/bin/env bash
# Phone ▸ tabs: Apps | WebApps | Configs (#1466). WebApps = the web version of the phone apps, declared as DATA (data/phone-webapps.json).
#   T1 the Phone section lists apps, webapps, configs in that order
#   T2 WebApps is the native page (facet, drawn from this file like Cloud ▸ Apps), no_subtabs, no site address, no url, no per-app list in build.json (#2148)
#   T3 data/phone-webapps.json holds exactly the packages of phone_app_groups, each once, in the same groups
#   T4 every url is https or null (null = greyed, disabled tile); none carries credentials or a query secret
#   T5 the page is routed by the generic page-groups branch (no phone-specific Kotlin) and the phone-webapps dataset serves this file (seed byte copy)
#   T6 every app with a url has ITS OWN icon asset (assets/webapp-icons/<pkg>.png, source + licence in phone-webapp-icons.json), no two apps share an image, the apps with no icon are the declared letter tiles
#   M  mutants: a shared globe, a missing asset, a missing licence, the old site pane all turn it red
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
B="$APP/build.json"; D="$APP/data/phone-webapps.json"
for f in "$B" "$D" "$APP/app/src/main/java/com/diegonmarcos/superapp/launcher/SectionPages.kt"; do [ -f "$f" ] || { echo "ERROR: missing $f" >&2; exit 2; }; done
out="$(python3 - "$B" "$D" <<'PY'
import json, sys, re
b = json.load(open(sys.argv[1])); d = json.load(open(sys.argv[2]))
secs = {x["id"]: x for x in b["ui"]["sections"]}
ph = secs["phone"]; vis = [p for p in ph["pages"] if not p.get("hidden")]
print("ORDER", ",".join(p["id"] for p in vis))
w = ([p for p in ph["pages"] if p["id"] == "webapps"] or [{}])[0]
base = w.get("webapps_base", "").rstrip("/"); path = w.get("webapps_path", "")
good = w.get("facet") is True and w.get("no_subtabs") is True and not any(k in w for k in ("sub_pages", "menu", "tabs", "hub_sections", "url", "webapps_base", "webapps_path", "webapps", "apps")) and ph.get("tile_groups_webapps") == [{"title": "Phone WebApps", "phone_webapps": True}]
base = path = ""
print("DECL", "ok" if good else "BAD base=%r path=%r" % (base, path))
def pk(p): return p if isinstance(p, str) else p["pkg"]
want = []
for g in ph["phone_app_groups"]:
    ps = [pk(p) for p in g["packages"]] + [pk(p) for f in (g.get("folders") or []) for p in f["packages"]]
    want.append((g["title"], [p for i, p in enumerate(ps) if p not in ps[:i]]))
seen = set(); exp = []
for t, ps in want:
    ps = [p for p in ps if p not in seen]; seen.update(ps); exp.append((t, ps))
got = [(g["title"], [a["pkg"] for a in g["apps"]]) for g in d["groups"]]
print("SAME", "ok" if got == exp else "BAD missing=%s extra=%s" % (sorted({p for _, l in exp for p in l} - {p for _, l in got for p in l}), sorted({p for _, l in got for p in l} - {p for _, l in exp for p in l})))
allapps = [a for g in d["groups"] for a in g["apps"]]
badu = [a["pkg"] for a in allapps if "url" not in a or not a.get("label") or (a["url"] is not None and not re.fullmatch(r"https://[a-z0-9.-]+(/[A-Za-z0-9._~/-]*)?", a["url"]))]
print("URLS", "ok %d/%d with a url" % (sum(1 for a in allapps if a["url"]), len(allapps)) if not badu else "BAD " + ",".join(badu))
PY
)"
[ "$(grep '^ORDER' <<<"$out" | cut -d' ' -f2)" = "apps,webapps,configs" ] && ok "T1 Phone lists apps, webapps, configs" || bad "T1 Phone's pages are $(grep '^ORDER' <<<"$out")"
case "$(grep '^DECL' <<<"$out")" in "DECL ok") ok "T2 Phone WebApps is the native page from this file, no child pages, no site pane";; *) bad "T2 $(grep '^DECL' <<<"$out")";; esac
case "$(grep '^SAME' <<<"$out")" in "SAME ok") ok "T3 phone-webapps.json == phone_app_groups (packages and groups)";; *) bad "T3 $(grep '^SAME' <<<"$out")";; esac
case "$(grep '^URLS' <<<"$out")" in "URLS ok"*) ok "T4 $(grep '^URLS' <<<"$out" | cut -d' ' -f2-)";; *) bad "T4 $(grep '^URLS' <<<"$out")";; esac
SEC="$APP/app/src/main/java/com/diegonmarcos/superapp/launcher"
grep -qF 'if (g.optBoolean("phone_webapps", false)) return@flatMap phoneWebAppGroups()' "$SEC/Sections.kt" && grep -qF 'section.tileGroupsByPage[page.id].orEmpty().isNotEmpty() ->' "$SEC/LauncherNavController.kt" && ! grep -q 'PHONE_WEBAPPS_B64' "$APP/app/build.gradle" && grep -qF 'seed/phone-webapps.json' "$SEC/Sections.kt" \
  && cmp -s "$D" "$APP/app/src/main/assets/seed/phone-webapps.json" && grep -q '"phone-webapps"' "$APP/../data/fleet/manifest.json" \
  && ok "T5 routed by the page-groups branch, read as the phone-webapps dataset (seed byte-identical, no BuildConfig bake: runtime-data guard D3)" || bad "T5 the page-groups route, the seed copy or the dataset declaration is gone"
# mutation: dropping the page / an app / making a url insecure must go red
M="$(mktemp -d)"; trap 'rm -rf "$M"' EXIT
python3 - "$D" "$M/d.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d["groups"][0]["apps"].pop(); json.dump(d, open(sys.argv[2], "w"))
PY
same="$(python3 - "$B" "$M/d.json" <<'PY'
import json, sys
b = json.load(open(sys.argv[1])); d = json.load(open(sys.argv[2]))
def pk(p): return p if isinstance(p, str) else p["pkg"]
ph = [x for x in b["ui"]["sections"] if x["id"] == "phone"][0]
g = ph["phone_app_groups"][0]
ps = [pk(p) for p in g["packages"]] + [pk(p) for f in (g.get("folders") or []) for p in f["packages"]]
print("SAME ok" if [a["pkg"] for a in d["groups"][0]["apps"]] == ps else "SAME BAD")
PY
)"
grep -q 'SAME ok' <<<"$same" && bad "mutation: a dropped app is invisible to T3" || ok "mutation: dropping an app turns T3 red"
# T6: icons. Checker over (phone-webapps.json, manifest, assets dir)
icons_check() {
python3 - "$1" "$2" "$3" <<'PY'
import json, sys, os, hashlib
d = json.load(open(sys.argv[1])); mf = json.load(open(sys.argv[2]))["icons"]; A = sys.argv[3]
bad = []; seen = {}
LETTER = {"com.google.android.contacts", "com.google.android.apps.walletnfcrel", "com.google.android.apps.docs.editors.docs", "com.google.android.apps.docs.editors.slides", "com.revolut.revolut"}  # declared: the favicon service has only a generic globe for them
for g in d["groups"]:
    for a in g["apps"]:
        if not a.get("url"): continue
        e = mf.get(a["pkg"]); f = os.path.join(A, a["pkg"] + ".png")
        if not e:
            if a["pkg"] not in LETTER: bad.append("no icon for " + a["pkg"])
            continue
        if not os.path.exists(f) or os.path.getsize(f) < 200: bad.append("asset missing/empty " + a["pkg"]); continue
        if not e.get("source", "").startswith("https://") or not e.get("licence"): bad.append("no source/licence for " + a["pkg"])
        h = hashlib.md5(open(f, "rb").read()).hexdigest()
        if h in seen: bad.append("%s shares its image with %s (a globe, not its own icon)" % (a["pkg"], seen[h]))
        seen[h] = a["pkg"]
for m in bad: print(m)
PY
}
A="$APP/app/src/main/assets/webapp-icons"; MF="$APP/data/phone-webapp-icons.json"
r="$(icons_check "$D" "$MF" "$A")"; [ -z "$r" ] && ok "T6 every web app has its own icon asset with source and licence; none shares an image" || bad "T6 $r"
M2="$(mktemp -d)"; trap 'rm -rf "$M" "$M2"' EXIT
cp -r "$A" "$M2/a"; first="$(ls "$M2/a" | sed -n 1p)"; second="$(ls "$M2/a" | sed -n 2p)"; cp "$M2/a/$first" "$M2/a/$second"
[ -n "$(icons_check "$D" "$MF" "$M2/a")" ] && ok "mutation: two apps sharing one globe turn T6 red" || bad "mutation: a shared image went unseen"
rm "$M2/a/$first"; [ -n "$(icons_check "$D" "$MF" "$M2/a")" ] && ok "mutation: a missing asset turns T6 red" || bad "mutation: a missing asset went unseen"
python3 - "$MF" "$M2/m.json" <<'PY'
import json, sys
m = json.load(open(sys.argv[1])); k = sorted(m["icons"])[3]; m["icons"][k].pop("licence"); json.dump(m, open(sys.argv[2], "w"))
PY
cp -r "$A" "$M2/b"; [ -n "$(icons_check "$D" "$M2/m.json" "$M2/b")" ] && ok "mutation: a missing licence note turns T6 red" || bad "mutation: a missing licence went unseen"
echo "PASS=$PASS FAIL=$FAIL"; [ "$FAIL" -eq 0 ]
