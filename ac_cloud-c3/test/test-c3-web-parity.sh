#!/usr/bin/env bash
# #2358 how far Cloud C3's web build is: the declared pages of build.json::ui.sections that build.json::web.screens_on_web draws, "N of M", per section.
# The list itself is held by cloud-android-web-parity-guard.py (M1-M4) and, at run time, by the parity jobs of _ship-wasm.yml.
#   test-c3-web-parity.sh          report (exit 0)
#   test-c3-web-parity.sh --flip   exit 1 while a declared page is not on the web
set -u
A="$(cd "$(dirname "$0")/.." && pwd)"
python3 -B - "$A" "${1:-}" <<'PY'
import importlib.util, json, os, sys
a, mode = sys.argv[1], sys.argv[2]
src = os.path.join(a, "..", "1_cicd", "src", "scripts")
sys.path.insert(0, src)
spec = importlib.util.spec_from_file_location("web_root", os.path.join(src, "cloud-android-web-root.py"))
w = importlib.util.module_from_spec(spec); spec.loader.exec_module(w)
cfg = json.load(open(os.path.join(a, "build.json")))
on, tot, done = set(cfg["web"]["screens_on_web"]), 0, 0
for sid, _, leaves in w.screen_sections(cfg["ui"]):
    n = sum(1 for p, _ in leaves if p in on)
    tot += len(leaves); done += n
    print("  %-9s %3d of %3d pages on the web" % (sid, n, len(leaves)))
print("web parity: %d of %d declared pages are on the web" % (done, tot))
sys.exit(1 if mode == "--flip" and done != tot else 0)
PY
