#!/usr/bin/env bash
# #2369 Cloud > Apps: the Browser tile MOVED from Data to Primary, first. Field parity: every other tile and group keeps its content and
# order, the moved tile keeps every field (the star / Quickmarks state follows its id). Mutants prove each rule goes red.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP/build.json" <<'PY'
import copy, hashlib, json, sys
bj = json.load(open(sys.argv[1], encoding="utf-8"))
def groups(d): return next(s for s in d["ui"]["sections"] if s["id"] == "cloud")["tile_groups"]
# sha256 of every Cloud > Apps group's (title, tiles minus the moved one). #2495 re-pinned for one change: the Watch tile draws ic_wristwatch (was ic_watchtower); and the three agent tiles of Setup C3 (and the rule before them) left with their apps
# Re-pinned for: Cloud - AGI a plain tile with a target (was a popup folder), the Cloud Inbox tile (#2498), Zirkusverse for Circusverse (#2500).
# #2503 re-pinned for one change: the AGI tile ai-chat (a bare Telegram link) left (test-agi-tiles.sh)
# #2502 re-pinned for one change: the AGI tile kg-store left with its app (the digest is the previous rows less that one tile)
# Re-pinned for one change (owner order): the Social tile opens extapp:cloud-socials, was the mySocials web URL (the digest with that URL put back is the previous pin)
OTHERS = "da37e8431fdce6548dc6ccf9bb3f3ce5481acfdd1b3faaf489851bf8092d319c"
MOVED = "e19d3b820a113ab74e0dc8fd6bf7e820e48f5c60260634d9e70d65456f021dcc"
def digest(x): return hashlib.sha256(json.dumps(x, sort_keys=True, ensure_ascii=False).encode()).hexdigest()
def check(d):
    by = {g["title"]: g["tiles"] for g in groups(d)}
    f = []
    first = by["Primary"][0]
    if first.get("id") != "browser": f.append("Primary does not start with Browser")
    if digest(first) != MOVED: f.append("the Browser tile lost or changed a field")
    if any(t.get("id") == "browser" for t in by["Data"]): f.append("Browser is still in Data")
    rest = [[g["title"], [t for t in g["tiles"] if t.get("id") != "browser"]] for g in groups(d)]
    if digest([[t, [[x.get("id"), x.get("label"), x.get("icon"), x.get("target")] for x in tiles]] for t, tiles in rest]) != OTHERS: f.append("another tile or group changed")
    return f
fails = check(bj)
for m in fails: print("  FAIL:", m)
def mut(name, fn):
    global fails
    d = copy.deepcopy(bj); fn({g["title"]: g["tiles"] for g in groups(d)})
    red = bool(check(d))
    print("  %s: mutant %s" % ("PASS" if red else "FAIL", name))
    if not red: fails.append(name)
mut("Browser back in Data", lambda g: g["Data"].insert(1, g["Primary"].pop(0)))
mut("Browser not first", lambda g: g["Primary"].insert(1, g["Primary"].pop(0)))
mut("another tile dropped", lambda g: g["Data"].pop(0))
mut("Social back on the mySocials web URL", lambda g: next(t for t in g["Services \u00b7 Leisure"] if t.get("id") == "social").update(target="https://diegonmarcos.github.io/mySocials/"))
mut("the moved tile loses its target", lambda g: g["Primary"][0].pop("target"))
print("== RESULT: %d failed ==" % len(fails))
sys.exit(1 if fails else 0)
PY
