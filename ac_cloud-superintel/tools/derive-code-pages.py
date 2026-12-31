#!/usr/bin/env python3
"""#2503 SuperIntel's Code section, generated from Cloud Code's own nav declaration (ac_cloud-code/build.json::ui).

One page per Cloud Code top-nav entry (its bottom pages in bar order, then its parent pages), each a declared deep link
into that page of Cloud Code; an entry's sub-pages are its `links`. Cloud Code is a Cordova page, so SuperIntel links to
it instead of drawing it. The section is written into build.json::ui.sections; never edit it by hand.

  derive-code-pages.py            rewrite the section in build.json
  derive-code-pages.py --check    exit 1 when build.json differs from what this generates
"""
import json
import os
import sys

APP = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SECTION = "code"
# Cloud Code draws its icon font; SuperIntel draws libs:ui-icons. An entry with an icon not listed here keeps its own name.
ICONS = {
    "brain": "psychology", "play_circle_outline": "play_circle", "notes": "description", "chat_bubble": "chat",
    "extension": "apps", "square-terminal": "terminal", "check_circle_outline": "checklist", "priority_high": "report", "zap": "bolt",
}


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def section(code):
    ui = code["ui"]
    by_id = {s["id"]: s for s in ui["sections"]}
    order = list(ui["bottom_nav"]) + list(ui.get("parent_pages", []))

    def entry(node, path):
        out = {"id": "code_" + path.replace("/", "_"), "label": node["label"], "icon": ICONS.get(node["icon"], node["icon"]),
               "link": "acode://page/" + path.split("/")[-1], "pages": []}
        return out

    pages = []
    for sid in order:
        node = by_id[sid]
        page = entry(node, sid)
        page["links"] = [{k: v for k, v in entry(p, sid + "/" + p["id"]).items() if k != "pages"} for p in node.get("pages", [])]
        pages.append(page)
    return {
        "id": SECTION, "label": "Code", "icon": "code",
        "_doc": "GENERATED from ac_cloud-code/build.json::ui by tools/derive-code-pages.py; do not edit by hand.",
        "link_app": code["android"]["application_id"],
        "pages": pages,
    }


def spans(text):
    """(start, end, object) of every element of ui.sections, and the offset of the array's closing bracket."""
    dec = json.JSONDecoder()
    ui = text.index('\n  "ui": {')
    i = text.index('"sections": [', ui) + len('"sections": [')
    out = []
    while True:
        while text[i] in " \t\r\n,":
            i += 1
        if text[i] == "]":
            return out, i
        obj, end = dec.raw_decode(text, i)
        out.append((i, end, obj))
        i = end


def render(text, want):
    body = json.dumps(want, indent=2, ensure_ascii=False).replace("\n", "\n      ")
    found, _ = spans(text)
    for start, end, obj in found:
        if obj["id"] == SECTION:
            return text[:start] + body + text[end:]
    start = next(s for s, _, o in found if o["id"] == "configs")
    return text[:start] + body + ",\n      " + text[start:]


def main(argv):
    path = os.path.join(APP, "build.json")
    text = read(path)
    want = section(json.loads(read(os.path.join(APP, "..", "ac_cloud-code", "build.json"))))
    if "--check" in argv:
        have = [o for _, _, o in spans(text)[0] if o["id"] == SECTION]
        if have != [want]:
            print("FAIL build.json::ui code section differs from ac_cloud-code/build.json::ui: run tools/derive-code-pages.py")
            return 1
        return 0
    with open(path, "w", encoding="utf-8") as f:
        f.write(render(text, want))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
