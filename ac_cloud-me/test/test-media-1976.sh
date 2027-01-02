#!/usr/bin/env bash
# Tester (#1976 correction 2): Pers > Profiles > Media holds EVERY mySocials page as ONE flat strip in the site's own nav order
# Personal | Story | ig0 | ig1 | ig2 | face0 | Pinterest | YouTube | Tidal | LinkedIn | Orkut | ICQ | DMs, each tab embedding
# https://diegonmarcos.github.io/mySocials/<page>.html (Personal the site root). The strip is generated from the site's nav declaration (data/regen-media-1976.py); this guard fails when
# a site page has no Media tab. #2013: Shelf | Vinyl | Bar | Menu | Theater moved out of Media into the Pers Refs group (top-level pages, data/ui/pers/<id>.json, with Articles), and are
# still embedded by their mySocials pages here. Health and DD stay Pers' own native pages. Each check is proven red by a mutation of a copy.
# Usage: test-media-1976.sh   |   test-media-1976.sh --check DIR  (exit 1 when DIR is red)
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { python3 -I - "$1" <<'PY'
import json, os, subprocess, sys
app = sys.argv[1]; J = lambda p: json.load(open(os.path.join(app, p), encoding="utf-8"))
def E(c, m): print("%s\t%s" % (c, m))
BASE = "https://diegonmarcos.github.io/mySocials/"
REFS = [("shelf", "Shelf", "shelf.html"), ("vinyl", "Vinyl", "vinyl.html"), ("bar", "Bar", "bar-cellar.html"), ("menu", "Menu", "menu.html"), ("theater", "Theater", "theater.html"), ("articles", "Articles", "articles.html")]
ORDER = [("personal", "MySocials", ""),
         ("story", "Story", "social.html"), ("ig0", "ig0", "instagram-diegocnmarcos_.html"), ("ig1", "ig1", "instagram-diegocmarcos_.html"), ("ig2", "ig2", "instagram-diegonmarcos.html"),
         ("face0", "face0", "facebook-diegonmarcos.html"), ("pinterest", "Pinterest", "pinterest.html"), ("youtube", "YouTube", "youtube.html"), ("tidal", "Tidal", "tidal.html"),
         ("linkedin", "LinkedIn", "linkedin.html"), ("orkut", "Orkut", "orkut.html"), ("icq", "ICQ", "icq.html"), ("dms", "DMs", "dms.html")]
pers = [s for s in J("build.json")["ui"]["sections"] if s["id"] == "pers"][0]
row = ([g for g in pers.get("groups", []) if g["id"] == "socials"] or [{}])[0]
if row.get("label") != "Socials": E("M0", "the Pers row below Profiles is not Socials (#2538 Media is dissolved)")
tabs = [p for i in row.get("pages", [])[:-1] for p in pers["pages"] if p["id"] == i]
if [(t["id"], t["label"]) for t in tabs] != [(i, l) for i, l, _ in ORDER] or row.get("pages", [])[-1:] != ["social"]: E("M1", "the Socials row is %r" % row.get("pages"))
if any(t.get("pages") for t in tabs) or any(p["id"] == "pers-profiles" for p in pers["pages"]): E("M2", "a Socials page holds pages, or the Media container is back")
if [g["id"] for g in pers.get("groups", [])][:3] != ["profiles", "socials", "scanners"] or pers["groups"][0]["pages"] != ["personal-hub", "pers-cards"]: E("M3", "Pers rows changed")
if [(g["label"], g["pages"]) for g in pers.get("groups", [])][4:] != [("Trackers", ["trk-nav", "trk-health", "trk-money", "trk-media"]), ("Refs", [r[0] for r in REFS]), ("Connect", ["pers-vcard-personal", "pers-id-es", "pers-id-br"])] or len(pers.get("groups", [])) != 7: E("M3", "Pers has no third group Refs (Shelf Vinyl Bar Menu Theater Articles) after Achieves, then Connect (#2022; #2048 VCard Personal | DMs | Websites | QR Codes)")
for i, l, page in ORDER + REFS:
    try: b = J("data/ui/pers/%s.json" % i)
    except Exception: E("M4", "tab %s has no page file" % i); continue
    if len(b) != 1 or b[0].get("kind") != "fragment" or b[0].get("id") != "web" or b[0].get("url") != BASE + page: E("M4", "%s does not embed %s (%r)" % (i, BASE + page, b[0].get("url") if b else None))
# G: every page of the site has a Media tab (the snapshot lists the site's pages; --check against the clone when it is there)
nav = J("data/media/mysocials-nav.json"); have = {t["page"] for t in [nav["home"]] + nav["tabs"]}
for f in nav["site_pages"]:
    if f not in have: E("G1", "the mySocials page %s has no Media tab" % f)
urls = set()
for t in tabs:
    try: urls.add(J("data/ui/pers/%s.json" % t["id"])[0].get("url"))
    except Exception: pass
for r_, _, _ in REFS:
    try: urls.add(J("data/ui/pers/%s.json" % r_)[0].get("url"))
    except Exception: pass
for f in nav["site_pages"]:
    if BASE + f not in urls: E("G2", "no Media tab or Refs page embeds %s%s" % (BASE, f))
for n in ("trk-health",):   # #2089 Health lives under Trackers; #2403 as a page of that row
    if n in [t["id"] for t in tabs] or n not in [p["id"] for p in pers["pages"]]: E("G3", "%s must stay Pers' own page, outside Media" % n)
# #2050 DD left Pers for Buro > ID & DD (page dd-shareholder); it is never a Media tab
if "dd" in [t["id"] for t in tabs] or "dd-shareholder" in [t["id"] for t in tabs]: E("G3", "DD must stay outside Media")
r = subprocess.run([sys.executable, os.path.join(app, "data/regen-media-1976.py"), "--check"], capture_output=True, text=True, env=dict(os.environ, PYTHONDONTWRITEBYTECODE="1"))
if r.returncode != 0: E("G4", (r.stderr or r.stdout).strip()[:200])
links = {e["path"][-1]: e["url"] for e in J("data/web/me-links.json")["entries"] if e.get("section") == "pers" and e.get("path", [""])[-1] in [r[0] for r in ORDER + REFS]}
if links != {i: BASE + p for i, _, p in ORDER + REFS}: E("G5", "me-links.json does not declare every Media tab url")
PY
}
if [ "${1:-}" = --check ]; then o=$(check "${2:-$APP}"); [ -z "$o" ] && exit 0; echo "$o"; exit 1; fi
out=$(check "$APP"); if [ -z "$out" ]; then ok "M/G: every mySocials page is a Socials page in the site's order, generated, Health and DD stay native"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/app"; mkdir -p "$T/app/data/web" "$T/app/data/media"; cp "$APP/build.json" "$T/app/"; cp -r "$APP/data/ui" "$T/app/data/"; cp "$APP/data/media/mysocials-nav.json" "$T/app/data/media/"; cp "$APP/data/web/me-links.json" "$T/app/data/web/"; cp "$APP/data/regen-media-1976.py" "$T/app/data/"
  python3 -c "$2" "$T/app"; r=$(check "$T/app"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p,encoding="utf-8"));P=[s for s in d["ui"]["sections"] if s["id"]=="pers"][0];M=P["groups"][1]["pages"];'
