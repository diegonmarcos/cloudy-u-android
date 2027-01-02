#!/usr/bin/env python3
"""#2540 field parity of Cloud News: every word, control and page of field-parity-2540.json is still there.
Usage: field-parity-2540.py <app dir>. Exit 1 with one line per missing item. FieldParity2540Test.kt holds the same rule."""
import glob, json, os, re, sys

app = sys.argv[1]
inv = json.load(open(os.path.join(app, "test", "field-parity-2540.json"), encoding="utf-8"))
src = {}
for p in glob.glob(os.path.join(app, "app/src/commonMain/**/*.kt"), recursive=True):
    t = open(p, encoding="utf-8").read()
    src[os.path.basename(p)[:-3]] = re.sub(r"(?m)^\s*(//|\*|/\*).*$", "", t)
every = "\n".join(src.values())
build_text = open(os.path.join(app, "build.json"), encoding="utf-8").read()
ui = {s["id"]: s for s in json.loads(build_text)["ui"]["sections"]}
missing = []
for c in inv["consts"]:
    key = c["object"] + "." + c["name"]
    if key in inv["moved"]:
        if inv["moved"][key]["to"] not in build_text:
            missing.append("moved word " + key)
    elif 'const val %s = "%s"' % (c["name"], c["value"]) not in every:
        missing.append("word " + key)
    elif c["used"] and not re.search(r"\b%s\.%s\b" % (c["object"], c["name"]), every):
        missing.append("unused word " + key)
for tab, t in inv["tabs"].items():
    text = "\n".join(src.get(f, "") for f in inv["files"][tab])
    for lit in t["literals"]:
        if '"%s"' % lit not in text and '"%s"' % lit not in build_text:
            missing.append("%s text %s" % (tab, lit))
    for ctl in t["controls"]:
        if ctl not in text:
            missing.append("%s control %s" % (tab, ctl))
for s in inv["nav"]:
    now = ui.get(s["section"])
    if not now or now["label"] != s["label"]:
        missing.append("page " + s["section"])
    elif any(p not in [q["id"] for q in now["pages"]] for p in s["pages"]):
        missing.append("configs page of " + s["section"])
for m in missing:
    print("MISSING " + m)
sys.exit(1 if missing else 0)
