#!/usr/bin/env python3
"""#2270 Generate the `agi_data` line of build.json ui.sections[id=agi]: the model experts another repository declares for the AGI pages.

  models   the tiny and lite experts of the fleet's AI gateway (cloudy-u-containers infra-ai_c3-ml-routing-api/src/crate/data/models.json)

The plugins, skills, agent types, rules, hooks and MCPs of AGI > Context come from data/fleet/agi-context.json (#2332), not from here.

  python3 data/gen_agi.py          rewrite the line in build.json
  python3 data/gen_agi.py --check  exit 1 when the committed line differs from the sources

The sibling checkouts are found next to this repository (C3_CONTAINERS overrides). Deterministic, no network.
"""
import json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.dirname(HERE)
BUILD = os.path.join(APP, "build.json")
UP = os.path.dirname(os.path.dirname(APP))
CONTAINERS = os.environ.get("C3_CONTAINERS") or os.path.join(UP, "cloudy-u-containers")


def build():
    models = json.load(open(os.path.join(CONTAINERS, "infra-ai_c3-ml-routing-api/src/crate/data/models.json"), encoding="utf-8"))["models"]
    return {"models": [{k: m[k] for k in ("id", "label", "tier", "task", "runtime", "bytes")} for m in models]}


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