WB='json.dump(d,open(p,"w",encoding="utf-8"),ensure_ascii=False)'
NJ='import json,sys;p=sys.argv[1]+"/data/media/mysocials-nav.json";n=json.load(open(p,encoding="utf-8"));'
WN='json.dump(n,open(p,"w",encoding="utf-8"),ensure_ascii=False)'
mut "the DMs tab is dropped" "${BJ}M.remove('dms');$WB"
mut "the ICQ page file is gone" 'import os,sys;os.remove(sys.argv[1]+"/data/ui/pers/icq.json")'
mut "the Story tab is dropped" "${BJ}P['pages']=[t for t in P['pages'] if t['id']!='story'];$WB"
mut "the strip is reordered (Story first)" "${BJ}M.insert(0,M.pop(1));$WB"
mut "a page is nested again (ig1 under ig0)" "${BJ}x={t['id']:t for t in P['pages']};x['ig0']['pages']=[x['ig1']];$WB"
mut "the Media container is back" "${BJ}P['pages'].append({'id':'pers-profiles','label':'Media','icon':'x'});$WB"
mut "a Refs page embeds the wrong page (Vinyl shows Shelf)" 'import json,sys;p=sys.argv[1]+"/data/ui/pers/vinyl.json";d=json.load(open(p));d[0]["url"]=d[0]["url"].replace("vinyl","shelf");json.dump(d,open(p,"w"))'
mut "the site gets a new page that has no Media tab" "${NJ}n['site_pages'].append('podcast.html');$WN"
mut "Health moves into Socials" "${BJ}M.append('trk-health');$WB"
mut "the Refs group is dropped" "${BJ}P['groups'].pop(-2);$WB"
mut "Shelf moves back into Socials" "${BJ}M.insert(1,'shelf');$WB"
mut "me-links.json forgets a Media tab" 'import json,sys;p=sys.argv[1]+"/data/web/me-links.json";d=json.load(open(p));d["entries"]=[e for e in d["entries"] if e.get("path",[""])[-1]!="dms"];json.dump(d,open(p,"w"))'
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
