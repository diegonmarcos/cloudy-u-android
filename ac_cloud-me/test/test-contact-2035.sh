#!/usr/bin/env bash
# Tester (#2035): the Contact rows and the link hand-over.
#   K1 Prof      the rows are Profiles, Designers, Products, Experiences, NGO, Contact; Contact = VCard Professional alone (#2514)
#   K2 vCard     #2514 contact-vcard-professional is one vcard block naming the professional card of libs:vcard
#   K3 links     #2514 the removed Websites page's three sites are on the professional card; no QR image ships (the code is generated in the app)
#   K4 Lnktree   #2048 (owner order, supersedes the #2035/#2040 Contact row): Lnktree is the rows Lnktree and Projects only; the former Contact pages are
#                Prof > Contact > VCard Professional and Pers > Connect > VCard Personal, and their old ids resolve there through ui.renamed
#   K5 kept      every page id of the three sections before #2035 (test/fixtures/nav-pages-2035.json) is still declared with its page file, or (#2048,
#                the Lnktree rows removed by owner order) resolves through ui.renamed to a declared page that has its page file
#   K6 wired     StackScreen draws qr_links with QrLinksBlock, the code comes from the shared encoder (commonMain QrCode, #2490); every WebView client asks
#                ExternalLinks, the page draws the Back control and the no-app message, and the app hosts of WhatsApp and Telegram are declared
# Each check is proven red by a mutation of a copy.   Usage: test-contact-2035.sh   |   test-contact-2035.sh --check DIR
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { python3 -I - "$1" <<'PY'
import json, os, sys
app = sys.argv[1]; J = lambda p: json.load(open(os.path.join(app, p), encoding="utf-8"))
def E(c, m): print("%s\t%s" % (c, m))
def T(p):
    try: return open(os.path.join(app, p), encoding="utf-8").read()
    except OSError: return ""
b = J("build.json"); secs = {s["id"]: s for s in b["ui"]["sections"]}
links = {e["id"]: e for e in J("data/web/me-links.json")["entries"]}
def page(sec, pid):
    try: return J("data/ui/%s/%s.json" % (sec, pid))
    except (OSError, ValueError): return []
prof = secs["prof"]
if [(g["id"], g["label"], g["pages"]) for g in prof.get("groups", [])][1:] != [("companies", "Designers", ["leafy", "nexus", "stark"]), ("products", "Products", ["terrariumsai", "kombuchaspirits"]), ("experiences", "Experiences", ["wellness-retreats", "creativelab-sauna"]), ("ngo", "NGO", ["education-sustainability"]), ("contact", "Contact", ["contact-vcard-professional"])] or len(prof.get("groups", [])) != 6:
    E("K1", "the Prof rows are not Profiles, Designers, Products, Experiences, NGO, Contact (VCard Professional)")
lab = {p["id"]: p.get("label") for p in prof["pages"]}
if lab.get("contact-vcard-professional") != "VCard Professional": E("K1", "the Contact page is not labelled VCard Professional")
v = page("prof", "contact-vcard-professional")
if not (len(v) == 1 and v[0].get("kind") == "vcard" and v[0].get("id") == "professional"): E("K2", "contact-vcard-professional is not the professional vcard block")
cards = {c["id"]: c for c in J("vcards.json")["cards"]}
held = {x.get("value") for sec in cards["professional"]["sections"] for f in sec["fields"] for x in [f] + f.get("items", [])}
for u in ("https://linktree.diegonmarcos.com", "https://diegonmarcos.com", "https://linkedin.com/in/diegonmarcos"):
    if u not in held: E("K3", "the professional card lacks %s" % u)
for root, _, files in os.walk(os.path.join(app, "data")):
    for f in files:
        if f.lower().startswith(("qr-", "qr_", "qrcode")) and f.lower().endswith((".png", ".jpg", ".jpeg", ".webp", ".svg")): E("K3", "a QR image ships: %s" % os.path.relpath(os.path.join(root, f), app))
lk = secs["lnktree"]; g = lk.get("groups", [])
if [(x["id"], x["label"]) for x in g] != [("lnktree", "Lnktree"), ("projects", "Projects")]: E("K4", "the Lnktree rows are %r (#2048: Lnktree, Projects)" % [(x["id"], x["label"]) for x in g])
ren = b["ui"].get("renamed", {}).get("pages", {})
pers = secs.get("pers", {}); conn = [x["pages"] for x in pers.get("groups", []) if x["id"] == "connect"]
for old, new in (("lnktree/lt-vcard-professional", "prof/contact-vcard-professional"), ("lnktree/lt-vcard-personal", "pers/pers-vcard-personal"), ("lnktree/lt-qrcode", "pers/pers-vcard-personal")):
    if ren.get(old) != new: E("K4", "%s does not resolve to %s" % (old, new))
    sec, pid = new.split("/")
    if pid not in [p["id"] for p in secs.get(sec, {}).get("pages", [])]: E("K4", "%s is no page" % new)
if not conn or "pers-vcard-personal" not in conn[0]: E("K4", "Pers > Connect does not hold VCard Personal")
if [x["pages"] for x in g if x["id"] == "lnktree"] != [["lt-lnktree-site"]]: E("K4", "the Lnktree row is not the site alone")
def leaves(ps, d):
    for p in ps:
        if p.get("pages"): yield from leaves(p["pages"], d + "/" + p["id"])
        else: yield p["id"], d + "/" + p["id"]
def heads(ps, d):
    """#2050 a container resolves to its first leaf (Buro > ID & DD > DD holds the former Pers > DD as its first page)."""
    for p in ps:
        if p.get("pages"):
            q = p
            while q.get("pages"): q = q["pages"][0]
            yield p["id"], d + "/" + p["id"] + dict(leaves(p["pages"], ""))[q["id"]]
            yield from heads(p["pages"], d + "/" + p["id"])
try: base = J("test/fixtures/nav-pages-2035.json")
except (OSError, ValueError): base = {}; E("K5", "test/fixtures/nav-pages-2035.json is missing")
for sec, ids in base.items():
    if sec.startswith("_"): continue
    now = dict(leaves(secs.get(sec, {}).get("pages", []), sec))
    now.update({d["id"]: sec + "/" + d["file"] for d in secs.get(sec, {}).get("details", [])})   # #2403 a former subpage that is a section of its tab's page
    for i in ids:
        if i not in now:
            # #2048 a page of a Lnktree row removed by owner order lives on in its own section: its old id must resolve there, to a page with a file
            to = b["ui"].get("renamed", {}).get("pages", {}).get("%s/%s" % (sec, i), "")
            ts, tp = (to.split("/", 1) + [""])[:2]
            tl = {**dict(leaves(secs.get(ts, {}).get("pages", []), ts)), **dict(heads(secs.get(ts, {}).get("pages", []), ts)), **{d["id"]: ts + "/" + d["file"] for d in secs.get(ts, {}).get("details", [])}} if to else {}
            if tp not in tl: E("K5", "%s/%s was a page before #2035 and is gone (no ui.renamed alias to a live page)" % (sec, i))
            elif not os.path.isfile(os.path.join(app, "data/ui", tl[tp] + ".json")): E("K5", "%s/%s resolves to %s, which has no page file" % (sec, i, to))
        elif secs[sec]["id"] != "tasks" and not os.path.isfile(os.path.join(app, "data/ui", now[i] + ".json")): E("K5", "%s/%s lost its page file" % (sec, i))
K = "app/src/main/java/com/diegonmarcos/cloudme/"
if '"qr_links" -> {' not in T(K + "StackScreen.kt") or "QrLinksBlock(o)" not in T(K + "StackScreen.kt"): E("K6", "StackScreen does not draw qr_links with QrLinksBlock")
q = T(K + "QrLinks.kt")
if "QrCode.matrix(text)" not in q or "MeLinks.load(ctx)" not in q or "https://" in q: E("K6", "QrLinks does not generate the code from the declared me-links address")
C = "app/src/commonMain/kotlin/com/diegonmarcos/cloudme/"
if "fun matrix(text: String)" not in T("qr/QrCode.kt") or "QrCode.matrix(url)" not in T(C + "QrCards.kt"): E("K6", "the shared cards do not draw the shared encoder's code")
if "ExternalLinks.override(view, request?.url?.toString()) { noApp = it }" not in T(K + "WebPage.kt"): E("K6", "the embedded page does not ask ExternalLinks before a navigation")
if "WebBackButton(goHome" not in T(K + "WebPage.kt") or "ExternalLinkNotice(" not in T(K + "WebPage.kt"): E("K6", "the embedded page lost its Back control or its no-app message")
if "ExternalLinks.override(" not in T(K + "RepoViewerScreen.kt"): E("K6", "the README viewer does not ask ExternalLinks")
if "ExternalLinks.blockInBackground(" not in T(K + "LnktreeWeb.kt"): E("K6", "the harvest WebView does not drop app links")
x = T(K + "ExternalLinks.kt")
for need in ("Intent.parseUri(url, Intent.URI_INTENT_SCHEME)", "i.component = null", "i.selector = null", "i.flags = Intent.FLAG_ACTIVITY_NEW_TASK", "FLAG_ACTIVITY_REQUIRE_NON_BROWSER", "Intent.ACTION_SENDTO"):
    if need not in x: E("K6", "ExternalLinks lost %s" % need)
hosts = (b["ui"].get("external_links") or {}).get("app_hosts") or []
for h in ("wa.me", "api.whatsapp.com", "t.me"):
    if h not in hosts: E("K6", "ui.external_links.app_hosts does not declare %s" % h)
if "UI_EXTERNAL_LINKS_B64" not in T("app/build.gradle"): E("K6", "the declared app hosts are not baked into the app")
PY
}
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
VC=../ab_cloud-libs-shared/libs/vcard
copy() { rm -rf "$T/app"; mkdir -p "$T/app/data/web" "$T/app/app/src/main/java/com/diegonmarcos" "$T/app/test/fixtures"
  cp "$APP/build.json" "$T/app/"; cp -r "$APP/data/ui" "$T/app/data/"; cp "$APP/data/web/me-links.json" "$T/app/data/web/"; cp "$APP/app/build.gradle" "$T/app/app/"
  cp -r "$APP/app/src/main/java/com/diegonmarcos/cloudme" "$T/app/app/src/main/java/com/diegonmarcos/"; mkdir -p "$T/app/app/src/commonMain"; cp -r "$APP/app/src/commonMain/kotlin" "$T/app/app/src/commonMain/"; cp "$APP/test/fixtures/nav-pages-2035.json" "$T/app/test/fixtures/"; cp "$APP/$VC/src/main/assets/vcards.json" "$T/app/"; mkdir -p "$T/app/qr"; cp "$APP/$VC/src/commonMain/kotlin/com/diegonmarcos/superapp/vcard/QrCode.kt" "$T/app/qr/"; }
