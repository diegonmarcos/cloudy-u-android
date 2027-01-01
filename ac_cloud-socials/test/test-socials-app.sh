#!/usr/bin/env bash
# #2527 static checks of the declaration (build.json::ui and assets/socials/socials.json), each proven by a mutant that turns it red.
set -eu
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP" <<'PY'
import copy, json, sys
app = sys.argv[1]
ui = json.load(open(app + "/build.json"))["ui"]
data = json.load(open(app + "/app/src/main/assets/socials/socials.json"))
shell = open(app + "/app/src/commonMain/kotlin/com/diegonmarcos/cloudsocials/ui/Pages.kt").read()

SEEDS = {"instagram": 3, "facebook": 1, "pinterest": 1, "youtube": 1, "tidal": 1, "vinyl": 1, "shelf": 1, "linkedin": 1,
         "bar-cellar": 1, "menu": 1, "theater": 1, "mysocials": 1, "orkut": 1, "icq": 1}

def apps(d):
    return [a for c in d["categories"] for a in c["apps"]]

def problems(ui, data, shell):
    out = []
    found = {a["id"]: a for a in apps(data)}
    out += ["seed %s" % k for k, n in SEEDS.items() if len(found.get(k, {}).get("accounts", [])) != n]
    bar = ui["bottom_nav"]
    if bar[len(bar) // 2] != "feed" or [s["id"] for s in ui["sections"] if s.get("center_emphasis")] != ["feed"]:
        out.append("Feed is not the raised centre")
    if [c["id"] for c in data["categories"]] != [b for b in bar if b != "feed"]:
        out.append("categories differ from the bar")
    others = [c for c in data["categories"] if c["id"] == "others"]
    if not others or others[0]["apps"][0]["id"] != "mysocials":
        out.append("mySocials is not first in Others")
    stores = ["%s-%s" % (a["id"], x["id"]) for a in apps(data) for x in a["accounts"]]
    if len(stores) != len(set(stores)):
        out.append("two accounts share a sign-in store")
    if data["stats_fields"] != ["followers", "following", "posts"]:
        out.append("mySocials field set")
    if "storeName(app.id, account.id)" not in shell:
        out.append("pages do not open in the account's own store")
    return out

def mutate(fn):
    u, d = copy.deepcopy(ui), copy.deepcopy(data)
    s = fn(u, d) or shell
    return problems(u, d, s)

bad = problems(ui, data, shell)
if bad:
    sys.exit("FAIL: " + "; ".join(bad))
mutants = {
    "an Instagram account dropped": lambda u, d: apps(d)[0]["accounts"].pop() and None,
    "Feed off centre": lambda u, d: u["bottom_nav"].reverse() or u["bottom_nav"].pop(0) and None,
    "a category renamed": lambda u, d: d["categories"][0].update(id="x"),
    "mySocials moved": lambda u, d: d["categories"][-1]["apps"].reverse(),
    "a duplicated account id": lambda u, d: apps(d)[0]["accounts"][1].update(id=apps(d)[0]["accounts"][0]["id"]),
    "a field dropped": lambda u, d: d["stats_fields"].pop() and None,
    "one store for all": lambda u, d: shell.replace("storeName(app.id, account.id)", "\"one\""),
}
hollow = [n for n, fn in mutants.items() if not mutate(fn)]
if hollow:
    sys.exit("FAIL: mutants passed: " + ", ".join(hollow))
print("PASS: %d apps, %d mutants red" % (len(apps(data)), len(mutants)))
PY
