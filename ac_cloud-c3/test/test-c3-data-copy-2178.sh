#!/usr/bin/env bash
# #2178 the Down containers card read C3's copies (#648) of the SuperApp topology snapshots, months stale (stalwart on a VM it left). The copies are
# refreshed by the scheduled ship-superapp-data-regen job in the same run as the SuperApp's own; this guard fails when ANY of the three differs
# byte for byte from aa_cloud-superapp/data. Proven red by a mutation of a COPY. Own-source: cmp.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
SA="$APP/../aa_cloud-superapp/data"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS  $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL  $1"; }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
check() {  # check <c3 data dir> <superapp data dir>: 0 when all three are byte-equal
    local r=0 f
    for f in services_public.json services_private.json mesh.json; do
        [ -s "$2/$f" ] && [ -s "$1/$f" ] || { echo "  missing or empty $f"; r=1; continue; }
        cmp -s "$1/$f" "$2/$f" || { echo "  $f differs from aa_cloud-superapp/data/$f"; r=1; }
    done
    return $r
}
if check "$APP/data" "$SA"; then ok "services_public, services_private and mesh are byte-equal to the SuperApp's"; else bad "C3 data copies are stale: copy them from aa_cloud-superapp/data (CI: ship-superapp-data-regen)"; fi
for f in services_public.json services_private.json mesh.json; do
    mkdir -p "$WORK/$f/c3" "$WORK/$f/sa"; cp "$APP/data/"{services_public,services_private,mesh}.json "$WORK/$f/c3/"; cp "$SA/"{services_public,services_private,mesh}.json "$WORK/$f/sa/"
    printf ' ' >> "$WORK/$f/c3/$f"
    if check "$WORK/$f/c3" "$WORK/$f/sa" >/dev/null; then bad "mutation '$f drifts' stays green"; else ok "mutation goes red: $f drifts"; fi
done
echo; [ "$FAIL" -eq 0 ] && echo "PASS  $PASS checks" || { echo "FAIL  $FAIL of $((PASS+FAIL))"; exit 1; }