if [ "${1:-}" = --check ]; then if [ -n "${2:-}" ] && [ -f "$2/vcards.json" ]; then d="$2"; else APP="${2:-$APP}"; copy; d="$T/app"; fi; o=$(check "$d"); [ -z "$o" ] && exit 0; echo "$o"; exit 1; fi
copy; out=$(check "$T/app" 2>&1); if [ -z "$out" ]; then ok "K1-K6 Prof Contact row, the professional VCard and its links, Lnktree rows Lnktree and Projects (#2048), every older page kept or aliased, the hand-over wired"; else bad "$out"; fi
mut() { # name, expected key, python edit (argv[1] = the copy)
  copy
  python3 -I -c "$3" "$T/app"; r=$(check "$T/app" | cut -f1 | sort -u | tr '\n' ' ')
  case " $r" in *" $2 "*) ok "mutation red ($2): $1";; *) bad "mutation stayed green: $1 (wanted $2, got '$r')";; esac; }
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p,encoding="utf-8"));S={s["id"]:s for s in d["ui"]["sections"]};'
WB='json.dump(d,open(p,"w",encoding="utf-8"),ensure_ascii=False)'
PF='import json,sys;p=sys.argv[1]+"/data/ui/prof/%s.json";d=json.load(open(p,encoding="utf-8"));'
KT='import sys;p=sys.argv[1]+"/app/src/main/java/com/diegonmarcos/cloudme/%s";s=open(p,encoding="utf-8").read();'
WS=';open(p,"w",encoding="utf-8").write(s)'
mut "the Contact row is before NGO" K1 "${BJ}g=S['prof']['groups'];g.insert(1,g.pop());$WB"
mut "the Contact row is dropped" K1 "${BJ}S['prof']['groups'].pop();$WB"
mut "a Websites page comes back beside the VCard" K1 "${BJ}S['prof']['groups'][-1]['pages'].append('contact-websites');$WB"
mut "the Contact row is labelled VCards" K1 "${BJ}S['prof']['groups'][-1]['label']='VCards';$WB"
mut "the page draws the personal card" K2 "$(printf "$PF" contact-vcard-professional)d[0]['id']='personal';$WB"
mut "the vCard page is a web page again" K2 "$(printf "$PF" contact-vcard-professional)d[0]={'kind':'fragment','id':'web','url':'https://linktree.diegonmarcos.com/vcard-professional.html'};$WB"
mut "LinkedIn is dropped from the card" K3 'import sys;p=sys.argv[1]+"/vcards.json";s=open(p).read().replace("https://linkedin.com/in/diegonmarcos","");open(p,"w").write(s)'
mut "a QR image is shipped" K3 'import sys;open(sys.argv[1]+"/data/ui/prof/qr-linktree.png","wb").write(b"x")'
mut "a third Lnktree row comes back (#2048)" K4 "${BJ}S['lnktree']['groups'].append({'id':'vcards','label':'Contact','pages':['lt-lnktree-site']});$WB"
mut "the Projects row is labelled Proj (#2048)" K4 "${BJ}S['lnktree']['groups'][-1]['label']='Proj';$WB"
mut "the old QR Codes id no longer resolves to Pers (#2048)" K4 "${BJ}d['ui']['renamed']['pages'].pop('lnktree/lt-qrcode');$WB"
mut "QR Codes is back in the Lnktree row (#2048)" K4 "${BJ}S['lnktree']['groups'][0]['pages'].append('pers-qrcode');$WB"
mut "VCard Personal leaves Pers > Connect (#2048)" K4 "${BJ}[x['pages'].remove('pers-vcard-personal') for x in S['pers']['groups'] if x['id']=='connect'];$WB"
mut "an older Prof page is dropped (Stark.x)" K5 "${BJ}S['prof']['pages']=[x for x in S['prof']['pages'] if x['id']!='stark'];$WB"
mut "an older Lnktree page is dropped (the Lnktree site)" K5 "${BJ}S['lnktree']['pages']=[x for x in S['lnktree']['pages'] if x['id']!='lt-lnktree-site'];$WB"
mut "a removed Lnktree page loses its alias (Astro, #2048)" K5 "${BJ}d['ui']['renamed']['pages'].pop('lnktree/lt-astro');$WB"
mut "a removed Lnktree page aliases to a page that is gone (#2048)" K5 "${BJ}d['ui']['renamed']['pages']['lnktree/lt-astro']='pers/astro-gone';$WB"
mut "the moved DD aliases to a container that is gone (#2050)" K5 "${BJ}d['ui']['renamed']['pages']['pers/dd']='buro/dd-gone';$WB"
mut "the qr_links block is not drawn" K6 "$(printf "$KT" StackScreen.kt)s=s.replace('QrLinksBlock(o)','Unit')$WS"
mut "the embedded page no longer asks ExternalLinks" K6 "$(printf "$KT" WebPage.kt)s=s.replace('ExternalLinks.override(view, request?.url?.toString()) { noApp = it }','false')$WS"
mut "the Back control is gone" K6 "$(printf "$KT" WebPage.kt)s=s.replace('WebBackButton(goHome','Unit; listOf(goHome')$WS"
mut "the README viewer swallows app links again" K6 "$(printf "$KT" RepoViewerScreen.kt)s=s.replace('ExternalLinks.override(','listOf(')$WS"
mut "the harvest WebView may start an app" K6 "$(printf "$KT" LnktreeWeb.kt)s=s.replace('ExternalLinks.blockInBackground(','listOf(')$WS"
mut "an intent URI keeps its component" K6 "$(printf "$KT" ExternalLinks.kt)s=s.replace('i.component = null','')$WS"
mut "an intent URI keeps its flags" K6 "$(printf "$KT" ExternalLinks.kt)s=s.replace('i.flags = Intent.FLAG_ACTIVITY_NEW_TASK','')$WS"
mut "wa.me is no declared app host" K6 "${BJ}d['ui']['external_links']['app_hosts'].remove('wa.me');$WB"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
