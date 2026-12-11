#!/usr/bin/env python3
"""#1477 the Notify boards' declarations as served shared datasets (runtime-data guard D3: an APK is an engine, not a data store).

build.json::ui.notify_background (#2088, Notify > Cards > Background) and build.json::ui.me_board (#2090, Notify > Boards > Me) used
to be baked by app/build.gradle into BuildConfig base64 fields. build.json stays the one place they are edited; this writes, per block,
  data/fleet/<dataset>.json                                          the shared tier-3 dataset Cloud Store serves (FleetData)
  aa_cloud-superapp/app/src/main/assets/seed/<dataset>.json          its byte-identical cold-start seed (first run, not served yet)
No field is dropped: notify-background carries the declared cards verbatim under "cards", me-board carries source and tables verbatim.

  gen-ui-datasets.py gen   [ROOT]   write the four files
  gen-ui-datasets.py check [ROOT]   exit 1, naming the file, when any is not what build.json says
"""
import json, os, sys

BJ = "aa_cloud-superapp/build.json"
SEED = "aa_cloud-superapp/app/src/main/assets/seed/%s.json"
SETS = {
    "notify-background": ("notify_background", "#2088 the declared background cards of Notify > Cards > Background (one card per app, in order), generated from build.json::ui.notify_background by aa_cloud-superapp/data/gen-ui-datasets.py (never edit by hand). NotifyBackground.declared reads it: served by Cloud Store, the seed until then."),
    "me-board": ("me_board", "#2090 the declared tables of Notify > Boards > Me and the Cloud Me door that feeds them, generated from build.json::ui.me_board by aa_cloud-superapp/data/gen-ui-datasets.py (never edit by hand). MeBoard.declared reads it: served by Cloud Store, the seed until then."),
}


def render(root):
    ui = json.load(open(os.path.join(root, BJ), encoding="utf-8"))["ui"]
    out = {}
    for ds, (key, doc) in SETS.items():
        v = ui.get(key)
        if v is None:
            sys.exit("%s::ui.%s is not declared" % (BJ, key))
        body = {"cards": v} if isinstance(v, list) else v
        out[ds] = json.dumps({"schemaVersion": 1, "_doc": doc, **body}, indent=1, ensure_ascii=False) + "\n"
    return out


def main(argv):
    if len(argv) < 2 or argv[1] not in ("gen", "check"):
        sys.exit("usage: gen-ui-datasets.py gen|check [ROOT]")
    root = os.path.abspath(argv[2] if len(argv) > 2 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "../.."))
    bad = []
    for ds, want in render(root).items():
        for rel in ("data/fleet/%s.json" % ds, SEED % ds):
            p = os.path.join(root, rel)
            if argv[1] == "gen":
                os.makedirs(os.path.dirname(p), exist_ok=True)
                open(p, "w", encoding="utf-8").write(want)
                print("wrote " + rel)
            elif not os.path.isfile(p) or open(p, encoding="utf-8").read() != want:
                bad.append(rel)
    for rel in bad:
        print("  %s is not what build.json declares: run aa_cloud-superapp/data/gen-ui-datasets.py gen" % rel, file=sys.stderr)
    if argv[1] == "check" and not bad:
        print("ui datasets: notify-background and me-board, datasets and seeds match build.json")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
