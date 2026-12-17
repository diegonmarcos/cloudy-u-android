#!/usr/bin/env bash
# #2166: data/fleet_slice.json (the Infra > VMs page) agrees with the mesh declaration mirrored in data/mesh_peers.json.
# The hub address 10.0.0.1 belongs to the hub (oci-analytics); gcp-proxy is standby and carries no wg address; a VM that is not a
# mesh member (gcp-gpu-embed, vast-ollama) carries none either. Checks: every VM's wg_ip equals its declared wg0 ip4 (or both are
# empty), no wg_ip is repeated, none equals the hub address, wg_role hub is the declared hub and only a member can hold a role.
# Mutations prove each rule. Regenerate with data/gen_fleet_slice.py.
set -u
HERE="$(cd "$(dirname "$0")/.." && pwd)"
pass=0; fail=0
chk() { python3 -I - "$1" "$HERE/data/mesh_peers.json" <<'PY'
import json, sys
f = json.load(open(sys.argv[1])); m = json.load(open(sys.argv[2]))
decl = {p["id"]: p for p in m["peers"]}
hub = m["meshes"]["wg0"]["hub"]; hub_addr = m["meshes"]["wg0"]["hub_address"]
p = []; seen = {}
for v in f["vms"]:
    a = v["alias"]; d = decl.get(a); w = (d or {}).get("meshes", {}).get("wg0") if d else None
    want = w["ip4"] if w else None
    if (v.get("wg_ip") or None) != want: p.append("%s wg_ip %r != declared %r" % (a, v.get("wg_ip"), want))
    ip = v.get("wg_ip")
    if ip:
        if ip in seen: p.append("wg_ip %s on %s and %s" % (ip, seen[ip], a))
        seen[ip] = a
        if ip == hub_addr: p.append("%s carries the hub address %s" % (a, ip))
    if v.get("wg_role") == "hub" and a != hub: p.append("%s is wg_role hub but the declared hub is %s" % (a, hub))
    if v.get("wg_role") and not w: p.append("%s has wg_role %r without a declared wg0 address" % (a, v["wg_role"]))
print("; ".join(p) or "ok")
PY
}
ck() { if [ "$2" = "$3" ]; then pass=$((pass+1)); echo "  ok   $1"; else fail=$((fail+1)); echo "  FAIL $1 (want '$3', got '$2')"; fi; }
ck "fleet_slice VMs agree with the declared mesh" "$(chk "$HERE/data/fleet_slice.json")" ok
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mut() { python3 -I - "$HERE/data/fleet_slice.json" "$W/m.json" "$2" <<'PY'
import json, sys
f = json.load(open(sys.argv[1])); V = {v["alias"]: v for v in f["vms"]}; exec(sys.argv[3], {"V": V, "f": f}); json.dump(f, open(sys.argv[2], "w"))
PY
  ck "caught: $1" "$([ "$(chk "$W/m.json")" != ok ] && echo caught)" caught; }
mut "gcp-proxy takes the hub address back" 'V["gcp-proxy"]["wg_ip"] = "10.0.0.1"'
mut "a non-member gets a wg address" 'V["vast-ollama"]["wg_ip"] = "10.0.0.77"'
mut "a repeated wg address" 'V["oci-apps"]["wg_ip"] = V["oci-mail"]["wg_ip"]'
mut "the standby is the hub" 'V["gcp-proxy"]["wg_role"] = "hub"'
mut "the hub role on the wrong VM" 'V["oci-mail"]["wg_role"] = "hub"'
echo "fleet-slice-mesh: $pass ok, $fail failed"; [ "$fail" -eq 0 ]
