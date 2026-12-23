#!/usr/bin/env python3
"""Walk helper: labels from the declared ac_cloud-me/build.json, positions from a uiautomator dump. No walk hand-lists either.
  groups SECTION                 one line per nav group, TAB separated: group label, then its page labels in order
  pages SECTION PAGE_ID          the labels of PAGE_ID's sub-pages (PAGE_ID found at any depth), TAB separated
  label SECTION PAGE_ID          the label of PAGE_ID
  band XML TEXT [MIN_Y]          "y1 y2 overflow" of the topmost node reading TEXT below MIN_Y; overflow=1 when its row reaches the right edge (it scrolls)
  row Y1 Y2 XML...               the labels of the row centred in [Y1,Y2], left to right, merged over the scrolled dumps, TAB separated
  titled XML TAIL                exit 0 when a node ends with "/ TAIL" (the top bar's breadcrumb)
  centre XML TEXT                "x y" of the topmost node reading TEXT
  webview XML                    "y1 y2" of the page WebView
"""
import json, os, re, sys
import xml.etree.ElementTree as ET

APP = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")

def load(*path):
    return json.load(open(os.path.join(APP, *path), encoding="utf-8"))

def section(sid):
    """The declared section; an area page declares no label, the build names it from the registry outline (app/build.gradle areaLabels), so does this."""
    ui = load("build.json")["ui"]
    s = next(s for s in ui["sections"] if s["id"] == sid)
    areas = {p: a["code"] for a in ui.get("repo_tree", {}).get("areas", []) for p in (a["page"], "lt-" + a["page"])}
    if any(p["id"] in areas for p in s["pages"]):
        names = {str(a["code"]): a.get("label") or a["name"] for a in load("data", "repos", "repos.outline.json")["areas"]}
        for p in s["pages"]:
            if p["id"] in areas:
                p["label"] = names[str(areas[p["id"]])]
    return s

def find(pages, pid):
    for p in pages:
        if p.get("id") == pid:
            return p
        hit = find(p.get("pages", []), pid)
        if hit:
            return hit
    return None

def nodes(path):
    try:
        root = ET.parse(path).getroot()
    except Exception:
        return []
    out = []
    for n in root.iter("node"):
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            if x2 > x1 and y2 > y1:
                out.append((x1, y1, x2, y2, (n.get("text") or n.get("content-desc") or "").strip(), n.get("class") or ""))
    return out

def main(cmd, a):
    if cmd in ("groups", "pages", "label"):
        s = section(a[0])
        if cmd == "groups":
            for g in s["groups"]:
                print("\t".join([g["label"]] + [p["label"] for p in (find(s["pages"], i) for i in g["pages"]) if p and p.get("label")]))
            return 0
        p = find(s["pages"], a[1])
        print(p["label"] if cmd == "label" else "\t".join(c["label"] for c in p.get("pages", []) if c.get("label")))
        return 0
    if cmd == "band":
        all_nodes = nodes(a[0])
        hits = sorted((n for n in all_nodes if n[4] == a[1] and n[1] >= int(a[2] if len(a) > 2 else 0)), key=lambda n: n[1])
        if not hits:
            return 1
        _, y1, _, y2, _, _ = hits[0]
        width = max(n[2] for n in all_nodes)
        right = max(n[2] for n in all_nodes if y1 <= (n[1] + n[3]) / 2 <= y2 and n[4])
        print(y1, y2, int(right >= width - 30))
        return 0
    if cmd == "centre":
        hits = sorted((n for n in nodes(a[0]) if n[4] == a[1]), key=lambda n: n[1])
        if not hits:
            return 1
        print((hits[0][0] + hits[0][2]) // 2, (hits[0][1] + hits[0][3]) // 2)
        return 0
    if cmd == "titled":
        return 0 if any(n[4].endswith("/ " + a[1]) for n in nodes(a[0])) else 1
    if cmd == "row":
        y1, y2, got = int(a[0]), int(a[1]), []
        for f in a[2:]:
            for n in sorted(nodes(f), key=lambda n: n[0]):
                t = n[4]
                if t and t != "|" and not t.endswith("▾") and y1 <= (n[1] + n[3]) / 2 <= y2 and t not in got:
                    got.append(t)
        print("\t".join(got))
        return 0
    if cmd == "webview":
        hit = [n for n in nodes(a[0]) if n[5] == "android.webkit.WebView"]
        if not hit:
            return 1
        print(hit[0][1], hit[0][3])
        return 0
    return 2

sys.exit(main(sys.argv[1], sys.argv[2:]))
