#!/usr/bin/env bash
# #2502 field parity of Cloud KG Store's retirement into Cloud Search: every page (section, row, label, icon), dataset page with its
# fields, assistant suggestion, MCP, headless-browser field, Me repository field, string, function, type, literal and permission KG
# Store held (app/src/test/resources/kg-store-2502.json) is still held here, or is named in that file's `replaced` with what stands
# for it. A dropped one of each kind is planted and must go red. python3 only, no network, no build.
set -uo pipefail
APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
python3 - "$APP" <<'PY'
import copy, glob, json, os, re, sys

app = sys.argv[1]
def load(rel): return json.load(open(os.path.join(app, rel), encoding="utf-8"))
def text(rel): return open(os.path.join(app, rel), encoding="utf-8").read()
def code(p): return "\n".join(l for l in open(p, encoding="utf-8").read().split("\n") if not re.match(r"\s*(\*|//|/\*|import |package )", l))

was = load("app/src/test/resources/kg-store-2502.json")
now = {
    "bj": load("build.json"),
    "kg": load("../data/fleet/app/com.diegonmarcos.cloudsearch/kg.json"),
    "hosted": load("data/selfhosted.json")["services"],
    "strings": set(re.findall(r'<string name="(\w+)"', text("app/src/main/res/values/strings.xml"))),
    "manifest": text("app/src/main/AndroidManifest.xml"),
    "src": "\n".join(code(p) for r in ("main/java", "commonMain/kotlin", "assistant/kotlin", "androidMain/kotlin", "wasmJsMain/kotlin")
                     for p in sorted(glob.glob(os.path.join(app, "app/src", r, "**", "*.kt"), recursive=True))),
}

def lost(n):
    bad, bj, kg, src = [], n["bj"], n["kg"], n["src"]
    nav = {}
    for s in bj["ui"]["sections"]:
        for q in s.get("pages") or []:
            g = next((g["label"] for g in s.get("groups") or [] if q["id"] in g["pages"]), "")
            nav[(s["id"], q["id"])] = (g, q.get("label"), q.get("icon"))
    for e in was["nav"]:
        if e["section"] in ("scrapped", "home", "settings"):
            continue   # Web KG Store, the Home grid and the Configs screen (checked through headless and literals)
        if nav.get((e["section"], e["id"])) != (e["group"], e["label"], e["icon"]):
            bad.append("page %s > %s > %s is not declared as before" % (e["section"], e["group"], e["label"]))
    for pid, fields in was["pages"].items():
        for k, v in fields.items():
            if (kg["pages"].get(pid) or {}).get(k) != v:
                bad.append("kg page %s lost its %s" % (pid, k))
    for k, v in was["ask"].items():
        if kg["ask"].get(k) != v:
            bad.append("the assistant's %s differ" % k)
    if not kg["ask"].get("system"):
        bad.append("the assistant has no system prompt")
    for k, v in was["me"].items():
        if (bj["ui"].get("me") or {}).get(k) != v:
            bad.append("ui.me lost its %s" % k)
    rows = {r["title"]: r for r in bj["sample_pages"]["pages"]["cloudflare"]["rows"]}
    hosted = {h["title"]: h for h in n["hosted"]}
    for h in was["headless"]:
        have = hosted.get(h["title"])
        if have is not None:
            for k, v in [("tagline", h["tagline"]), ("note", h.get("note", ""))] + list(h["stack"].items()):
                if have.get(k, "") != v:
                    bad.append("headless %s lost its %s" % (h["title"], k))
            continue
        row = rows.get(h["title"])
        if row is None:
            bad.append("headless %s is on no page" % h["title"])
            continue
        for v in [h["tagline"], h.get("note", ""), h["link"]["label"], h["link"]["detail"]] + list(h["stack"].values()):
            if v not in row["meta"]:
                bad.append("headless %s lost %r" % (h["title"], v[:40]))
        if row["url"] != h["link"]["url"]:
            bad.append("headless %s lost its link" % h["title"])
    literals = {m for l in src.split("\n") for m in re.findall(r'"((?:[^"\\]|\\.)*)"', l)}
    names = set(re.findall(r"\bfun (?:<[\w, ]+> )?(?:[\w.]+\.)?(\w+)\(", src))
    types = set(re.findall(r"\b(?:class|object|interface) ([A-Z]\w+)", src))
    for kind, have in (("strings", n["strings"]), ("functions", names), ("types", types), ("literals", literals)):
        for x in was[kind]:
            y = was["renamed_strings"].get(x, x) if kind in ("strings", "literals") else x
            if y not in have and x not in was["replaced"].get(kind, {}):
                bad.append("%s %r is gone" % (kind[:-1], x))
    for p in was["permissions"]:
        if p not in n["manifest"]:
            bad.append("permission %s is not requested" % p)
    return bad

bad = lost(now)
def plant(name, f):
    n = copy.deepcopy(now)
    f(n)
    if not lost(n):
        bad.append("MUT %s passed" % name)
def section(n, i): return next(s for s in n["bj"]["ui"]["sections"] if s["id"] == i)
plant("a dropped page", lambda n: section(n, "api")["pages"].pop())
plant("a dropped dataset field", lambda n: n["kg"]["pages"]["repo_semantic"].pop("rerank"))
plant("a dropped suggestion", lambda n: n["kg"]["ask"]["suggestions"].pop())
plant("a dropped headless row", lambda n: n["bj"]["sample_pages"]["pages"]["cloudflare"]["rows"].pop(0))
plant("a dropped headless field", lambda n: n["hosted"][0].update(stealth=""))
plant("a dropped string", lambda n: n["strings"].discard("console_path"))
plant("a dropped literal", lambda n: n.update(src=n["src"].replace('"console_body"', '"x"')))
plant("a dropped permission", lambda n: n.update(manifest=n["manifest"].replace("QUERY_ALL_PACKAGES", "X")))
for b in bad:
    print("  FAIL  " + b)
print("test-search-kg-parity: %d failure(s)" % len(bad))
sys.exit(1 if bad else 0)
PY
