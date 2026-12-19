#!/usr/bin/env bash
# #2178 the published-rootfs guard compares like with like. Ship Cloud Terminal 50481674495: the lib was MIRRORED from the release (its
# inputs had not moved), and the guard judged it against this run's freshly built rootfs digest ("the lib carries payload 7057..., the
# rootfs job verified e542..."), so every ship that mirrors a companion went red. A mirrored APK is judged against the release itself;
# a built one stays judged against the verified tree. No network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
python3 -I - "$ROOT/1_cicd/src/scripts/cloud-android-rootfs-published-guard.py" "$ROOT/1_cicd/src/cicd/ship-cloud-termux.yml" "$ROOT/1_cicd/src/cicd/ship-cloud-nix-on-droid.yml" <<'PY'
import importlib.util, sys
spec = importlib.util.spec_from_file_location("rg", sys.argv[1]); rg = importlib.util.module_from_spec(spec); spec.loader.exec_module(rg)
yml = open(sys.argv[2]).read()
nix = open(sys.argv[3]).read()
fails = 0
def ok(c, m):
    global fails
    print("%-6s %s" % ("ok" if c else "FAIL", m))
    if not c: fails += 1
PAY, VER = "7057ce3e1fc024689e5e3abea473229286f9d11b8a84713884a2f6d300d5514a", "e542396df51792be2b513bc7c536da5688b2a2f197991ba15c3c0b6ca9ecd851"
live = {"version": "d1da227093cb", "payload": "rootfs.tar.zst", "sha256": PAY}
APK = "09e0ad67690182452dbe2675e952d0b49a8bd6fa9bb8117ad8ac6dd71307dec1"
j = lambda **k: rg.judge_built(**{**dict(local=dict(live), live=dict(live), digest=APK, sidecar=APK, verified=VER, mirrored=True, asset="Cloud-Lib-Rootfs-Termux.apk"), **k})
ok(j() == [], "R1 the failing case of Ship 50481674495: a mirrored lib whose payload differs from this run's verified tree is green")
ok(j(mirrored=False) != [], "R2 mutant: the same lib BUILT by this run with another payload than the verified one is red")
ok(j(verified=PAY, mirrored=False) == [], "R3 a built lib carrying the verified payload is green")
ok(j(local=dict(live, sha256=VER)) != [], "R4 mutant: a mirrored APK embedding a payload the release does not declare is red")
ok(j(local=dict(live, version="other")) != [], "R5 mutant: a mirrored APK whose manifest is not the release's is red")
ok(j(sidecar="0" * 64) != [], "R6 mutant: a mirrored APK that is not the bytes the release's .sha256 names is red")
ok(j(mirrored=False, verified=None) != [], "R7 mutant: a built lib with no verified digest handed in is red")
ok(j(local=dict(live, sha256=None)) != [], "R8 mutant: a mirrored APK embedding no payload digest is red")
ok(rg.MIRROR_MARKER == ".mirrored" and ": > ac_cloud-termux/dist/Cloud-Lib-Rootfs-Termux.apk.mirrored" in yml, "R9 the ship marks the downloaded companion as mirrored")
ok(": > ac_cloud-termux/dist/Cloud-Lib-Rootfs-Termux.apk.mirrored" not in yml.replace(": > ac_cloud-termux/dist/Cloud-Lib-Rootfs-Termux.apk.mirrored", "", 1), "R9 only the download step marks it (a built lib is never marked)")
ok(j(mirrored=False, verified=None, tree_verified=False) == [], "N1 Nix-on-Droid (no rootfs job): a built lib equal to the release is green without a verified digest")
ok(j(mirrored=False, verified=None, tree_verified=False, local=dict(live, version="other")) != [], "N2 mutant: Nix-on-Droid's built lib that is not what the release serves is red")
ok(j(mirrored=False, verified=None, tree_verified=False, sidecar="0" * 64) != [], "N3 mutant: Nix-on-Droid's built lib whose sidecar differs is red")
ok(": > ac_cloud-nix-on-droid/dist/Cloud-Lib-Rootfs-Nixdroid.apk.mirrored" in nix and "--no-verified-tree" in nix and "cloud-android-rootfs-published-guard.py" in nix,
   "N4 the Nix-on-Droid ship marks its mirror and runs the same guard (parity with Terminal)")
ok("force_publish:" in nix and "PUBLISH_GATE_FORCE: ${{ github.event_name == 'workflow_dispatch' && inputs.force_publish && '1' || '0' }}" in nix,
   "N5 a dispatch can force the republish of a companion whose published version no longer matches the fleet row (the gate alone trusts a stamp)")
print("== RESULT(#2178 rootfs published guard): %s ==" % ("held" if fails == 0 else "%d check(s) failed" % fails))
sys.exit(1 if fails else 0)
PY
