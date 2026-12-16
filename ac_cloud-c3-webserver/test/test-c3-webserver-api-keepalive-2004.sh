#!/bin/sh
# test-c3-webserver-api-keepalive-2004.sh — #2004 guard: the API / mesh-MCP door (:8004) stays up.
#   K1 Keep alive defaults ON (build.json::power.default) and the API service flag defaults ON (power.rs::load)
#   K2 the mesh supervisor re-arms a listener that exited while enabled (meshlogs.rs: dead_binds + listener_alive in the 3 s loop)
#   K3 auth and bind unchanged: the peer filter still needs a mesh peer AND the API's ip_permitted, the bind is still the mesh address on m.port,
#      the authorise step (no bearer on the mesh since 2026-12-16) still runs first
# Each check is proven red by a mutation of the text it reads (M1..M4); a mutation that stays green fails this script.
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
python3 - "$APP" <<'PY'
import json, os, re, sys
app = sys.argv[1]
rd = lambda p: open(os.path.join(app, p)).read()
src = {"build": rd("build.json"), "power": rd("server/src/power.rs"), "mesh": rd("server/src/meshlogs.rs")}

def check(s):
    bad = []
    if json.loads(s["build"])["power"]["default"]["keep_alive"] is not True:
        bad.append("K1 Keep alive must default to ON")
    if 'api: v["svc"]["api"].as_bool().unwrap_or(true)' not in s["power"]:
        bad.append("K1 the API service flag must default to ON")
    loop = s["mesh"].split("std::thread::spawn(move || {", 1)[-1].split("set_bound(held.iter()", 1)[0]
    if "dead_binds(" not in loop or "listener_alive(a, m.port)" not in loop or loop.index("dead_binds(") > loop.index("plan_binds("):
        bad.append("K2 the supervisor loop does not release a dead listener before it plans the binds")
    if "held.retain(|(a, f)| {\n                if dead.contains(a)" not in loop:
        bad.append("K2 the dead listener is not dropped from the held set (it would never be bound again)")
    for needle in ('mm.is_mesh(ip) && crate::auth::ip_permitted("api", ip)', "TcpListener::bind((addr, m.port))", "authorize(req.header(\"authorization\"), token.as_deref())"):
        if needle not in s["mesh"]:
            bad.append("K3 auth/bind changed: %s" % needle)
    return bad

bad = check(src)
def mutate(key, a, b):
    s = dict(src); assert a in s[key], a; s[key] = s[key].replace(a, b, 1); return s
muts = {
  "M1 default keep_alive off": mutate("build", '"keep_alive": true', '"keep_alive": false'),
  "M2 api flag default off": mutate("power", 'api: v["svc"]["api"].as_bool().unwrap_or(true)', 'api: v["svc"]["api"].as_bool().unwrap_or(false)'),
  "M3 no re-arm": mutate("mesh", "if dead.contains(a) {", "if false {"),
  "M4 bind opened to everyone": mutate("mesh", "mm.is_mesh(ip) && crate::auth::ip_permitted", "crate::auth::ip_permitted"),
}
for name, s in muts.items():
    if not check(s):
        bad.append("mutation %s stayed green" % name)
print("\n".join(bad) if bad else "test-c3-webserver-api-keepalive-2004: all green (4 mutations red)")
sys.exit(1 if bad else 0)
PY
