#!/usr/bin/env bash
# #1996 The Profiles page marks the profile of the RUNNING tunnel (static, no build).
#  1. the engine sample carries the running tunnel's name from WgState (live), only when up;
#  2. ActiveProfile.resolve returns Down when not up, and is NOT keyed on the stored preference alone;
#  3. the page derives the ACTIVE row from ActiveProfile (not prefs.activeProfile) and says "not in this list";
#  4. Cloudflare One is a declared external template.
# Each check is re-run on a mutated copy and must go red.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
M="$HERE/../app/src/main/java/com/diegonmarcos/superapp/network/mesh"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { # name file pattern
  grep -Eq "$3" "$2" && ok "$1" || bad "$1"
}
mut() { # name file pattern sed-expr : mutated copy must fail the pattern
  local t; t="$(mktemp)"; sed -E "$4" "$2" > "$t"
  if grep -Eq "$3" "$t"; then bad "mutation not red: $1"; else ok "mutation red: $1"; fi
  rm -f "$t"
}
P1='runningTunnel = if \(up\) WgState\.tunnel\.name'
check "sample carries the live tunnel name only when up" "$M/AndroidMeshPort.kt" "$P1"
mut   "sample name from a constant" "$M/AndroidMeshPort.kt" "$P1" 's/WgState\.tunnel\.name/prefs.activeProfile/'
P2='if \(!up\) return Result\.Down'
check "a down tunnel marks nothing" "$M/ActiveProfile.kt" "$P2"
mut   "down check removed" "$M/ActiveProfile.kt" "$P2" 's/if \(!up\) return Result\.Down\(applied\)//'
P3='\(act as\? ActiveProfile\.Result\.Match\)\?\.id == profile\.id'
check "row active from ActiveProfile" "$M/MeshProfilesPage.kt" "$P3"
mut   "row active from the stored pref" "$M/MeshProfilesPage.kt" "$P3" 's/\(act as\? ActiveProfile\.Result\.Match\)\?\.id == profile\.id/store.snapshot?.cfg?.activeProfile == profile.id/'
check "page says not in this list" "$M/MeshProfilesPage.kt" 'mesh_active_unlisted'
B="$HERE/../build.json"
python3 - "$B" <<'PY' && ok "Cloudflare One is an external template" || bad "Cloudflare One is an external template"
import json, sys
ids = [p["id"] for p in json.load(open(sys.argv[1]))["ui"]["wireguard_external_profiles"]["profiles"]]
sys.exit(0 if {"cloudflare-warp", "cloudflare-one", "proton-vpn"} <= set(ids) else 1)
PY
# 5. every string of the page is in values/ and values-es/ (2026-12-09: the four active-row strings had no Spanish).
R="$HERE/../app/src/main/res"
for k in mesh_p_active mesh_p_active_cfg mesh_active_match mesh_active_unlisted mesh_active_down; do
  for v in values values-es; do check "$v has $k" "$R/$v/strings.xml" "<string name=\"$k\">"; done
done
mut   "a Spanish active string dropped" "$R/values-es/strings.xml" '<string name="mesh_active_unlisted">' 's/<string name="mesh_active_unlisted">/<string name="mesh_active_unlistedX">/'
echo "== RESULT: $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
