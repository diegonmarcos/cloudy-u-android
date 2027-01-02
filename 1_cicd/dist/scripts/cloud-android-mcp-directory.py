# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-mcp-directory.py ───
#!/usr/bin/env python3
"""#2544 The MCP directory has one source of truth, ac_cloud-me/data/mcp/directory.json; Cloud SI shows a generated copy.

Usage: cloud-android-mcp-directory.py write|check [ROOT]
  write  byte copies of the source: Cloud SI's served dataset and its cold-start seed (then run cloud-android-fleet-hashes.py write)
  check  exit 1 when a copy differs from the source, or an entry of the source has no `via`
"""
import json
import os
import sys

SOURCE = "ac_cloud-me/data/mcp/directory.json"
COPIES = (
    "data/fleet/app/com.diegonmarcos.cloudsuperintel/directory.json",
    "ac_cloud-superintel/app/src/main/assets/si/seed/directory.json",
)


def entries(d):
    for c in d["categories"]:
        yield from c["companies"]
    for domain in d["public_kgs"].values():
        yield from domain
    for key in ("cloudy_tools", "cloudy_kgs", "me"):
        yield from d[key]


def main():
    cmd = sys.argv[1] if len(sys.argv) > 1 else ""
    if cmd not in ("write", "check"):
        sys.exit("usage: cloud-android-mcp-directory.py write|check [ROOT]")
    root = sys.argv[2] if len(sys.argv) > 2 else "."
    with open(os.path.join(root, SOURCE), "rb") as f:
        body = f.read()
    bad = ["entry '%s' has no via" % e.get("name") for e in entries(json.loads(body)) if not e.get("via")]
    for path in COPIES:
        full = os.path.join(root, path)
        if cmd == "write" and not bad:
            with open(full, "wb") as f:
                f.write(body)
            continue
        try:
            with open(full, "rb") as f:
                same = f.read() == body
        except OSError:
            same = False
        if not same:
            bad.append("%s differs from %s (run: python3 1_cicd/src/scripts/cloud-android-mcp-directory.py write)" % (path, SOURCE))
    for b in bad:
        print("FAIL " + b)
    if not bad:
        print("mcp directory: %s ok" % cmd)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
