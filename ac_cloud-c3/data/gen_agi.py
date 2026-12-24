#!/usr/bin/env python3
"""#2270 Generate the `agi_data` line of build.json ui.sections[id=agi]: what the AGI pages list that another repository declares.

  models   the tiny and lite experts of the fleet's AI gateway (cloudy-u-containers infra-ai_c3-ml-routing-api/src/crate/data/models.json)
  skills   the SKILL.md files of the Claude plugins (_git-repos-master 0_claude-sot/cloud-marketplace)
  agents   the lean agent types (_git-repos-master 0_claude-sot/agents)

  python3 data/gen_agi.py          rewrite the line in build.json
  python3 data/gen_agi.py --check  exit 1 when the committed line differs from the sources

The sibling checkouts are found next to this repository (C3_CONTAINERS / C3_REPOS_MASTER override). Deterministic, no network.
"""
import json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.dirname(HERE)
BUILD = os.path.join(APP, "build.json")
UP = os.path.dirname(os.path.dirname(APP))
CONTAINERS = os.environ.get("C3_CONTAINERS") or os.path.join(UP, "cloudy-u-containers")
MASTER = os.environ.get("C3_REPOS_MASTER") or os.path.join(UP, "git-repos-master")


def front(path):
    """name and description of a markdown file's front matter."""
    m = re.match(r"---\n(.*?)\n---", open(path, encoding="utf-8").read(), re.S)
    got = dict(re.findall(r"^(name|description):\s*(.*)$", m.group(1), re.M)) if m else {}
    return {"name": got.get("name", os.path.basename(path)), "description": got.get("description", "")[:200]}


def build():
    models = json.load(open(os.path.join(CONTAINERS, "infra-ai_c3-ml-routing-api/src/crate/data/models.json"), encoding="utf-8"))["models"]
    sot = os.path.join(MASTER, "0_claude-sot")
    market = os.path.join(sot, "cloud-marketplace")
    skills = []
    for plugin in sorted(os.listdir(market)):
        root = os.path.join(market, plugin, "skills")
        for s in sorted(os.listdir(root)) if os.path.isdir(root) else []:
            f = os.path.join(root, s, "SKILL.md")
            if os.path.isfile(f):
                skills.append(dict(front(f), plugin=plugin))
    agents = [front(os.path.join(sot, "agents", f)) for f in sorted(os.listdir(os.path.join(sot, "agents"))) if f.endswith(".md") and f != "README.md"]
    return {
        "models": [{k: m[k] for k in ("id", "label", "tier", "task", "runtime", "bytes")} for m in models],
        "skills": skills,
        "plugins": sorted(p for p in os.listdir(market) if os.path.isdir(os.path.join(market, p))),
        "agents": agents,
    }


def main():
    text = open(BUILD, encoding="utf-8").read()
    line = '"agi_data": ' + json.dumps(build(), ensure_ascii=False) + ","
    new, n = re.subn(r'"agi_data": .*', lambda _: line, text)
    if n != 1:
        sys.exit("build.json must hold exactly one agi_data line, found %d" % n)
    json.loads(new)
    if "--check" in sys.argv:
        sys.exit(0 if new == text else "build.json agi_data is stale: run python3 data/gen_agi.py")
    open(BUILD, "w", encoding="utf-8").write(new)


if __name__ == "__main__":
    main()
