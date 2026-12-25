#!/bin/sh
# #2339 NEVER SIMPLIFY: every screen, native module and product of the React Native app has a place in shell/parity.json, and every
# shell entry's code is there. Also proves it can fail: a dropped screen and a missing duty are both red.
set -eu
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP" <<'PY'
import copy, json, os, re, sys
app = sys.argv[1]
parity = json.load(open(f"{app}/shell/parity.json"))
screens = set(re.findall(r"^export const [A-Z0-9_]+ = '([^']+)'", open(f"{app}/app/constants/screens.ts").read(), re.M))
native = set(os.listdir(f"{app}/android/app/src/main/java/com/mattermost/rnbeta"))
products = set(os.listdir(f"{app}/app/products"))

def problems(p):
    out = []
    for key, want in (("screens", screens), ("native", native), ("products", products)):
        out += [f"{key}: {n} has no place" for n in sorted(want - set(p[key]))]
        out += [f"{key}: {n} is not in the React Native app" for n in sorted(set(p[key]) - want)]
    for key in ("screens", "native", "products", "duties"):
        for name, e in p[key].items():
            if e["where"] == "shell":
                if e["contains"] not in open(f"{app}/{e['file']}").read():
                    out.append(f"{key}: {name}: {e['file']} has no '{e['contains']}'")
            elif e["where"] not in ("web", "gap") or not (e.get("at") or e.get("why")):
                out.append(f"{key}: {name} says neither where nor why")
    return out

assert len(screens) > 90, f"only {len(screens)} screens read"
bad = problems(parity)
assert not bad, "\n".join(bad)
dropped = copy.deepcopy(parity); del dropped["screens"]["Channel"]
assert problems(dropped), "mutant: a dropped screen passed"
broken = copy.deepcopy(parity); broken["duties"]["biometric lock"]["contains"] = "no such code"
assert problems(broken), "mutant: a missing shell duty passed"
gaps = [n for k in ("screens", "native", "products", "duties") for n, e in parity[k].items() if e["where"] == "gap"]
print(f"PASS parity: {len(screens)} screens, {len(native)} native modules, {len(products)} products; {len(gaps)} declared gaps: {', '.join(gaps)}")
PY
