#!/usr/bin/env python3
"""#2503 SuperIntel's Tools section, generated from Cloud Tools' own declaration (ac_cloud-tools-small-llms/build.json::ui).

One page per Cloud Tools bar entry but the AI chat (SI is one already), in bar order, with Cloud Tools' labels, icons and
sub-pages. Models, MLs and Apps are the shared pages (:tools-pages) drawn inside SuperIntel; an entry this app cannot draw
(Store and Sensors act on Cloud Tools' runtime and sensors) is a declared deep link into Cloud Tools, its sub-pages its
`links`. The section is written into build.json::ui.sections; never edit it by hand.

  derive-tools-pages.py            rewrite the section in build.json
  derive-tools-pages.py --check    exit 1 when build.json differs from what this generates
"""
import json
import os
import sys

APP = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOOLS = os.path.join(APP, "..", "ac_cloud-tools-small-llms", "build.json")
SECTION = "cloudtools"   # not "tools": #1854 renamed that section to Models and its id stays retired
DRAWN = ("models", "mls", "apps")   # the sections :tools-pages draws
ELSEWHERE = ("ai",)                 # SuperIntel's own chat


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def section(tools):
    ui = tools["ui"]
    by_id = {s["id"]: s for s in ui["sections"]}
    base = ui["link_base"]

    def node(n, ident):
        return {"id": ident, "label": n["label"], "icon": n["icon"]}

    pages = []
    for sid in ui["bottom_nav"]:
        if sid in ELSEWHERE:
            continue
        s = by_id[sid]
        page = node(s, "tool_" + sid)
        page["link"] = base + sid
        if sid in DRAWN:
            page["kind"] = sid
            page["pages"] = [dict(node(p, p["id"]), pages=[]) for p in s["pages"]]
        else:
            page["kind"] = "link"
            page["pages"] = []
            page["links"] = [dict(node(p, "tool_" + sid + "_" + p["id"]), link=base + p["id"]) for p in s["pages"]]
        pages.append(page)
    return {
        "id": SECTION, "label": "Tools", "icon": "build",
        "_doc": "GENERATED from ac_cloud-tools-small-llms/build.json::ui by tools/derive-tools-pages.py; do not edit by hand.",
        "link_app": tools["android"]["application_id"],
        "ml_pages": {k: v for k, v in ui["ml_pages"].items() if not k.startswith("_")},
        "pages": pages,
    }


def spans(text):
    """(start, end, object) of every element of ui.sections."""
    dec = json.JSONDecoder()
    ui = text.index('\n  "ui": {')
    i = text.index('"sections": [', ui) + len('"sections": [')
    out = []
    while True:
        while text[i] in " \t\r\n,":
            i += 1
        if text[i] == "]":
            return out
        obj, end = dec.raw_decode(text, i)
        out.append((i, end, obj))
        i = end


def render(text, want):
    body = json.dumps(want, indent=2, ensure_ascii=False).replace("\n", "\n      ")
    found = spans(text)
    for start, end, obj in found:
        if obj["id"] == SECTION:
            return text[:start] + body + text[end:]
    start = next(s for s, _, o in found if o["id"] == "configs")
    return text[:start] + body + ",\n      " + text[start:]


def main(argv):
    path = os.path.join(APP, "build.json")
    text = read(path)
    want = section(json.loads(read(TOOLS)))
    if "--check" in argv:
        if [o for _, _, o in spans(text) if o["id"] == SECTION] != [want]:
            print("FAIL build.json::ui tools section differs from ac_cloud-tools-small-llms/build.json::ui: run tools/derive-tools-pages.py")
            return 1
        return 0
    with open(path, "w", encoding="utf-8") as f:
        f.write(render(text, want))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
