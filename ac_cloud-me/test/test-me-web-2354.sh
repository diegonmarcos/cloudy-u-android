#!/usr/bin/env bash
# #2354 Cloud Me's web page is generated from the APK's sources. F1 field parity with the hand-made page it replaces (that page showed the
# sections of ui.bottom_nav and their pages): the generated navigation names every one of them, with its label. F2 MeColors = colors.xml.
set -euo pipefail
cd "$(dirname "$0")/.."
python3 - <<'PY'
import importlib.util, json, re, sys
sys.dont_write_bytecode = True
sys.path.insert(0, "../1_cicd/src/scripts")
spec = importlib.util.spec_from_file_location("wr", "../1_cicd/src/scripts/cloud-android-web-root.py")
wr = importlib.util.module_from_spec(spec); spec.loader.exec_module(wr)
ui = json.load(open("build.json", encoding="utf-8"))["ui"]

def missing(sections):
    drawn = {sid: (label, dict(leaves)) for sid, label, leaves in sections}
    out = []
    for s in ui["sections"]:
        if s["id"] not in ui["bottom_nav"]:
            continue
        label, pages = drawn.get(s["id"], (None, {}))
        if label != (s.get("label") or s["id"]):
            out.append(s["id"])
        for p in s.get("pages") or []:
            leaf = p
            while leaf.get("pages"):
                leaf = leaf["pages"][0]
            if not leaf.get("action") and leaf["id"] not in pages:
                out.append(s["id"] + "/" + leaf["id"])
    return out

sections = wr.screen_sections(ui)
assert not missing(sections), "F1 not on the web navigation: %s" % missing(sections)
assert missing(sections[1:]), "F1 mutant: a dropped section was not noticed"
xml = dict(re.findall(r'<color name="me_(\w+)">#FF([0-9A-Fa-f]{6})</color>', open("app/src/main/res/values/colors.xml").read()))
kt = dict(re.findall(r"val (\w+) = Color\(0xFF([0-9A-Fa-f]{6})\)", open("app/src/commonMain/kotlin/com/diegonmarcos/cloudme/MeColors.kt").read()))
want = {re.sub(r"_(\w)", lambda m: m.group(1).upper(), k): v.upper() for k, v in xml.items()}
assert {k: v.upper() for k, v in kt.items()} == want, "F2 MeColors differs from colors.xml: %s / %s" % (kt, want)
print("test-me-web-2354: ok")
PY
