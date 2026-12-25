# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-c3-agi-folder.py ───
#!/usr/bin/env python3
"""cloud-android-c3-agi-folder -- #2378: the SuperApp's Cloud > Apps > Setup C3 > Cloud - AGI folder, generated from Cloud C3's nav.

Source of truth: ac_cloud-c3/build.json ui.sections[agi] (groups, pages, labels, order). Output: the `tiles` of the
setup-c3-agi tile in aa_cloud-superapp/build.json, one deep link per page. Never edit those tiles by hand: edit the
declaration (icons: 1_cicd/src/data/c3-agi-folder.json) and run `sh build.sh workflow`.

USAGE  cloud-android-c3-agi-folder.py write|check [ROOT]
EXIT   0 written / up to date - 1 check: the committed folder differs from the declaration
"""
import json, os, re, sys

SRC = "ac_cloud-c3/build.json"
OUT = "aa_cloud-superapp/build.json"
ICONS = "1_cicd/src/data/c3-agi-folder.json"
FOLDER = "setup-c3-agi"


def folder(c3, icons):
    """The folder's tiles: one sub-folder per AGI group, one deep-link tile per page of it. A new node without an icon takes the default."""
    agi = next(s for s in c3["ui"]["sections"] if s["id"] == "agi")
    pages = {p["id"]: p for p in agi["pages"]}
    grouped = [i for g in agi["groups"] for i in g["pages"]]
    if sorted(grouped) != sorted(pages):
        raise SystemExit("c3-agi-folder: every AGI page belongs to exactly one group: %s" % sorted(set(pages) ^ set(grouped)))
    slug = lambda i: (i[4:] if i.startswith("agi_") else i).replace("_", "-")
    icon = lambda i: icons["icons"].get(i, icons["default"])
    return [{"id": "%s-%s" % (FOLDER, slug(g["id"])), "label": g["label"], "icon": icon(g["id"]), "tiles": [
        {"id": "%s-%s" % (FOLDER, slug(i)), "label": pages[i]["label"], "icon": icon(i), "target": "extapp:cloud-c3#page:agi/" + i}
        for i in g["pages"]]} for g in agi["groups"]]


def splice(text, tiles):
    """[text] with the folder tile's `tiles` array replaced; every other byte of the file stays."""
    start = text.index('"tiles": [', text.index('"id": "%s",' % FOLDER))
    pad = " " * (start - text.rfind("\n", 0, start) - 1)
    j = lambda v: json.dumps(v, ensure_ascii=False)
    head = lambda t: ", ".join('"%s": %s' % (k, j(t[k])) for k in ("id", "label", "icon"))
    groups = []
    for g in tiles:
        leaves = ",\n".join("%s      {%s, \"target\": %s}" % (pad, head(t), j(t["target"])) for t in g["tiles"])
        groups.append('%s    {%s, "tiles": [\n%s\n%s    ]}' % (pad, head(g), leaves, pad))
    new = '"tiles": [\n%s\n%s]' % (",\n".join(groups), pad)
    depth, k, end = 0, text.index("[", start), None
    for m in re.finditer(r'"(?:\\.|[^"\\])*"|[\[\]]', text[k:]):
        depth += {"[": 1, "]": -1}.get(m.group(0), 0)
        if depth == 0:
            end = k + m.end()
            break
    return text[:start] + new + text[end:]


def main(argv):
    if not argv or argv[0] not in ("write", "check"):
        print(__doc__)
        return 2
    root = argv[1] if len(argv) > 1 else os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../.."))
    read = lambda p: open(os.path.join(root, p), encoding="utf-8").read()
    old = read(OUT)
    new = splice(old, folder(json.loads(read(SRC)), json.loads(read(ICONS))))
    if new == old:
        print("c3-agi-folder: up to date")
        return 0
    if argv[0] == "check":
        print("c3-agi-folder: %s differs from %s: run `sh build.sh workflow`" % (OUT, SRC))
        return 1
    open(os.path.join(root, OUT), "w", encoding="utf-8").write(new)
    print("c3-agi-folder: wrote %s" % OUT)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
