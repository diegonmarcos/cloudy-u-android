#!/usr/bin/env bash
# Tester (#1901): Health became Pers, Experiences became Prof, Socials became Proj, and the Lnktree section was spread over them. A MOVE, not a copy.
#   N1 tree     the bar, the subpages, their order, the groups and the defaults are exactly the declared tree
#   N2 parity   field parity against test/fixtures/nav-baseline-1901.json (the tree dumped BEFORE the move by test/nav-tree-dump.py): every page of the
#               old tree resolves, through ui.renamed, to a page that still holds every field, url and tile target it held; every section's own data
#               (the Health metric taxonomy, the Achieves migration) is still declared; labels only changed where the owner renamed them
#   N3 renamed  ui.renamed names only pages and sections of the live tree, lists EVERY page of the old tree, and LegacyRoutes reads it from its asset
#   N4 urls     each tile opens its own site: the URL of every embedded page is declared data (data/ui/<section>/..), none is a literal in Kotlin
#   N6 profile  page:profile/profile (the Profile tile of the SuperApp Me row) stays reachable: settings section + page file, not renamed away
#   N5 walk     the emulator walk visits Pers, Prof and Proj and screenshots each default page
# #2048 (owner order): the bar is Prof | Lnktree | Pers | Inventory | Buro | LLC; Proj left it and its pages are Lnktree > Projects (page:proj/<id> resolves
#   to lnktree/<id>); Lnktree is the rows Lnktree and Projects only; the pages of its removed rows Prof, Proj, Pers and Contact live in their own sections
#   and every old id resolves there (OWNER_MOVED_2048 below: the same page, the bundled mySocials mirror compared as its live https page).
# Every check is proven red by its own mutation of a copy of the tree (the tail of this file).
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }

check_tree() { # <app dir>: one "ID<TAB>problem" line per failure, nothing when green
python3 - "$1" "$APP/test/nav-tree-dump.py" "$APP/test/fixtures/nav-baseline-1901.json" <<'PY'
import json, os, re, subprocess, sys

app, dump, basef = sys.argv[1:4]
out = []
def bad(i, m): out.append(f"{i}\t{m}")

ui = json.load(open(os.path.join(app, "build.json"), encoding="utf-8"))["ui"]
secs = {s["id"]: s for s in ui["sections"]}
now = json.loads(subprocess.run([sys.executable, dump, app], capture_output=True, text=True, check=True).stdout)
base = json.load(open(basef, encoding="utf-8"))
ren = ui.get("renamed", {})

def ids(pages):
    for p in pages or []:
        yield p["id"]
        yield from ids(p.get("pages"))

def sub(section, *chain):
    """The page at chain below a section (ids), or {}."""
    ps = secs.get(section, {}).get("pages", [])
    cur = {}
    for c in chain:
        cur = next((p for p in ps if p["id"] == c), {})
        ps = cur.get("pages", [])
    return cur

# ---- N1 the declared tree
if ui.get("bottom_nav") != ["prof", "lnktree", "pers", "inventory", "buro", "llc", "id", "pay", "secrets", "text", "media", "bin", "cfg-android", "cfg-desktop", "cfg-infra", "me-connect", "me-repos", "me-sync"] or \
   [secs[i]["label"] for i in ui.get("bottom_nav", []) if i in secs] != ["Prof", "Lnktree", "Pers", "Inventory", "Buro", "LLC", "ID", "Pay", "Secrets", "Text", "Media", "Bin", "Android", "Desktop", "Infra", "Connect", "Repos", "Sync"]:   # #2172 Configs and Profile broke out into three bar pages each
    bad("tree", f"the bar is {ui.get('bottom_nav')}, wanted Prof | Lnktree | Pers | Inventory | Buro | LLC | ID | Pay | Secrets | Text | Media | Bin | Configs | Profile (#2048; #2050; #2058)")
if (ui.get("bottom_nav_paging") or {}).get("pages") != [["prof", "lnktree", "pers"], ["inventory", "buro", "llc"], ["id", "pay", "secrets"], ["text", "media", "bin"], ["cfg-android", "cfg-desktop", "cfg-infra"], ["me-connect", "me-repos", "me-sync"]] or \
   (ui.get("bottom_nav_paging") or {}).get("names") != ["Lnktree", "Buro", "Vault", "Data", "Configs", "Profile"] or (ui.get("bottom_nav_paging") or {}).get("wrap", True) is not True:
    bad("tree", "#2050 the bar pages are not Lnktree (Prof, Lnktree, Pers) | Buro (Inventory, Buro, LLC) | Vault (ID, Pay, Secrets) | Configs (Configs), wrapping")
# #2050 the Vault page: ID & DD (as ID), Secrets Web + CLI (as Secrets) and Money moved out of Buro; Buro keeps its other rows; Configs stays behind the gear too
# #2529 the Vault page is ID (Docs, Records, Forms) | Pay (the former Money, Pay Cards one page) | Secrets (Web, CLI, Fleet, Devices)
def rows(i): return [(g["id"], g["pages"]) for g in secs.get(i, {}).get("groups", [])]
if rows("id") != [("id-docs", ["id-scroll", "ids", "id-vcards", "due-diligence"]), ("id-events", ["id-tickets", "id-bookings", "id-passes", "id-cal"]), ("id-records", ["id-self", "id-education", "id-professional", "id-health", "id-emergency", "id-addresses"]), ("id-forms", ["autocomplete", "acct-autocomplete"])] or \
   [p["id"] for p in sub("id", "due-diligence").get("pages", [])] != ["dd-shareholder", "personal-dd"] or \
   [p["id"] for p in sub("id", "autocomplete").get("pages", [])] != ["autocomplete-es", "autocomplete-br", "autocomplete-professional", "autocomplete-personal", "autocomplete-vault"] or \
   rows("pay") != [("pay-cards", ["pay-scroll", "pay-revolut", "pay-wise", "pay-santander", "paycards", "pay-loyalty"]), ("pay-accounts", ["pay-transfers", "pay-banks", "pay-brokers"])] or \
   [r for r in rows("secrets") if r[0] != "sec-fleet"] != [("sec-web", ["sec-scroll", "logins", "totp", "passkeys", "sec-recovery"]), ("sec-cli", ["ssh", "apitokens", "jwt", "certs", "sec-gpg", "sec-sops"]), ("sec-devices", ["sec-wifi", "sec-pins", "sec-auth"])] or \
   any(secs.get(i, {}).get("nav_mode") != "horizontal_two_rows" for i in ("id", "pay", "secrets")) or "money" in secs:
    bad("tree", "#2529 ID, Pay or Secrets does not hold its declared rows, or Money is still a section")
if [g["id"] for g in secs.get("buro", {}).get("groups", []) if g["id"] != "repo"] != ["financial", "portfolio", "events"]:   # #2172 the Repo group holds the repo viewer
    bad("tree", "#2050 Buro does not keep exactly its rows Financial, Portfolio and Events")
# #2050 correction (owner): bottom-nav page 4 is Buro's former Configs row (the declarative files), section declarative labelled Configs; the
# app's Configs screen is NOT on the bar (only behind the gear)
# #2098 the order is the declaration sections[declarative].page_order; the #2050 row stays its first five pages
_dec_ids = [p["id"] for p in secs.get("declarative", {}).get("pages", [])]
if _dec_ids != secs.get("declarative", {}).get("page_order") or _dec_ids[:5] != ["repos", "android", "desktop", "c3", "backup"] or secs.get("declarative", {}).get("label") != "Configs" or "configs" in ui.get("bottom_nav", []):
    bad("tree", "#2050 page 4 is not Buro's Configs row (Repos, Android, Desktop, C3, Import / Export), or the app Configs screen is on the bar")
if "configs" not in ui.get("settings", []): bad("tree", "#2050 Configs is no longer behind the gear (it joined the bar, it did not leave the top bar)")
if not {"id", "pay", "secrets"} <= set((ui.get("lnktree_cache") or {}).get("sections", [])): bad("tree", "#2050 the page cache does not cover ID, Pay and Secrets")
if "proj" in secs or ren.get("sections", {}).get("proj") != "lnktree": bad("renamed", "#2048 Proj is a section again, or page:proj/<id> does not resolve to lnktree/<id>")
PJ = ["pj-home", "pj-repos", "pj-unix", "pj-cg", "pj-capital", "pj-hardtech", "pj-wiki", "pj-projects", "pj-lecole42"]   # #2048 the former Proj section, same pages, same order
AREAS = ["lt-area-unix", "lt-area-cg", "lt-area-capital", "lt-area-hardtech", "lt-area-lecole42", "lt-area-front"]
if [p["id"] for p in secs.get("lnktree", {}).get("pages", [])] != ["lt-lnktree-site"] + PJ + AREAS or secs.get("lnktree", {}).get("nav_mode") != "horizontal_two_rows" or \
   [(g["id"], g["label"], g["pages"]) for g in secs.get("lnktree", {}).get("groups", [])] != [("lnktree", "Lnktree", ["lt-lnktree-site"]), ("projects", "Projects", PJ + AREAS)] or (secs.get("lnktree", {}).get("pages") or [{}])[0].get("id") != "lt-lnktree-site":
    bad("tree", "#2048 the Lnktree section is not the two rows Lnktree (the site) and Projects (Home, Repos, Unix, CG, Capital, Hardtech, Wiki, Projects, 42, then the six area trees), opening on lt-lnktree-site")
# #2019 the three linktree pages (QR Codes, VCard Personal, VCard Professional), #2048 moved out of Lnktree: QR Codes and VCard Personal are Pers > Connect,
# VCard Professional is Prof > Contact; each embeds its live linktree page and every old id of it (lnktree/<n>, lnktree/lt-<n>) resolves there
for _n, _to in (("qrcode", "pers/pers-vcard-personal"), ("vcard-personal", "pers/pers-vcard-personal"), ("vcard-professional", "prof/contact-vcard-professional")):
    for _old in (f"lnktree/{_n}", f"lnktree/lt-{_n}"):
        if ren.get("pages", {}).get(_old) != _to: bad("renamed", f"#2048 {_old} has no alias to {_to}")
for _to, _card in (("pers/pers-vcard-personal", "personal"), ("prof/contact-vcard-professional", "professional")):
    try: _b = json.load(open(os.path.join(app, f"data/ui/{_to}.json")))[0]
    except Exception: _b = {}
    if (_b.get("kind"), _b.get("id")) != ("vcard", _card): bad("tree", f"#2514 {_to} is not the {_card} VCard")
# #2514 the old Websites, DMs, QR Codes and web VCard pages ARE the two VCards now: their field parity is VCard2514Test, not the page file
VCARDS = ("pers/pers-vcard-personal", "prof/contact-vcard-professional")
if ui.get("default_section") != "lnktree": bad("tree", "the app does not open on the Lnktree entry")
for gone in ("health", "experiences", "socials"):
    if gone in secs: bad("tree", f"{gone} is a section again: it moved (ui.renamed keeps its ids working)")
def labels(ps): return [(p["id"], p["label"]) for p in ps]
if labels(secs.get("pers", {}).get("pages", [])) != [("personal-hub", "Personal"), ("pers-cards", "Personal Cards"), ("personal", "MySocials"), ("story", "Story"), ("ig0", "ig0"), ("ig1", "ig1"), ("ig2", "ig2"), ("face0", "face0"), ("pinterest", "Pinterest"), ("youtube", "YouTube"), ("tidal", "Tidal"), ("linkedin", "LinkedIn"), ("orkut", "Orkut"), ("icq", "ICQ"), ("dms", "DMs"), ("social", "Social"), ("biomed", "BioMed"), ("prakriti", "Prakriti"), ("astro", "Astro"), ("heritage", "Heritage"), ("geo", "Geo"), ("endurance", "Endurance"), ("growth", "Personal Growth"), ("community", "Community"), ("by30", "By 30"), ("by40", "By 40"), ("by50", "By 50"), ("trk-nav", "Nav"), ("trk-health", "Health"), ("trk-money", "Money"), ("trk-media", "Media"), ("shelf", "Shelf"), ("vinyl", "Vinyl"), ("bar", "Bar"), ("menu", "Menu"), ("theater", "Theater"), ("articles", "Articles"), ("pers-vcard-personal", "VCard Personal"), ("pers-id-es", "EU Spain ID"), ("pers-id-br", "Brasil ID")]:   # #2048 the Connect pages
    bad("tree", "Pers is not Media, Astro, Geo (#2050: DD moved to Buro > ID & DD), Endurance, Personal Growth, Community, By 30, By 40, By 50, Trackers (#2089: Health moved into it), Refs (#1976)")
if secs.get("pers", {}).get("nav_mode") != "horizontal_two_rows" or [(g["label"], g["pages"]) for g in secs.get("pers", {}).get("groups", [])] != [("Profiles", ["personal-hub", "pers-cards"]), ("Socials", ["personal", "story", "ig0", "ig1", "ig2", "face0", "pinterest", "youtube", "tidal", "linkedin", "orkut", "icq", "dms", "social"]), ("Scanners", ["biomed", "prakriti", "astro", "heritage"]), ("Achieves", ["geo", "endurance", "growth", "community", "by30", "by40", "by50"]), ("Trackers", ["trk-nav", "trk-health", "trk-money", "trk-media"]), ("Refs", ["shelf", "vinyl", "bar", "menu", "theater", "articles"]), ("Connect", ["pers-vcard-personal", "pers-id-es", "pers-id-br"])]:   # #2048 Connect = VCard Personal | DMs | Websites | QR Codes   # #2022
    bad("tree", "Pers is not Profiles | Media Astro (#2050 DD moved, #2089 Health moved) over Achieves | Geo Endurance Personal Growth Community By 30 By 40 By 50 (#1976), Trackers (#2089), Refs, Connect")
if sub("pers", "pers-profiles") or any(sub("pers", i).get("pages") for i in ["personal", "story", "ig0", "ig1", "ig2", "face0", "pinterest", "youtube", "tidal", "linkedin", "orkut", "icq", "dms", "social"]):
    bad("tree", "#2538 Media is not dissolved: every former Media page is a page of the Socials row")
# #2089 Health moved to Pers > Trackers > Health (the whole subtree, every page); Geo > Timeline became Trackers > Nav
if [(p["id"], p["label"]) for p in secs.get("pers", {}).get("pages", []) if p["id"].startswith("trk-")] != [("trk-nav", "Nav"), ("trk-health", "Health"), ("trk-money", "Money"), ("trk-media", "Media")]:
    bad("tree", "#2089 Pers > Trackers is not Nav, Health, Money, Media in that order")
if "health" in [p["id"] for p in secs.get("pers", {}).get("pages", [])] or "geo-timeline" in [p["id"] for p in sub("pers", "geo").get("pages", [])]:
    bad("tree", "#2089 Health or Geo > Timeline is still under its old parent (a move, not a copy)")
_det = secs.get("pers", {}).get("details", [])
if list(dict.fromkeys(d["group"] for d in _det if d["tab"] == "trk-health")) != ["Trackers", "Plan", "Performance"]:
    bad("tree", "Pers > Trackers > Health is not Trackers, Plan, Performance")
if [d["id"] for d in _det if d["group"] == "Trackers"] != ["tracked", "activities", "bodycomp", "hr", "sleep"] or \
   [d["id"] for d in _det if d["group"] == "Plan"] != ["home", "bio", "circadian", "biomarkers", "timeline", "objectives", "matrix", "culinary", "clash", "thermal", "hemo", "shop", "dossier", "workout"]:
    bad("tree", "Pers > Trackers > Health does not hold the 5 Trackers and 14 Plan pages in their old order")
if labels(secs.get("prof", {}).get("pages", [])) != [("prof-professional", "Professional"), ("prof-linkedin", "LinkedIn"), ("prof-portfolio", "Portfolio"), ("prof-developer", "Developer"), ("prof-cv", "CV"), ("leafy", "Leaf.y"), ("nexus", "Nexus.z"), ("stark", "Stark.x"), ("terrariumsai", "TerrariumSai"), ("kombuchaspirits", "KOMbucha&Spirits"), ("wellness-retreats", "Wellness&Retreats"), ("creativelab-sauna", "CreativeLab&Sauna"), ("education-sustainability", "Education & Sustainability"), ("contact-vcard-professional", "VCard Professional")] or \
   secs.get("prof", {}).get("nav_mode") != "horizontal_two_rows" or \
   [(g["id"], g["label"], g["pages"]) for g in secs.get("prof", {}).get("groups", [])] != [("profiles", "Profiles", ["prof-professional", "prof-linkedin", "prof-portfolio", "prof-developer", "prof-cv"]), ("companies", "Designers", ["leafy", "nexus", "stark"]), ("products", "Products", ["terrariumsai", "kombuchaspirits"]), ("experiences", "Experiences", ["wellness-retreats", "creativelab-sauna"]), ("ngo", "NGO", ["education-sustainability"]), ("contact", "Contact", ["contact-vcard-professional"])]:
    bad("tree", "Prof is not the rows Profiles (Professional, LinkedIn, Portfolio, Developer, CV as direct tabs), Designers (Leaf.y, Nexus.z, Stark.x) (#2022), Products, Experiences, NGO (#2505), Contact (VCard Professional) (#2035)")
if "prof-web" in set(ids(secs.get("prof", {}).get("pages"))) or ren.get("pages", {}).get("prof/prof-web") != "prof/prof-professional":
    bad("tree", "#2022 the prof-web container is declared again, or prof/prof-web does not resolve to prof/prof-professional")
for _gone in ("prof-profiles", "professional", "work", "study", "cv", "roadmap"):
    if _gone in set(ids(secs.get("prof", {}).get("pages"))): bad("tree", f"#1937 the removed Prof page {_gone} is declared again")
PROJ = {"unix": ["webapps", "superapp", "linux", "cloudy", "cloudme"], "cg": ["omniverse", "zirkusverse"], "capital": ["cb", "pm", "finterm"], "hardtech": ["biomed", "cad", "deepxtech"],
        "wiki": ["modernsc", "arcanum", "projects"], "projects": ["endeavours", "duckpeng"], "lecole42": ["algo", "graphic", "system", "mylibs", "curriculum", "agentic", "datascience", "machinelearning", "cyberwarfare", "dev"]}
_pjs = [p for p in secs.get("lnktree", {}).get("pages", []) if p["id"].startswith("pj-")]   # #2048 the Proj pages, in Lnktree > Projects
if [p["id"] for p in _pjs] != ["pj-home", "pj-repos"] + ["pj-" + g for g in PROJ] or \
   [re.sub(r"^[^\w]+ ", "", p["label"]) for p in _pjs] != ["Home", "Repos", "Unix", "CG", "Capital", "Hardtech", "Wiki", "Projects", "42"] or \
   any([c["id"] for c in next((p for p in _pjs if p["id"] == "pj-" + g), {}).get("pages", [])] != [f"pj-{g}-{l}" for l in ls] for g, ls in PROJ.items()):
    bad("tree", "Proj is not Home | Unix, CG, Capital, Hardtech, Wiki, Projects, 42 with every project leaf (#1914)")
for _o, _n in {"area-unix": "pj-unix", "area-cg": "pj-cg", "area-capital": "pj-capital", "area-hardtech": "pj-hardtech", "area-lecole42": "pj-lecole42", "area-front": "pj-projects"}.items():
    if ren.get("pages", {}).get("proj/" + _o) != "lnktree/" + _n: bad("renamed", f"ui.renamed.pages has no alias proj/{_o} -> lnktree/{_n} (#1914, #2048)")
if ren.get("pages", {}).get("proj/lnktree-site") != "lnktree/lt-lnktree-site": bad("renamed", "proj/lnktree-site does not alias lnktree/lt-lnktree-site (#1914)")
if "lnktree-site" in [p["id"] for p in secs.get("pers", {}).get("pages", [])] or "lnktree-site" in ids(secs.get("pers", {}).get("pages")):
    bad("tree", "the Lnktree tile is still under Pers (it moved to Proj)")
if ui.get("repo_tree", {}).get("group") not in {g["id"] for g in secs.get("lnktree", {}).get("groups", [])}:
    bad("tree", "ui.repo_tree.group is not a group of the Lnktree bottom-nav section (its Proj row)")
if ui.get("vault_rows", {}).get("projects", {}).get("section") != "lnktree":
    bad("tree", "Tasks > Projects does not take the Lnktree bottom-nav section's Proj group")
lc = ui.get("lnktree_cache", {})
if not {"pers", "prof", "lnktree"} <= set(lc.get("sections", [])):
    bad("tree", "the page cache does not cover Pers, Prof and Lnktree (#2048: with the Proj pages)")

# ---- N2 parity against the baseline
def resolve(section, page):
    key = f"{section}/{page}" if page else section
    to = ren.get("pages", {}).get(key)
    if to: return to.split("/", 1)[0], to.split("/", 1)[1] if "/" in to else None
    return ren.get("sections", {}).get(section, section), page

# #2536 Autocomplete heads the profile pages; what the page itself held is its last child, Vault
FORMER_2536 = {"id/autocomplete": "autocomplete-vault"}
def _first_leaf(ns, np):
    """#2050 the first leaf below the container ns/np in the live dump (its DFS order is the declaration's)."""
    if f"{ns}/{np}" in FORMER_2536: return now["pages"][f"{ns}/{FORMER_2536[f'{ns}/{np}']}"]
    head = now["pages"][f"{ns}/{np}"]["path"]
    return next((e for e in now["pages"].values() if e["section"] == ns and not e["container"] and e["path"][:len(head)] == head), now["pages"][f"{ns}/{np}"])

def norm(leaf):
    """A tile target inside a page ("page:<old section>/<old page>") is compared through the rename map."""
    m = re.match(r'^(.*)="(page|section):([^"/]*)(?:/([^"]*))?"$', leaf)
    if not m: return leaf
    s, p = resolve(m.group(3), m.group(4))
    return f'{m.group(1)}="{m.group(2)}:{s}' + (f"/{p}" if p else "") + '"'

RELABELED = {  # the owner's renames of #1901, and the page whose name the move gave to another page
    "pers/personal": "MySocials",   # #2538 the mySocials home is named for what it is in the Socials row
    "socials/socials-personal": "ig0",
    # #2048 OWNER_MOVED_2048: the pages of the removed Lnktree rows are named by their own section now (the same page)
    "lnktree/professional": "LinkedIn", "lnktree/personal": "ig0", "lnktree/health": "Record",
    "pers/geo-timeline": "Nav",   # #2089 the owner named Geo > Timeline's new home Trackers > Nav (the page file is byte-equal, held below)
    # #2305 the Unix row carries Cloud C3's project names (#2276)
    "lnktree/pj-unix-superapp": "📱 Cloudy-Android", "lnktree/pj-unix-cloudy": "☁️ Cloudy-C3", "lnktree/pj-unix-cloudme": "🙋 Cloud Me",
}
# #1976 the Achieves container (Personal Archives) is the second ROW of Pers now (ui.sections[pers].groups, label Achieves): its old ids resolve to its first tab Geo
ROW_1976 = {"experiences/achieves": "pers/geo", "experiences/geo": "pers/geo"}   # #1981 Geo is a container too (Summary | Globe | Atlas | Collections | Stats | Timeline): its leaves are held by test-geo-1976.sh over test/fixtures/geo-before-1981.json
# #1911 owner order: these three tabs embed their real site (the declared me-links.json URL) instead of the bundled mysocials mirror; the
# baseline value is compared through this table, ONLY on these pages (the Lnktree bottom-nav copies keep the mirrors)
EMBED1911 = {"pers/ig0": {"mysocials/instagram-diegocnmarcos_.html": "https://diegonmarcos.github.io/mySocials/instagram-diegocnmarcos_.html"},
             # #2048 OWNER_MOVED_2048: the removed Lnktree copies embedded the bundled mirror; their own section embeds the live page itself
             "prof/prof-linkedin": {"mysocials/linkedin.html": "https://diegonmarcos.github.io/mySocials/linkedin.html"},
             "pers/social": {"mysocials/social.html": "https://diegonmarcos.github.io/mySocials/social.html?nav=profiles"}}
def real(x, to):
    for old, new in EMBED1911.get(to, {}).items(): x = x.replace(old, new)
    return x
# #1937 OWNER-ORDERED REMOVAL: Prof > More (prof-profiles) and its subpages Professional, Work, Study (CV, Roadmap) were removed. These baseline pages are the only
# ones allowed to lose their content; each must still resolve (deep links, saved state) to Prof > Profiles (prof/prof-web). Nothing else may be lost.
# #2536 OWNER-ORDERED REPLACEMENT: ID's file browsers (IDs, Wallet) are drawn as the Wallet's cards and the Account launch tab is removed. Their
# ids must resolve to the page named here, which must be exactly that wallet_scroll page (test-id-pay-2536.sh holds the data parity).
OWNER_2536 = {"ids": ("ids", "ids"), "wallet": ("id-scroll", "all"), "account": ("ids", "ids")}
def owner_2536(tag, key):
    sec, pid = key.split("/", 1)
    if sec not in ("buro", "id") or pid not in OWNER_2536: return False
    to, page = OWNER_2536[pid]
    try: blk = json.load(open(os.path.join(app, "data/ui/id", to + ".json")))
    except (OSError, ValueError): blk = []
    if resolve(sec, pid) != ("id", to) or [(b.get("kind"), b.get("id"), b.get("page")) for b in blk] != [("fragment", "wallet_scroll", page)]:
        bad("parity", f"{tag} {key} (redrawn, #2536) does not resolve to the {page} page id/{to}")
    return True
OWNER_REMOVED_1937 = {"experiences/work", "experiences/study", "experiences/cv", "experiences/roadmap", "socials/socials-professional"}
for key, b in sorted(base["pages"].items()):
    sec, pid = key.split("/", 1)
    ns, np = resolve(sec, pid)
    if owner_2536("#1901", key): continue
    if key in ROW_1976:
        if f"{ns}/{np}" != ROW_1976[key]: bad("parity", f"{key} (a row since #1976) resolves to {ns}/{np}, wanted {ROW_1976[key]}")
        continue
    if key in OWNER_REMOVED_1937:
        if (ns, np) != ("prof", "prof-professional"): bad("parity", f"{key} (owner-removed, #1937) resolves to {ns}/{np}, wanted prof/prof-professional")
        continue
    if key == "profile/profile":   # #2264 the avatar opens the default shared Profile; what it held is in ID, Secrets and Configs (test-profile-moved-2264.sh)
        b = dict(b, leaves=[x.replace("account_profile", "app_profile") for x in b["leaves"]])
    if ns not in secs:
        bad("parity", f"{key}: its section {ns} is not declared"); continue
    t = now["pages"].get(f"{ns}/{np}")
    if t is None:
        bad("parity", f"{key} -> {ns}/{np}: the page is gone"); continue
    tlabel = t["label"]
    if not b["container"] and t["container"]:   # #2050 a moved leaf heads a container now (Pers > DD = Buro > ID & DD > DD > Dossier): its content is the first leaf
        t = _first_leaf(ns, np)
    if b["container"] != t["container"]:
        bad("parity", f"{key} -> {ns}/{np}: a container became a leaf or the other way round")
    have = {norm(x) for x in t["leaves"]}
    for leaf in b["leaves"]:
        if norm(real(leaf, f"{ns}/{np}")) not in have:
            bad("parity", f"{key} -> {ns}/{np}: the field {leaf[:110]} is gone")
    for u in b["urls"]:
        if real(u, f"{ns}/{np}") not in t["urls"]: bad("parity", f"{key} -> {ns}/{np}: the url {u} is gone")
    for tg in b["targets"]:
        n = norm(f'x="{tg}"')[3:-1]
        if n not in t["targets"]: bad("parity", f"{key} -> {ns}/{np}: the tile target {tg} is gone")
    if b["label"] and tlabel != RELABELED.get(key, b["label"]):
        if f"{ns}/{np}" not in VCARDS: bad("parity", f"{key} -> {ns}/{np}: the label {b['label']!r} became {t['label']!r}")
# the Lnktree bottom-nav pages (restored, lt- ids) also live on as the reorganised pages of Pers, Prof and Proj: those hold every baseline field too
ALSO = {"leafy": "prof/leafy", "nexus": "prof/nexus", "stark": "prof/stark", "personal": "pers/ig0",
        "health": "pers/health-profile", "dd": "/".join(resolve("pers", "dd")), "astro": "pers/astro", }   # #2050 DD lives where pers/dd resolves
for pid, to in ALSO.items():
    b = base["pages"].get(f"lnktree/{pid}")
    t = now["pages"].get(to)
    if t is not None and t["container"]: t = _first_leaf(*to.split("/", 1))
    if b is None or t is None:
        bad("parity", f"lnktree/{pid} is also expected at {to}: one of them is gone"); continue
    have = {norm(x) for x in t["leaves"]}
    for leaf in b["leaves"]:
        if norm(real(leaf, to)) not in have: bad("parity", f"lnktree/{pid} -> {to}: the field {leaf[:110]} is gone")
# #2048 parity: every page of the Lnktree and Proj sections before #2048 (test/fixtures/nav-before-2048.json) resolves to a declared page that holds the
# same block (same kind and id, same url or registry area or QR items); a bundled mySocials mirror counts as its live https page (query ignored)
def _same_url(a, b):
    m = lambda u: re.sub(r"^mysocials/", "https://diegonmarcos.github.io/mySocials/", u or "").split("?")[0]
    return m(a) == m(b)
try: _b48 = json.load(open(os.path.join(app, "test/fixtures/nav-before-2048.json"), encoding="utf-8"))["pages"]
except (OSError, ValueError, KeyError): _b48 = {}; bad("parity", "test/fixtures/nav-before-2048.json is missing")
def _detail(sec, pid): return next((d for d in secs.get(sec, {}).get("details", []) if d["id"] == pid), None)
def _file(sec, chain):
    d = _detail(sec, chain[-1])
    return os.path.join(app, "data/ui", sec, *([d["file"]] if d else chain)) + ".json"
def _path(sec, pid):
    if _detail(sec, pid): return [pid]   # #2403 a former subpage that is a section of its tab's page
    def walk(ps, d):
        for p in ps or []:
            if p["id"] == pid: return d + [pid]
            r = walk(p.get("pages"), d + [p["id"]])
            if r: return r
    return walk(secs.get(sec, {}).get("pages"), [])
def _leaf_chain(sec, chain):
    if chain and _detail(sec, chain[-1]): return chain
    ps = secs.get(sec, {}).get("pages")
    node = None
    for c in chain:
        node = next((p for p in ps or [] if p["id"] == c), None); ps = (node or {}).get("pages")
    while node and node.get("pages"):
        node = next((p for p in node["pages"] if p["id"] == FORMER_2536.get(f"{sec}/{node['id']}")), node["pages"][0]); chain = chain + [node["id"]]
    return chain
try: _c48 = json.load(open(os.path.join(app, "test/fixtures/nav-before-2048.json"), encoding="utf-8")).get("containers", [])
except (OSError, ValueError): _c48 = []
if len(_b48) != 47 or len(_c48) != 7: bad("parity", f"#2048 the before-list holds {len(_b48)} pages and {len(_c48)} containers, wanted 47 and 7")
for key in _c48:
    ns, np = resolve(*key.split("/", 1))
    if not _path(ns, np): bad("parity", f"#2048 the container {key} resolves to {ns}/{np}, which is not declared")
for key, blk in sorted(_b48.items()):
    sec, pid = key.split("/", 1)
    ns, np = resolve(sec, pid)
    chain = _path(ns, np) if np else None
    if not chain: bad("parity", f"#2048 {key} resolves to {ns}/{np}, which is not a declared page"); continue
    chain = _leaf_chain(ns, chain)   # #2050 a page that heads a container now (DD) is compared by its first leaf
    try: nb = json.load(open(_file(ns, chain), encoding="utf-8"))[0]
    except (OSError, ValueError, IndexError): bad("parity", f"#2048 {key} -> {ns}/{np}: no page file"); continue
    if (nb.get("kind"), nb.get("id")) != (blk.get("kind"), blk.get("id")) or not _same_url(nb.get("url"), blk.get("url")) or nb.get("area") != blk.get("area") or nb.get("items") != blk.get("items"):
        if f"{ns}/{np}" not in VCARDS: bad("parity", f"#2048 {key} -> {ns}/{np} holds another page ({nb.get('id')} {nb.get('url') or nb.get('area')}, was {blk.get('id')} {blk.get('url') or blk.get('area')})")
# #2050 parity: the WHOLE tree before #2050 (test/fixtures/nav-before-2050.json, written once by test/nav-snapshot.py): every page resolves through
# ui.renamed to a declared page (a page that heads a container now: its first leaf) whose file is byte-identical, with the same label and launch
# action; every container resolves to a declared page; every section stays declared and every bar section stays on the bar
import hashlib
def _node(sec, chain):
    if _detail(sec, chain[-1]): return _detail(sec, chain[-1])
    ps, node = secs.get(sec, {}).get("pages"), None
    for c in chain:
        node = next((p for p in ps or [] if p["id"] == c), None); ps = (node or {}).get("pages")
    return node or {}
# #2050b the second fixture: the tree as #2050 first shipped it (nav-before-2050b.json); its page 4 held the app's Configs screen, which the
# owner took off the bar again (OWNER_OFF_BAR_2050B), and Buro's Configs row moved to page 4
OWNER_OFF_BAR_2050B = {"configs"}
# owner-ordered content change (2026-12, Geo > Summary long stays: cities table and Long Stays text; test-geo-1976.sh declares it): the before-snapshot stays as it was, the page
# file may be EITHER the snapshot bytes OR exactly these bytes (sha1 pinned, so any other edit is still red)
# #2264 the avatar page draws the default shared Profile (app_profile); what it held is in ID, Secrets and Configs (test-profile-moved-2264.sh)
# #2538 Pers > Personal became the category hub (its portfolio page is still its `url`, checked below)
OWNER_CONTENT = {"pers/personal-hub": "e46fbe67b934be8a7f7998c7797de497f2308b66", "pers/geo-summary": "046dab90e1a2d55c92fca4762bb525bf8cccaa38", "profile/profile": "77c5940c93c64224d2b0ef33fae6f74385373a05",
                 # #2305 the Unix page files are generated (data/regen-proj-row.py); their urls are held by proj-repo-urls-1932.json
                 "lnktree/pj-unix-superapp": "b4fc761e5e0b201505c43586c3d797dd4d4bf9f1", "lnktree/pj-unix-cloudy": "947dce14ac403ba549df15e9024230106a231c6b",
                 "lnktree/pj-unix-cloudme": "26f16e858d4a3a0f30a8f3d8f0e5ccf022a7bb2e",
                 # #2513 cloudy-u-desktop is now cloud-me-pub-stack: the two pages name the repository by its new name
                 "buro/desktop": "ea942cad6db0c16aae6c0b3bac0ab35b087918f4", "buro/repos": "25f057e3ce422f73509a0e78d3a2cd6087371c97"}
for _fx, _tag, _np, _nc, _offbar in (("nav-before-2050.json", "#2050", 165, 12, set()), ("nav-before-2050b.json", "#2050b", 165, 13, OWNER_OFF_BAR_2050B)):
    try: _n50 = json.load(open(os.path.join(app, "test/fixtures", _fx), encoding="utf-8"))
    except (OSError, ValueError): _n50 = {}; bad("parity", f"test/fixtures/{_fx} is missing")
    if len(_n50.get("pages", {})) != _np or len(_n50.get("containers", [])) != _nc: bad("parity", f"{_tag} the before-tree holds {len(_n50.get('pages', {}))} pages and {len(_n50.get('containers', []))} containers, wanted {_np} and {_nc}")
    for key in _n50.get("containers", []):
        ns, np = resolve(*key.split("/", 1))
        if not _path(ns, np): bad("parity", f"{_tag} the container {key} resolves to {ns}/{np}, which is not declared")
    for key, b in sorted(_n50.get("pages", {}).items()):
        if owner_2536(_tag, key): continue
        ns, np = resolve(*key.split("/", 1))
        chain = _path(ns, np) if np else None
        if not chain: bad("parity", f"{_tag} {key} resolves to {ns}/{np}, which is not a declared page"); continue
        if f"{ns}/{np}" not in VCARDS and (_node(ns, chain).get("label") != RELABELED.get(key, b["label"])): bad("parity", f"{_tag} {key} -> {ns}/{np}: the label {b['label']!r} became {_node(ns, chain).get('label')!r}")
        lc = _leaf_chain(ns, chain)
        if _node(ns, lc).get("action", None) != b.get("action", None): bad("parity", f"{_tag} {key} -> {ns}/{np}: the launch action changed")
        f = _file(ns, lc)
        sha = hashlib.sha1(open(f, "rb").read()).hexdigest() if os.path.exists(f) else None
        if f"{ns}/{np}" not in VCARDS and (sha != b["sha1"] and sha != OWNER_CONTENT.get(key)): bad("parity", f"{_tag} {key} -> {ns}/{'/'.join(lc)}: the page file is {'missing' if sha is None else 'not the same content'}")
    for _s in _n50.get("sections", {}):
        if ren.get("sections", {}).get(_s, _s) not in secs: bad("parity", f"{_tag} the section {_s} is gone")
    for _i in _n50.get("bottom_nav", []):
        if ren.get("sections", {}).get(_i, _i) not in ui.get("bottom_nav", []) and _i not in _offbar: bad("parity", f"{_tag} the bar section {_i} left the bar")
# every section's own data (Health's metric taxonomy, the Achieves migration ...) is still declared, on the section that took it over
allextras = {x for s in now["sections"] for x in s["extras"]}
for s in base["sections"]:
    for x in s["extras"]:
        if x not in allextras: bad("parity", f"section {s['id']}: the declaration {x[:110]} is gone")
# #1937 every id of the removed pages (the 1901 layout ones included) resolves to Prof > Profiles
for _old in ("prof/prof-profiles", "prof/professional", "prof/work", "prof/study", "prof/cv", "prof/roadmap"):
    if ren.get("pages", {}).get(_old) != "prof/prof-professional": bad("renamed", f"ui.renamed.pages has no alias {_old} -> prof/prof-professional (#1937, #2022)")
if os.path.isdir(os.path.join(app, "data/ui/prof/prof-profiles")): bad("parity", "data/ui/prof/prof-profiles is back (#1937 removed it)")
# the bar: every old bar section is a bar section of the new tree
for i in base["bottom_nav"]:
    if resolve(i, None)[0] not in ui.get("bottom_nav", []) and not secs.get(resolve(i, None)[0], {}).get("hosted"): bad("parity", f"the old bar section {i} resolves to {resolve(i, None)[0]}, which is not on the bar (nor a hosted section whose pages are)")   # #2172
# #2005 field parity: the bar only reordered (same seven entries, nothing dropped), and Pers Profiles gained ONLY personal-hub + social
_oldbar = ["pers", "prof", "lnktree", "inventory", "buro", "llc", "id", "pay", "secrets", "text", "media", "bin", "cfg-android", "cfg-desktop", "cfg-infra", "me-connect", "me-repos", "me-sync"]   # #2172 Configs, Profile broken out; #2058 Text, Media, Bin joined (the Data page)   # #2050 correction: page 4 is Buro's Configs row, the app Configs screen left the bar   # #2048 owner order: Proj left the bar (its pages are Lnktree > Projects); #2050 ID, Pay, Secrets, Configs joined; nothing else may
if sorted(ui.get("bottom_nav", [])) != sorted(_oldbar): bad("parity", f"the bar entries changed, not only their order: {ui.get('bottom_nav')}")
if resolve("proj", "pj-home") != ("lnktree", "pj-home") or "pj-home" not in ids(secs.get("lnktree", {}).get("pages")): bad("parity", "#2048 page:proj/pj-home does not land on Lnktree > Projects > Home")
_pp = [p["id"] for p in secs["pers"]["pages"]]
# #2538 every former Profiles row page and every former Media page lives on, under Socials or Scanners; Media alone is gone (its path forwards to MySocials)
if _pp[:20] != ["personal-hub", "pers-cards", "personal", "story", "ig0", "ig1", "ig2", "face0", "pinterest", "youtube", "tidal", "linkedin", "orkut", "icq", "dms", "social", "biomed", "prakriti", "astro", "heritage"]: bad("parity", f"the Profiles, Socials and Scanners pages are {_pp[:20]}")
for _i in ["personal", "story", "ig0", "ig1", "ig2", "face0", "pinterest", "youtube", "tidal", "linkedin", "orkut", "icq", "dms"]:
    if resolve("pers", "pers-profiles/" + _i) != ("pers", _i): bad("parity", f"#2538 the old Media path of {_i} does not forward")
if resolve("pers", "pers-profiles") != ("pers", "personal"): bad("parity", "#2538 page:pers/pers-profiles does not forward to MySocials")
if [g["pages"] for g in secs["pers"]["groups"][:3]] != [_pp[:2], _pp[2:16], _pp[16:20]]: bad("parity", "the three first Pers rows differ from the page strip")
_dd = resolve("pers", "dd")
if "dd" in _pp or _leaf_chain(_dd[0], _path(*_dd) or [])[-1:] != ["dd-shareholder"]: bad("parity", f"#2050 page:pers/dd does not land on the DD dossier (dd-shareholder): it resolves to {_dd}")
_hub = json.load(open(os.path.join(app, "data/ui/pers/personal-hub.json"), encoding="utf-8"))
# #2020 the hub is the embedded portfolio page now; the four pages its tiles opened are entries of that page (the snapshot), with the same targets
_pf = [e["target"] for e in json.load(open(os.path.join(app, "data/web/personal-portfolio.json"), encoding="utf-8"))["entries"]]
_tg = [t for t in ["page:pers/personal", "page:pers/social", "page:pers/trk-health", "page:pers/astro"] if t in _pf]
if _tg != ["page:pers/personal", "page:pers/social", "page:pers/trk-health", "page:pers/astro"]: bad("parity", f"personal-hub links {_tg}")
if _hub[0].get("url") != "https://diegonmarcos.github.io/mySocials/portfolio.html": bad("parity", "personal-hub does not embed the mySocials portfolio page")
_so = json.load(open(os.path.join(app, "data/ui/pers/social.json"), encoding="utf-8"))[0]
if _so.get("url") != "https://diegonmarcos.github.io/mySocials/social.html?nav=profiles": bad("parity", "social does not embed the mySocials social.html https URL")
# #2013 Refs: Shelf | Vinyl | Bar | Menu | Theater MOVED out of Media into the third Pers group (after Achieves), plus Articles (the GONZO archive); nothing dropped
_refs = ["shelf", "vinyl", "bar", "menu", "theater", "articles"]
if [g["id"] for g in secs["pers"]["groups"]] != ["profiles", "socials", "scanners", "achieves", "trackers", "refs", "connect"] or [g["pages"] for g in secs["pers"]["groups"]][5] != _refs: bad("parity", "Pers has no group Refs (shelf vinyl bar menu theater articles) after Achieves and Trackers")
if any(i in secs["pers"]["groups"][1]["pages"] for i in _refs) or any(not os.path.exists(os.path.join(app, "data/ui/pers", i + ".json")) for i in _refs) or os.path.isdir(os.path.join(app, "data/ui/pers/pers-profiles")): bad("parity", "a Refs page is listed in Socials or its file is missing, or the Media folder is back (moved, not copied or dropped)")
for _i in _refs[:5]:
    if resolve("pers", "pers-profiles/" + _i) != ("pers", _i): bad("parity", f"the old Media path of {_i} does not resolve through ui.renamed")
_ar = json.load(open(os.path.join(app, "data/ui/pers/articles.json"), encoding="utf-8"))[0]
if _ar.get("url") != "https://diegonmarcos.github.io/mySocials/articles.html" or _ar.get("id") != "web": bad("parity", "articles does not embed the mySocials articles.html https URL")
# a moved page carries its content once: every old page file exists once more (no file is left behind in a retired folder)
for gone in ("health", "experiences", "socials"):
    if os.path.isdir(os.path.join(app, "data/ui", gone)): bad("parity", f"data/ui/{gone} is back (a copy, not a move)")

# ---- N3 the rename map
for old, to in ren.get("pages", {}).items():
    s, _, p = to.partition("/")
    if s not in secs or (p and p not in list(ids(secs[s].get("pages"))) + [d["id"] for d in secs[s].get("details", [])]): bad("renamed", f"ui.renamed.pages[{old}] names {to}, which is not a page of the tree")
for old, to in ren.get("sections", {}).items():
    if to not in secs: bad("renamed", f"ui.renamed.sections[{old}] names {to}, which is not a section")
    if old in secs: bad("renamed", f"ui.renamed.sections[{old}] is a live section")
if "lnktree" in ren.get("sections", {}): bad("renamed", "ui.renamed.sections still sends lnktree away (it is a bar section again)")
for key in base["pages"]:
    if key.split("/", 1)[0] not in secs and key not in ren.get("pages", {}):   # a page of a section that is gone needs its entry; the live sections' ids are unchanged
        bad("renamed", f"ui.renamed.pages has no entry for the old page {key}")
# #1913 the Instagram and Social tabs were replaced by the mySocials page tabs: their ids still resolve, to a declared tab
for old in ("pers/instagram",):   # #2005 pers/social is a live page again (Social), so it is no alias any more
    if ren.get("pages", {}).get(old) != "pers/ig0": bad("renamed", f"ui.renamed.pages has no alias {old} -> pers/ig0 (the replaced Pers > Profiles tab)")
for s in base["sections"]:
    if s["id"] not in ren.get("sections", {}) and s["id"] not in secs:
        bad("renamed", f"ui.renamed.sections has no entry for the old section {s['id']}")
src = lambda f: open(os.path.join(app, f), encoding="utf-8").read() if os.path.exists(os.path.join(app, f)) else ""
lr = src("app/src/main/java/com/diegonmarcos/cloudme/LegacyRoutes.kt")
if "fun renamed(" not in lr or "table.pages[key]" not in lr or "table.sections[section]" not in lr or "fun load(" not in lr or "assets.open(ASSET)" not in lr:
    bad("renamed", "LegacyRoutes does not apply ui.renamed (pages first, then the section alias)")
if "'renamed.json'" not in src("app/build.gradle") or "ui.renamed.pages[" not in src("app/build.gradle") or "UI_RENAMED" in src("app/build.gradle"):
    bad("renamed", "app/build.gradle does not write ui.renamed to the renamed.json asset (not a BuildConfig field) and validate it")
mo = src("app/src/main/java/com/diegonmarcos/cloudme/MainActivity.kt")
if "LegacyRoutes.resolve(sectionId, pageId)" not in mo or "LegacyRoutes.load(this)" not in mo:
    bad("renamed", "MainActivity.open does not resolve the id through LegacyRoutes (deep links and the SuperApp Me row would miss)")

# ---- N4 every tile opens its own site; the URL is declared data
SITES = {  # tile -> (page file, the url it embeds)
    "Prof > Leaf.y": ("data/ui/prof/leafy.json", "https://diegonmarcos.github.io/leafy/"),
    "Prof > Nexus.z": ("data/ui/prof/nexus.json", "https://diegonmarcos.github.io/nexus/"),
    "Prof > Stark.x": ("data/ui/prof/stark.json", "https://diegonmarcos.github.io/stark/"),
    "Pers > Media > Personal": ("data/ui/pers/personal.json", "https://diegonmarcos.github.io/mySocials/"),
    "Prof > Profiles > Professional": ("data/ui/prof/prof-professional.json", "https://diegonmarcos.com/"),
    "Prof > Profiles > Portfolio": ("data/ui/prof/prof-portfolio.json", "https://diegonmarcos.github.io/cv_web/"),
    "Prof > Profiles > Developer": ("data/ui/prof/prof-developer.json", "https://github.com/diegonmarcos"),
    "Prof > Profiles > CV": ("data/ui/prof/prof-cv.json", "https://diegonmarcos.github.io/cv_pdf/"),
    "Pers > Media > ig0": ("data/ui/pers/ig0.json", "https://diegonmarcos.github.io/mySocials/instagram-diegocnmarcos_.html"),
    "Pers > Media > ig1": ("data/ui/pers/ig1.json", "https://diegonmarcos.github.io/mySocials/instagram-diegocmarcos_.html"),
    "Pers > Media > ig2": ("data/ui/pers/ig2.json", "https://diegonmarcos.github.io/mySocials/instagram-diegonmarcos.html"),
    "Pers > Media > face0": ("data/ui/pers/face0.json", "https://diegonmarcos.github.io/mySocials/facebook-diegonmarcos.html"),
    "Pers > Media > Pinterest": ("data/ui/pers/pinterest.json", "https://diegonmarcos.github.io/mySocials/pinterest.html"),
    "Pers > Media > YouTube": ("data/ui/pers/youtube.json", "https://diegonmarcos.github.io/mySocials/youtube.html"),
    "Pers > Media > Tidal": ("data/ui/pers/tidal.json", "https://diegonmarcos.github.io/mySocials/tidal.html"),
    "Pers > Media > LinkedIn": ("data/ui/pers/linkedin.json", "https://diegonmarcos.github.io/mySocials/linkedin.html"),
    "Pers > Media > Orkut": ("data/ui/pers/orkut.json", "https://diegonmarcos.github.io/mySocials/orkut.html"),
    "Pers > Astro": ("data/ui/pers/astro.json", "https://diegonmarcos.github.io/myAstro/"),
    "Pers > Prakriti": ("data/ui/pers/prakriti.json", "https://diegonmarcos.github.io/pakriti/"),
        "Lnktree (bottom nav) > Lnktree": ("data/ui/lnktree/lt-lnktree-site.json", "https://linktree.diegonmarcos.com/"),
    # #2048 the Lnktree copy of Leaf.y left with its row (owner order): Prof > Leaf.y above is the page; the Connect pages are checked here instead
}
for tile, (f, url) in SITES.items():
    try: blocks = json.load(open(os.path.join(app, f), encoding="utf-8"))
    except (OSError, ValueError): bad("urls", f"{tile}: {f} is missing"); continue
    if len(blocks) != 1 or blocks[0].get("kind") != "fragment" or blocks[0].get("id") != "web" or blocks[0].get("url") != url:
        bad("urls", f"{tile} does not open {url} embedded")
    if not url.startswith("https://") and not os.path.exists(os.path.join(app, "data/web", url)):
        bad("urls", f"{tile}: the bundled page {url} does not exist")
# #1914 every Proj leaf embeds the URL its me-links.json entry declares (derived from the SoT), no two the same
_seen = {}
for e in json.load(open(os.path.join(app, "data/web/me-links.json")))["entries"]:
    if e["section"] != "lnktree" or not e.get("path", [""])[0].startswith("pj-"): continue   # #2048 the Proj leaves are Lnktree > Projects pages
    f = os.path.join(app, "data/ui/lnktree", *e["path"]) + ".json"
    try: b = json.load(open(f, encoding="utf-8"))[0]
    except (OSError, ValueError): bad("urls", f"Proj leaf {e['id']}: {f} is missing"); continue
    if b.get("url") != e["url"] or b.get("kind") != "fragment" or b.get("id") != "web": bad("urls", f"Proj leaf {e['id']} does not embed {e['url']}")
    if e["url"] in _seen: bad("urls", f"Proj leaves {_seen[e['url']]} and {e['id']} embed the same page")
    _seen[e["url"]] = e["id"]
if len(_seen) != 28: bad("urls", f"Proj holds {len(_seen)} leaves, wanted the 28 of Unix, CG, Capital, Hardtech, Wiki, Projects, 42")
main = os.path.join(app, "app/src/main/java")
for r, _, fs in os.walk(main):
    for f in fs:
        if not f.endswith(".kt"): continue
        t = open(os.path.join(r, f), encoding="utf-8").read()
        t = re.sub(r"/\*.*?\*/", "", t, flags=re.S); t = re.sub(r"(?m)^\s*//.*$", "", t)
        for host in ("diegonmarcos.com", "diegonmarcos.github.io", "linktree.", "linkedin.com"):
            for m in re.finditer(r'"[^"\n]*' + re.escape(host) + r'[^"\n]*"', t):
                if "BuildConfig" in m.group(0): continue
                bad("urls", f"{os.path.relpath(os.path.join(r, f), app)} carries the literal {m.group(0)[:80]}: tile URLs are declared data")

# ---- N6 the Cloud Me profile page (page:profile/profile, the SuperApp Me row's former Profile tile, #1906) stays reachable: it is its own settings section
# (the avatar at the top right), the very page that carries libs:account-ui's profile, so no copy under Pers is added (a copy would be a second page for one content).
_ps = secs.get("profile", {})
if "profile" not in ui.get("settings", []): bad("profile", "profile is not a settings section (the avatar no longer opens it)")
if [p.get("id") for p in _ps.get("pages", [])] != ["profile"]: bad("profile", "page profile/profile is not declared")
try: _pb = json.load(open(os.path.join(app, "data/ui/profile/profile.json"), encoding="utf-8"))
except (OSError, ValueError): _pb = None
if _pb != [{"kind": "fragment", "id": "app_profile"}]: bad("profile", "data/ui/profile/profile.json no longer draws the default shared Profile")
if "profile/profile" in ren.get("pages", {}) or "profile" in ren.get("sections", {}): bad("profile", "profile/profile is renamed away although it is a live page")

# ---- N5 the emulator walk
walk = src("test/emulator-me-socials.sh")
for need in ("section:pers", "section:prof", "section:proj", "me-pers", "me-prof", "me-proj", "page:health/home", "page:lnktree/leafy"):
    if need not in walk: bad("walk", f"emulator-me-socials.sh does not visit/screenshot {need}")
for line in out: print(line)
PY
}

