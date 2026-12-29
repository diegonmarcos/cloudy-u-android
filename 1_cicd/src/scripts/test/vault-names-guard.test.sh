#!/usr/bin/env bash
# vault-names-guard.test (#2475): the guard passes a clean tree, goes red on each way a private vault name can enter it, and
# fails closed with no private data. Then it runs on THIS tree against the real private names (CI checks them out).
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
G="$ROOT/1_cicd/src/scripts/cloud-android-vault-names-guard.py"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT

# a synthetic private copy and a synthetic public tree
mkdir -p "$W/data"
python3 - "$W/data" <<'PY'
import json, sys
chips = [{"name": "9.%d_Zz-Secret-Folder" % i, "path": "9.%d_Zz-Secret-Folder" % i, "label": "Zz-Secret-Label-%d" % i} for i in range(20)]
for f in ("repos-roadmap-tree.json", "repos-vault-rows.json"):
    json.dump({"sections": chips}, open(sys.argv[1] + "/" + f, "w"))
PY
mk() { rm -rf "$W/t"; mkdir -p "$W/t"; git -C "$W/t" init -q; echo "nothing private" > "$W/t/a.txt"; git -C "$W/t" add a.txt; }
run() { python3 "$G" --root "$W/t" --data "$W/data" > "$W/out" 2>&1; }
red() { mk; (cd "$W/t" && eval "$2" && git add -A) >/dev/null 2>&1; if run; then fail "NOT red: $1"; elif grep -q 'Zz-Secret' <(grep -v '^FAIL ' "$W/out"); then fail "the name is printed: $1"; else ok "red: $1"; fi; }

mk; run && ok "a clean tree passes" || fail "a clean tree is flagged"
red "a folder name in a file"   "echo '9.3_Zz-Secret-Folder' >> a.txt"
red "a folder label in an asset" "mkdir -p app/assets && echo '{\"label\":\"Zz-Secret-Label-4\"}' > app/assets/x.json"
red "a folder name as a path"   "mkdir 9.5_Zz-Secret-Folder && touch 9.5_Zz-Secret-Folder/n.md"
mk; if python3 "$G" --root "$W/t" --data "$W/none" >/dev/null 2>&1; then fail "NOT red: no private data"; else ok "red: no private data fails closed"; fi

if python3 "$G" --root "$ROOT"; then ok "this tree holds no private vault name"; else fail "private vault names in this tree"; fi
[ "$FAILURES" = 0 ] && echo "PASS vault-names-guard" || { echo "FAILED: $FAILURES"; exit 1; }
