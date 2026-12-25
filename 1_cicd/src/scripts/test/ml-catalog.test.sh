#!/usr/bin/env bash
# #2336 the ML catalogue: the committed file is current, carries every row the pre-catalogue pages showed, and the generator
# merges tiers, categories and ids as declared. Every check is also run against a planted break (mutant), which must fail.
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/../../../.." && pwd)"
[ -d "$ROOT/data/fleet" ] || ROOT="$(git -C "$(dirname "$0")" rev-parse --show-toplevel)"
ROOT="$ROOT" python3 - <<'PY'
import copy, importlib.util, json, os, sys

root = os.environ["ROOT"]
spec = importlib.util.spec_from_file_location("mlc", os.path.join(root, "1_cicd/src/scripts/cloud-android-ml-catalog.py"))
mlc = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mlc)

doc = mlc.load(root, mlc.OUT)
parity = mlc.load(root, "ac_cloud-superintel/test/fixtures/ml-catalog-parity.json")
failed = []


def check(name, ok):
    print(("PASS " if ok else "FAIL ") + name)
    if not ok:
        failed.append(name)


def missing(d):
    ids = {r["id"] for r in d["rows"]}
    return sorted({i for k, v in parity.items() if not k.startswith("_") for i in v} - ids)


models = [{"id": r["id"], "label": r["label"], "tier": r["tier"], "task": r["task"], "runtime": r["runtime"], "bytes": r["size_bytes"],
           "licence": r["licence"], "device": r["where"] == "both"} for r in doc["rows"] if r["kind"] == "gateway-expert"]
check("the committed catalogue is what its sources merge to", mlc.render(mlc.build(root, models)) == open(os.path.join(root, mlc.OUT), encoding="utf-8").read())
check("every row of the six former pages is in the catalogue", missing(doc) == [])
mutant = copy.deepcopy(doc)
mutant["rows"] = [r for r in mutant["rows"] if r["id"] != "lib-ml-t-text-cld3"]
check("mutant: a dropped row is seen", missing(mutant) == ["lib-ml-t-text-cld3"])
kinds = {}
for r in doc["rows"]:
    kinds[(r["kind"], r["tier"])] = kinds.get((r["kind"], r["tier"]), 0) + 1
check("kinds and tiers", kinds == {("gateway-expert", "tiny"): 5, ("gateway-expert", "lite"): 3, ("local-lib", "lite"): 2,
                                   ("build-time", "lite"): 6, ("reference", "lite"): 13, ("reference", "tiny"): 9})
check("every row has a declared category and a task or is build-time",
      all(r["category"] in doc["categories"] and (r["task"] or r["kind"] == "build-time") for r in doc["rows"]))
by_id = {r["id"]: r for r in doc["rows"]}
check("a local lib names the apps of its own category only", "cloud-drive" not in by_id["lib-ml-l-sound-yamnet"]["apps"] and "cloud-camera" in by_id["lib-ml-l-sound-yamnet"]["apps"])
check("both endpoints are in the header", [e["id"] for e in doc["endpoints"]] == ["c3-ml-routing-api", "embeddings-api"])


def refused(fn):
    try:
        fn()
    except mlc.Refused:
        return True
    return False


check("mutant: a duplicate id is refused", refused(lambda: mlc.build(root, models + models[:1])))
check("mutant: a bad tier is refused", refused(lambda: mlc.build(root, models + [dict(models[0], id="x", tier="huge")])))
check("mutant: a task with no category is refused", refused(lambda: mlc.build(root, models + [dict(models[0], id="y", task="audio/x")])))
sys.exit(1 if failed else 0)
PY
