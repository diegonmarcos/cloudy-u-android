#!/bin/sh
# test-c3-webserver-mesh-bridge-2051.sh — #2051 the mesh listener (:8004) has its Android bridge in EVERY process that serves it.
# A process the keep-alive service started (boot, or the window never opened) used to answer every mesh path with 503
# "no log bridge in this process": the log export and the fleet token read were installed only by MainActivity (bridge::install).
#   B1 note_service installs the mesh hooks when the service starts (install_mesh_hooks), and install() uses the same function.
#   B2 the hooks are set ONCE per process (Once), so the window and the service never race two sources.
#   B3 with_env falls back to the keep-alive service's Context when no window is open (the hooks need only a Context).
# Mutations: each rule is removed from a copy of bridge.rs and must turn this tester red.
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/../core/src/bridge.rs"
check() { # $1 = file
  python3 - "$1" <<'PY'
import re, sys
s = open(sys.argv[1], encoding="utf-8").read()
err = []
ns = re.search(r"pub fn note_service\(.*?\n}\n", s, re.S)
if not ns or "install_mesh_hooks()" not in ns.group(0): err.append("B1 note_service does not install the mesh hooks")
ins = re.search(r"pub fn install\(.*?\n}\n", s, re.S)
if not ins or "install_mesh_hooks()" not in ins.group(0): err.append("B1 install() does not use install_mesh_hooks")
mh = re.search(r"fn install_mesh_hooks\(\) \{.*?\n}\n", s, re.S)
if not mh or "MESH_HOOKS.call_once" not in mh.group(0) or "set_log_source" not in mh.group(0) or "set_token_source" not in mh.group(0):
    err.append("B2 install_mesh_hooks must set the log and token sources once (MESH_HOOKS.call_once)")
we = re.search(r"fn with_env<T>\(.*?\n}\n", s, re.S)
if not we or "current(&SERVICE)" not in we.group(0): err.append("B3 with_env has no keep-alive service fallback")
for e in err: print("FAIL", e)
sys.exit(1 if err else 0)
PY
}
check "$SRC" || exit 1
echo "ok   B1-B3 on the real bridge.rs"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
n=0
mut() { # $1 = name, $2 = sed expression
  sed "$2" "$SRC" > "$TMP/bridge.rs"
  if check "$TMP/bridge.rs" >/dev/null; then echo "FAIL mutant survived: $1"; exit 1; fi
  n=$((n+1)); echo "ok   mutant killed: $1"
}
mut "service start skips the hooks" 's/^        install_mesh_hooks();$/        \/\/ removed/'
mut "hooks without Once" 's/MESH_HOOKS.call_once/MESH_HOOKS_call_once/'
mut "no service fallback" 's/\.or_else(|| current(&SERVICE))$//'
echo "PASS mesh-bridge-2051 ($n mutants killed)"
