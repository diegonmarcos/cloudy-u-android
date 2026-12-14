#!/usr/bin/env bash
# The standalone release orphan sweep deletes ONLY ^.+\.(swap|old)-[0-9]+$ and never a real asset; a young asset is kept.
# Drives the REAL cloud-android-release-orphan-sweep.sh against a mock `gh` that models the release's asset list. No network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
SW="$ROOT/1_cicd/src/scripts/cloud-android-release-orphan-sweep.sh"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mkdir "$W/bin"
cat > "$W/bin/gh" <<'PY'
#!/usr/bin/env python3
import json, os, sys
S = os.environ["MOCK_STATE"]; st = json.load(open(S)); a = sys.argv[1:]
if a[0] == "api" and a[1] == "-X" and a[2] == "DELETE":
    del st["assets"][a[3].rsplit("/", 1)[1]]; json.dump(st, open(S, "w"))
elif a[0] == "api" and "\\(.id)" in " ".join(a):
    for i, v in st["assets"].items(): print(i, v["name"], v.get("created_at", ""))
else:
    sys.exit(2)
PY
chmod +x "$W/bin/gh"
export PATH="$W/bin:$PATH" SWAP_REPO=o/r MOCK_STATE="$W/state.json"
OLD="2026-01-01T00:00:00Z"; NEW="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
seed() { python3 - "$W/state.json" "$OLD" "$NEW" <<'PY'
import json, sys
o, n = sys.argv[2], sys.argv[3]
names = ["app.apk", "app.apk.sha256", "myswap.apk", "swap-tool.apk", "old-notes.txt", "app.apk.swap", "app.apk.swap-", "app.apk.swap-abc",
         "app.apk.swap-1.bak", "swap-5", "Cloud-Writer.apk", "x.apk.source.swap-6126", "x.apk.source.old-77", "y.wasm.zip.swap-123"]
assets = {str(i + 1): {"name": x, "created_at": o} for i, x in enumerate(names)}
assets["90"] = {"name": "fresh.apk.swap-5", "created_at": n}
json.dump({"assets": assets}, open(sys.argv[1], "w"))
PY
}
names() { python3 -c 'import json,sys;print(",".join(sorted(v["name"] for v in json.load(open(sys.argv[1]))["assets"].values())))' "$W/state.json"; }
has() { case ",$(names)," in *",$1,"*) return 0;; *) return 1;; esac; }
KEEP="swap-5 app.apk app.apk.sha256 myswap.apk swap-tool.apk old-notes.txt app.apk.swap app.apk.swap- app.apk.swap-abc app.apk.swap-1.bak Cloud-Writer.apk"

run() { seed; sh "$1" latest >"$W/out" 2>&1; }
run "$SW"
STALE_GONE=1; for n in x.apk.source.swap-6126 x.apk.source.old-77 y.wasm.zip.swap-123; do has "$n" && STALE_GONE=0; done
[ "$STALE_GONE" = 1 ] && ok "every .swap-N / .old-N asset is deleted, whatever the base name" || fail "stale assets remain: $(names)"
KEPT=1; for n in $KEEP; do has "$n" || { KEPT=0; echo "  deleted: $n"; }; done
[ "$KEPT" = 1 ] && ok "real assets (myswap.apk, app.apk, sidecars, lookalikes) are never deleted" || fail "a real asset was deleted"
has fresh.apk.swap-5 && grep -q 'keeping fresh.apk.swap-5' "$W/out" && ok "a young temp asset (a Ship may be mid-swap) is kept" || fail "a young temp asset was deleted"
grep -q 'deleted x.apk.source.swap-6126' "$W/out" && ok "each deletion is logged" || fail "deletion not logged: $(cat "$W/out")"
SWEEP_MIN_AGE_MIN=0 sh "$SW" latest >/dev/null 2>&1; has fresh.apk.swap-5 && fail "SWEEP_MIN_AGE_MIN=0 did not remove the young temp" || ok "SWEEP_MIN_AGE_MIN=0 removes it too"

# mutants: each must turn a case red
mut() { sed "$2" "$SW" > "$W/mut-$1.sh"; cmp -s "$SW" "$W/mut-$1.sh" && { fail "mutant $1 did not change the script"; return 1; }; return 0; }
mut nodelete 's|gh api -X DELETE|true|' && { run "$W/mut-nodelete.sh"; has y.wasm.zip.swap-123 && ok "mutant: a sweep that deletes nothing leaves the orphans (red)" || fail "mutant nodelete not caught"; }
mut broad 's/\^\.+\\\.(swap|old)-\[0-9\]+\$/swap|old/' && { run "$W/mut-broad.sh"; has myswap.apk && fail "mutant broad not caught" || ok "mutant: a loose swap|old match deletes myswap.apk (red)"; }
mut digits 's/-\[0-9\]+\$/-[0-9a-z]*$/' && { run "$W/mut-digits.sh"; has app.apk.swap- && fail "mutant digits not caught" || ok "mutant: a loose suffix deletes app.apk.swap- (red)"; }
mut age 's|-lt \$((MIN \* 60))|-lt 0|' && { run "$W/mut-age.sh"; has fresh.apk.swap-5 && fail "mutant age not caught" || ok "mutant: no age guard deletes the young temp (red)"; }

echo
[ "$FAILURES" -eq 0 ] && { echo "== RESULT(release orphan sweep): held =="; exit 0; }
echo "== RESULT(release orphan sweep): $FAILURES check(s) failed =="; exit 1