expect_green() { local r; r="$(check_tree "$APP")"; if [ -z "$r" ]; then ok "the tree is green"; else bad "the tree is not green"; echo "$r" | sed 's/^/        /'; fi; }
only() { check_tree "$APP" | cut -f1 | grep -qx "$1" && return 1 || return 0; }
echo "== checks on the real tree =="
expect_green
for t in "tree|the bar, subpages, groups and defaults are as declared (#2048: Lnktree = Lnktree and Projects, Lnktree the default; #2050 the bar pages Lnktree | Buro | Vault (ID, Pay, Secrets) | Configs)" \
         "parity|every page, field, url and tile target of the baseline tree is still there (field parity)" \
         "renamed|ui.renamed lists every old page and section, names only live pages, and LegacyRoutes loads and applies it" \
         "urls|every tile opens its own site, the URL is declared data and no Kotlin file carries one" \
         "walk|the emulator walk visits Pers, Prof and Proj and screenshots each default page"; do
  id="${t%%|*}"; name="${t#*|}"
  if only "$id"; then ok "$name"; else bad "$name"; check_tree "$APP" | grep "^$id" | sed 's/^/        /'; fi
done

echo "== mutations: each check must go red on its own break =="
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mkdir -p "$W/base"; cp -r "$APP/app" "$APP/data" "$APP/test" "$APP/build.json" "$W/base/" 2>/dev/null; rm -rf "$W/base/app/build"
mutant() { # id description command-run-in-copy
  local id="$1" desc="$2" cmd="$3" d="$W/m"
  rm -rf "$d"; cp -r "$W/base" "$d"
  ( cd "$d" && eval "$cmd" ) >/dev/null 2>&1
  if check_tree "$d" | cut -f1 | grep -qx "$id"; then ok "red: $desc"; else bad "NOT red: $desc"; fi
}
J='python3 -c'
BJ="import json;d=json.load(open('build.json'));U=d['ui'];S={s['id']:s for s in U['sections']}"
W_="json.dump(d,open('build.json','w'),indent=1)"
# parity: a field, a page, a block, a value, a tile target, section data
mutant parity "a field is dropped from a moved Leaf.y page" "$J \"import json;f='data/ui/prof/leafy.json';d=json.load(open(f));d[0].pop('url');json.dump(d,open(f,'w'))\""
mutant parity "a page's content is emptied (DD)" "echo '[]' > \"\$(find data/ui -name dd-shareholder.json | head -1)\""
mutant parity "the moved DD loses its alias (#2050)" "$J \"$BJ;U['renamed']['pages'].pop('pers/dd');$W_\""
mutant parity "Pay Cards is dropped (#2050)" "$J \"$BJ;[s.__setitem__('pages',[p for p in s['pages'] if p['id']!='paycards']) or [g['pages'].remove('paycards') for g in s.get('groups',[]) if 'paycards' in g['pages']] for s in U['sections'] if 'paycards' in [p['id'] for p in s['pages']]];$W_\""
mutant parity "Personal DD is relabelled (#2050)" "$J \"$BJ;F=lambda ps:[F(p.get('pages',[])) or (p.__setitem__('label','PDD') if p['id']=='personal-dd' else None) for p in ps];[F(s['pages']) for s in U['sections']];$W_\""
mutant parity "the Pay Cards file is changed (#2050)" "sed -i 's/Pay cards/Paycards/' \"\$(find data/ui -name paycards.json | head -1)\""
mutant tree "DD is back in Pers (#2050)" "$J \"$BJ;S['pers']['pages'].insert(6,{'id':'dd','label':'DD','icon':'ic_nav_buro'});S['pers']['groups'][0]['pages'].append('dd');$W_\""
mutant tree "the Vault page is not named (#2050)" "$J \"$BJ;U['bottom_nav_paging']['names'][2]='Buro 2';$W_\""
mutant tree "the pages do not wrap (#2050)" "$J \"$BJ;U['bottom_nav_paging']['wrap']=False;$W_\""
mutant tree "Secrets goes back into Buro (#2050)" "$J \"$BJ;S['buro']['groups'].insert(0,S['secrets']['groups'][0]);$W_\""
mutant tree "Configs leaves the gear (#2050)" "$J \"$BJ;U['settings'].remove('configs');$W_\""
mutant tree "the app Configs screen is back on the bar (#2050)" "$J \"$BJ;U['bottom_nav'].append('configs');U['bottom_nav_paging']['pages'][3].append('configs');$W_\""
mutant tree "Repos goes back into Buro (#2050)" "$J \"$BJ;S['buro']['pages'].append(S['declarative']['pages'].pop(0));$W_\""
mutant parity "the old buro/backup link loses its alias (#2050)" "$J \"$BJ;U['renamed']['pages'].pop('buro/backup');$W_\""
mutant parity "a moved Secrets page has no alias (#2050)" "$J \"$BJ;U['renamed']['pages'].pop('buro/totp');$W_\""
mutant parity "the bar loses Pay, the former Money (#2050, #2529)" "$J \"$BJ;U['bottom_nav'].remove('pay');U['bottom_nav_paging']['pages'][2].remove('pay');$W_\""
mutant parity "a ledger field is dropped from a moved Personal Archives tab" "$J \"import json;f='data/ui/pers/by40.json';d=json.load(open(f));l=d[0]['ledgers'][0];l['fields']=l['fields'][1:];json.dump(d,open(f,'w'))\""
mutant renamed "a removed Prof page id (work) no longer resolves to Profiles (#1937)" "$J \"$BJ;U['renamed']['pages'].pop('prof/work');$W_\""
mutant parity "an old experiences id (cv) resolves elsewhere than Profiles (#1937)" "$J \"$BJ;U['renamed']['pages']['experiences/cv']='pers/geo';$W_\""
mutant tree "a third Lnktree row comes back (#2048)" "$J \"$BJ;S['lnktree']['groups'].append({'id':'vcards','label':'Contact','pages':['lt-lnktree-site']});$W_\""
mutant tree "the Projects row is labelled Proj (#2048)" "$J \"$BJ;S['lnktree']['groups'][1]['label']='Proj';$W_\""
mutant tree "Repos is dropped from the Projects row (#2048)" "$J \"$BJ;S['lnktree']['groups'][1]['pages'].remove('pj-repos');$W_\""
mutant tree "the area trees come before the Proj pages (#2048)" "$J \"$BJ;P=S['lnktree']['pages'];P[1:1]=P[-6:];del P[-6:];$W_\""
mutant tree "Proj is back on the bar (#2048)" "$J \"$BJ;U['bottom_nav'].insert(1,'proj');U['bottom_nav_paging']['pages'][0].append('proj');U['sections'].append({'id':'proj','label':'Proj','icon':'ic_link_tile','pages':[{'id':'pj-x','label':'X','icon':'ic_link_tile'}]});$W_\""
mutant renamed "page:proj/<id> no longer resolves to Lnktree (#2048)" "$J \"$BJ;U['renamed']['sections'].pop('proj');$W_\""
mutant renamed "the old lt-qrcode id no longer resolves to Pers > Connect (#2048)" "$J \"$BJ;U['renamed']['pages'].pop('lnktree/lt-qrcode');$W_\""
mutant tree "VCard Personal leaves Pers > Connect (#2048)" "$J \"$BJ;S['pers']['groups'][-1]['pages'].remove('pers-vcard-personal');$W_\""
mutant parity "the old Lnktree Leaf.y id resolves to Nexus.z (#2048)" "$J \"$BJ;U['renamed']['pages']['lnktree/lt-leafy']='prof/nexus';$W_\""
mutant parity "a former Proj leaf resolves to a page that is gone (#2048)" "$J \"$BJ;U['renamed']['pages']['proj/pj-cg-omniverse']='lnktree/pj-cg-gone';$W_\""
mutant parity "the #2048 baseline fixture is lost" "rm test/fixtures/nav-before-2048.json"
mutant parity "a page is dropped from the #2048 before-list" "$J \"import json;f='test/fixtures/nav-before-2048.json';d=json.load(open(f));d['pages'].pop('proj/pj-home');json.dump(d,open(f,'w'))\""
mutant parity "a former Proj container loses its route (#2048)" "$J \"$BJ;U['renamed']['pages']['proj/pj-cg']='lnktree/pj-gone';$W_\""
mutant parity "Prof > LinkedIn (the old Lnktree Professional) embeds another page (#2048)" "sed -i 's#mySocials/linkedin.html#mySocials/orkut.html#' data/ui/prof/prof-linkedin.json"
mutant tree "the Prof Contact row is dropped (#2035)" "$J \"$BJ;S['prof']['groups'].pop();$W_\""
mutant tree "the Prof Contact row is before NGO (#2035)" "$J \"$BJ;g=S['prof']['groups'];g.insert(1,g.pop());$W_\""
mutant tree "a VCard page draws the other card (#2514)" "sed -i 's#\"personal\"#\"professional\"#' data/ui/pers/pers-vcard-personal.json"
mutant renamed "the QR Codes alias is gone (#2019)" "$J \"$BJ;U['renamed']['pages'].pop('lnktree/qrcode');$W_\""
mutant tree "Prof is one row again (#2022)" "$J \"$BJ;S['prof'].pop('nav_mode');$W_\""
mutant tree "Designers falls back to LLCs (#2505)" "$J \"$BJ;S['prof']['groups'][1]['label']='Companies';$W_\""
mutant tree "the Profiles container is back (#2022)" "$J \"$BJ;S['prof']['pages'].insert(0,{'id':'prof-web','label':'Profiles','icon':'ic_nav_me'});$W_\""
mutant tree "the old prof-web container route stops resolving (#2022)" "$J \"$BJ;U['renamed']['pages'].pop('prof/prof-web');$W_\""
mutant tree "DMs is back in the Pers Profiles row (#2022)" "$J \"$BJ;S['pers']['groups'][0]['pages'].insert(1,'dms-top');$W_\""
mutant tree "the Pers Connect row is dropped (#2022)" "$J \"$BJ;S['pers']['groups'].pop();$W_\""
mutant tree "Prof > More is declared again (#1937)" "$J \"$BJ;S['prof']['pages'].insert(1,{'id':'prof-profiles','label':'More','icon':'ic_nav_me'});$W_\""
mutant parity "a Health plan page's content is changed" "sed -i 's/\"page\": \"circadian\"/\"page\": \"circadian2\"/' data/ui/pers/trackers-top/trk-health/plan/circadian.json"
mutant parity "a Health tracker page file is lost" "rm data/ui/pers/trackers-top/trk-health/trackers/sleep.json; $J \"$BJ;S['pers']['details']=[d for d in S['pers']['details'] if d['id']!='sleep'];$W_\""
mutant parity "a page is dropped from Pers (Astro)" "rm data/ui/pers/astro.json; $J \"$BJ;S['pers']['pages']=[p for p in S['pers']['pages'] if p['id']!='astro'];$W_\""
mutant parity "a tile target inside a page changes" "sed -i 's#\"extapp:cloud-account\"#\"extapp:cloud-mail\"#' data/ui/configs/apps.json"
mutant parity "the Health metric taxonomy loses a metric" "$J \"$BJ;S['pers']['metrics'].pop(0);$W_\""
mutant parity "the Achieves migration is dropped" "$J \"$BJ;S['pers'].pop('migration');$W_\""
mutant parity "the ig0 page (the old Instagram content) is dropped" "rm data/ui/pers/ig0.json; $J \"$BJ;S['pers']['pages']=[p for p in S['pers']['pages'] if p['id']!='ig0'];$W_\""
mutant parity "a moved page is left behind as a copy in the old folder" "mkdir -p data/ui/health && cp data/ui/pers/trackers-top/trk-health/trackers/tracked.json data/ui/health/tracked.json"
mutant parity "a page is silently relabelled" "$J \"$BJ;[d.update(label='Moods') for d in S['pers']['details'] if d['id']=='hr'];$W_\""
mutant parity "the removed Prof > More folder is back (#1937)" "mkdir -p data/ui/prof/prof-profiles && echo '[]' > data/ui/prof/prof-profiles/work.json"
mutant parity "#2538 the scanners row loses BioMed" "$J \"$BJ;S['pers']['groups'][2]['pages'].remove('biomed');$W_\""
mutant parity "#2538 a former Media path no longer forwards" "$J \"$BJ;U['renamed']['pages'].pop('pers/pers-profiles/dms');$W_\""
mutant parity "#2538 the SuperApp Me-Pers target no longer forwards" "$J \"$BJ;U['renamed']['pages'].pop('pers/pers-profiles');$W_\""
# renamed
mutant renamed "an old page has no rename entry" "$J \"$BJ;U['renamed']['pages'].pop('health/home');$W_\""
mutant renamed "a rename names a page that does not exist" "$J \"$BJ;U['renamed']['pages']['health/home']='pers/nope';$W_\""
mutant renamed "the old Instagram tab id no longer resolves" "$J \"$BJ;U['renamed']['pages'].pop('pers/instagram');$W_\""
mutant renamed "the old Instagram tab id no longer resolves" "$J \"$BJ;U['renamed']['pages'].pop('pers/instagram');$W_\""
mutant tree "a Pers Media tab (Orkut) is dropped" "rm data/ui/pers/orkut.json; $J \"$BJ;S['pers']['pages']=[p for p in S['pers']['pages'] if p['id']!='orkut'];$W_\""
mutant parity "the Refs group is dropped" "$J \"$BJ;S['pers']['groups'].pop(5);$W_\""
mutant parity "Articles is dropped from Refs" "$J \"$BJ;S['pers']['groups'][5]['pages'].pop();$W_\""
mutant parity "a moved page (Shelf) is copied back into the old Media folder" "mkdir -p data/ui/pers/pers-profiles && cp data/ui/pers/shelf.json data/ui/pers/pers-profiles/shelf.json"
mutant parity "Articles embeds another page" "sed -i 's#mySocials/articles.html#mySocials/shelf.html#' data/ui/pers/articles.json"
mutant parity "the old Media path of Theater no longer resolves" "$J \"$BJ;U['renamed']['pages'].pop('pers/pers-profiles/theater');$W_\""
mutant renamed "the section alias is gone" "$J \"$BJ;U['renamed']['sections'].pop('health');$W_\""
mutant renamed "a rename sends a page to a section that is not declared" "$J \"$BJ;U['renamed']['sections']['socials']='social';$W_\""
mutant renamed "LegacyRoutes stops applying ui.renamed" "sed -i 's/table.pages\\[key\\]/table.pagesX[key]/' app/src/main/java/com/diegonmarcos/cloudme/LegacyRoutes.kt"
mutant renamed "app/build.gradle stops writing ui.renamed to its asset" "sed -i \"s/'renamed.json'/'renamed-x.json'/\" app/build.gradle"
mutant renamed "MainActivity stops loading the table" "sed -i 's/LegacyRoutes.load(this)/Unit/' app/src/main/java/com/diegonmarcos/cloudme/MainActivity.kt"
mutant renamed "MainActivity stops resolving old ids" "sed -i 's/LegacyRoutes.resolve(sectionId, pageId)/Pair(sectionId, pageId)/' app/src/main/java/com/diegonmarcos/cloudme/MainActivity.kt"
# tree
mutant tree "the bar order is swapped" "$J \"$BJ;b=U['bottom_nav'];b[0],b[1]=b[1],b[0];$W_\""
mutant tree "Projects opens on Unix, not Home (#2048)" "$J \"$BJ;p=S['lnktree']['pages'];p.insert(3,p.pop(1));$W_\""
mutant tree "the app opens on Pers" "$J \"$BJ;U['default_section']='pers';$W_\""
mutant tree "the Lnktree tile is back under Pers" "$J \"$BJ;S['pers']['pages'].append({'id':'lnktree-site','label':'Lnktree','icon':'ic_link_tile'});$W_\""
mutant tree "Prof loses its companies group" "$J \"$BJ;S['prof']['groups']=S['prof']['groups'][:1];$W_\""
mutant tree "the Achieves row is called Personal Archives again" "$J \"$BJ;[g.update(label='Personal Archives') for g in S['pers']['groups'] if g['id']=='achieves'];$W_\""
mutant tree "Health holds Plan before Trackers" "$J \"$BJ;S['pers']['details'].sort(key=lambda d:d['group']!='Plan');$W_\""
mutant parity "Social is dropped from the Pers Profiles row" "$J \"$BJ;S['pers']['pages']=[p for p in S['pers']['pages'] if p['id']!='social'];[g.update(pages=[x for x in g['pages'] if x!='social']) for g in S['pers']['groups']];$W_\""
mutant parity "the bar loses an entry while reordered" "$J \"$BJ;U['bottom_nav'].remove('llc');$W_\""
mutant parity "an extra page sneaks into Profiles" "$J \"$BJ;S['pers']['pages'].insert(1,{'id':'extra','label':'X','icon':'ic_p_identities'});$W_\""
mutant tree "the Lnktree bottom-nav entry is removed from the bar" "$J \"$BJ;U['bottom_nav'].remove('lnktree');$W_\""
mutant tree "the Lnktree section loses a page" "$J \"$BJ;S['lnktree']['pages'].pop();$W_\""
mutant tree "the Lnktree section is removed" "$J \"$BJ;U['bottom_nav'].remove('lnktree');U['sections']=[s for s in U['sections'] if s['id']!='lnktree'];U['default_section']='proj';$W_\""
mutant tree "the app stops opening on Lnktree" "$J \"$BJ;U['default_section']='proj';$W_\""
mutant urls "the Lnktree bottom-nav page loses its default URL" "sed -i 's#https://linktree.diegonmarcos.com/#https://example.com/#' data/ui/lnktree/lt-lnktree-site.json"
mutant parity "a Lnktree bottom-nav page file is emptied (an area tree)" "echo '[]' > data/ui/lnktree/lt-area-cg.json"
mutant tree "the page cache covers only Lnktree" "$J \"$BJ;U['lnktree_cache']['sections']=['lnktree'];$W_\""
# urls
mutant urls "Pers > Personal opens another site" "sed -i 's#https://diegonmarcos.github.io/mySocials/#https://example.com/#' data/ui/pers/personal.json"
mutant urls "a Proj leaf embeds another site" "sed -i 's#https://diegonmarcos.github.io/galaxy/#https://example.com/#' data/ui/lnktree/pj-cg/pj-cg-omniverse.json"
mutant tree "a Proj leaf is dropped (42 Dev)" "rm data/ui/lnktree/pj-lecole42/pj-lecole42-dev.json; $J \"$BJ;[g['pages'].pop() for p in [x for x in S['lnktree']['pages'] if x['id']=='pj-lecole42'] for g in [p]];$W_\""
mutant tree "Lnktree opens on Home, not the site" "$J \"$BJ;p=S['lnktree']['pages'];p.append(p.pop(0));$W_\""
mutant renamed "an old Proj area id has no alias" "$J \"$BJ;U['renamed']['pages'].pop('proj/area-cg');$W_\""
mutant renamed "the old Proj Lnktree id has no alias" "$J \"$BJ;U['renamed']['pages'].pop('proj/lnktree-site');$W_\""
mutant urls "Prof > Nexus.z opens Stark.x" "sed -i 's#diegonmarcos.github.io/nexus/#diegonmarcos.github.io/stark/#' data/ui/prof/nexus.json"
mutant urls "a tile URL becomes a Kotlin literal" "sed -i '0,/^object Sections {/s//object Sections {\n    const val PERSONAL = \"https:\\/\\/diegonmarcos.com\\/\"/' app/src/main/java/com/diegonmarcos/cloudme/Sections.kt"
# profile
mutant profile "the profile section leaves the settings (unreachable)" "$J \"$BJ;U['settings'].remove('profile');$W_\""
mutant profile "the profile page file is emptied" "echo '[]' > data/ui/profile/profile.json"
mutant profile "the profile page is dropped from its section" "$J \"$BJ;S['profile']['pages']=[];$W_\""
# walk
mutant walk "the walk no longer visits Prof" "sed -i 's#section:prof#section:inventory#' test/emulator-me-socials.sh"
mutant walk "the walk takes no Proj screenshot" "sed -i 's/me-proj/me-xxx/g' test/emulator-me-socials.sh"

echo
echo "== RESULT: $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
