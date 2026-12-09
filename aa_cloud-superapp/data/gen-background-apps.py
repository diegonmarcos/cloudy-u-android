#!/usr/bin/env python3
"""#2055/#1477 the Background page's declarations (Notify > Cards > Background), as a served shared dataset.

Every app that keeps a card in the shade on purpose declares it in its own build.json::background_cards (package, label, and
per card its id, label, channel, what it does and its controls). This gathers them from the monorepo, in directory order, into
  data/fleet/background-apps.json                                    the shared tier-3 dataset Cloud Store serves (FleetData)
  aa_cloud-superapp/app/src/main/assets/seed/background-apps.json    its byte-identical cold-start seed (first run, not served yet)
It replaces the BACKGROUND_APPS_B64 BuildConfig field app/build.gradle used to bake (runtime-data guard D3: an APK is an engine).
A declaration without a package, or a card without a channel, fails: a row the page could not match to a live card would read as
idle forever.

  gen-background-apps.py gen   [ROOT]   write both files
  gen-background-apps.py check [ROOT]   exit 1, naming the file, when either is not what the build.json files say
"""
import json, os, sys

DATASET = "data/fleet/background-apps.json"
SEED = "aa_cloud-superapp/app/src/main/assets/seed/background-apps.json"
DOC = ("#2055 the apps that keep a card in the shade on purpose and what each card is, gathered from every app's "
       "build.json::background_cards by aa_cloud-superapp/data/gen-background-apps.py (never edit by hand). The SuperApp's "
       "Notify > Cards > Background page reads it (BackgroundSection.declared): served by Cloud Store, the seed until then.")


def render(root):
    apps = []
    for name in sorted(os.listdir(root)):
        bj = os.path.join(root, name, "build.json")
        if not os.path.isfile(bj):
            continue
        d = json.load(open(bj, encoding="utf-8"))
        bc = d.get("background_cards") if isinstance(d, dict) else None
        if bc is None:
            continue
        if not isinstance(bc.get("package"), str) or not bc["package"]:
            sys.exit("#2055 %s/build.json::background_cards.package is not declared" % name)
        cards = []
        for c in bc.get("cards") or []:
            if not isinstance(c.get("channel"), str) or not c["channel"]:
                sys.exit("#2055 %s/build.json::background_cards.cards[%s] has no channel" % (name, c.get("id")))
            cards.append({"id": c.get("id"), "label": c.get("label") or c.get("id"), "channel": c["channel"],
                          "what": c.get("what") or "", "controls": c.get("controls") or []})
        apps.append({"dir": name, "package": bc["package"], "label": d.get("display_name") or name, "cards": cards})
    return json.dumps({"schemaVersion": 1, "_doc": DOC, "apps": apps}, indent=1, ensure_ascii=False) + "\n"


def main(argv):
    if len(argv) < 2 or argv[1] not in ("gen", "check"):
        sys.exit("usage: gen-background-apps.py gen|check [ROOT]")
    root = os.path.abspath(argv[2] if len(argv) > 2 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "../.."))
    want = render(root)
    bad = []
    for rel in (DATASET, SEED):
        p = os.path.join(root, rel)
        if argv[1] == "gen":
            os.makedirs(os.path.dirname(p), exist_ok=True)
            open(p, "w", encoding="utf-8").write(want)
            print("wrote " + rel)
        elif not os.path.isfile(p) or open(p, encoding="utf-8").read() != want:
            bad.append(rel)
    for rel in bad:
        print("  %s is not what the build.json files declare: run aa_cloud-superapp/data/gen-background-apps.py gen" % rel, file=sys.stderr)
    if argv[1] == "check" and not bad:
        print("background apps: %d declaring app(s), dataset and seed match" % json.loads(want)["apps"].__len__())
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
