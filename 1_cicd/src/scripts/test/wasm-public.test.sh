#!/usr/bin/env bash
# cloud-android-wasm-public: every rule fails on its own mutant, in each encoding, and the scrub leaves a clean bundle of the same size.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TOOL="$HERE/../cloud-android-wasm-public.py"
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
pass=0; fail=0
ok() { echo "  PASS $1"; pass=$((pass + 1)); }
no() { echo "  FAIL $1"; fail=$((fail + 1)); }

mkdir -p "$W/repo/fleet-private-data"
git -C "$W/repo" init -q
echo 'fleet-private-data/' > "$W/repo/.gitignore"
echo '{"name":"a-string-the-public-tree-holds"}' > "$W/repo/public.json"
git -C "$W/repo" add -A
echo '{"a":["a-string-the-public-tree-holds","only-the-private-dataset-holds-this"]}' > "$W/repo/fleet-private-data/x.json"

# put <dir> <encoding: raw|utf16|b64|b64utf16|gz> <text>
put() {
  mkdir -p "$1"
  python3 - "$1/app.wasm" "$2" "$3" <<'PY'
import base64, gzip, sys
path, how, text = sys.argv[1:4]
data = text.encode()
if how.startswith("b64"):
    data = base64.b64encode(data)
if how.endswith("utf16"):
    data = data.decode().encode("utf-16le")
blob = b"\x00\x01head " + data + b" tail\x00"
open(path, "wb").write(gzip.compress(blob) if how == "gz" else blob)
PY
}
checks() { python3 "$TOOL" check "$1" --root "$W/repo" >"$W/out" 2>&1; }
red() {   # red <name> <rule> <encoding> <text>
  rm -rf "$W/d"; put "$W/d" "$3" "$4"
  if checks "$W/d"; then no "$1 ($3) passed"; elif grep -q "$2" "$W/out"; then ok "$1 ($3) is $2"; else no "$1 ($3): not $2"; fi
}
conf() { printf '{"about":{"stores":%s,"perms":%s,"backends":%s},"cache_stores":[],"bgnet_jobs":[]}' "$1" "$2" "$3"; }
CLEAN="$(conf '[]' '[{"id":"p","label":"p","kind":""}]' '[{"id":"b","mesh":""}]')"

for enc in raw utf16 b64 b64utf16 gz; do
  red "a mesh name" P1 "$enc" '{"u":"http://svc.mesh.diegonmarcos.com:80/x"}'
  red "a private address" P2 "$enc" '{"u":"http://10.0.0.6:8081/x"}'
  red "a carrier-grade address" P2 "$enc" '{"u":"http://100.64.3.4/x-long"}'
  red "a private-only string" P4 "$enc" '{"v":"only-the-private-dataset-holds-this"}'
done
for enc in b64 b64utf16; do
  red "stores in Configs" P3 "$enc" "$(conf '[{"id":"s"}]' '[]' '[]')"
  red "a permission label" P3 "$enc" "$(conf '[]' '[{"id":"p","label":"Named","kind":""}]' '[]')"
  red "a backend URL" P3 "$enc" "$(conf '[]' '[]' '[{"id":"b","mesh":"http://h"}]')"
done
for enc in raw utf16 b64 b64utf16 gz; do
  rm -rf "$W/d"; put "$W/d" "$enc" "$CLEAN a-string-the-public-tree-holds 10.0.0.0/8 version 210.0.0.6"
  if checks "$W/d"; then ok "a public-safe bundle passes ($enc)"; else no "a public-safe bundle is red ($enc): $(cat "$W/out")"; fi
  rm -rf "$W/d"; put "$W/d" "$enc" '{"a":"http://svc.mesh.diegonmarcos.com","b":"10.0.0.6","c":"10.0.0.7"}'
  size() { case "$enc" in gz) gzip -dc < "$W/d/app.wasm" | wc -c ;; *) wc -c < "$W/d/app.wasm" ;; esac; }
  before=$(size)
  python3 "$TOOL" scrub "$W/d" >/dev/null
  if checks "$W/d" && [ "$before" = "$(size)" ]; then ok "scrub cleans, same size ($enc)"; else no "scrub ($enc): $(cat "$W/out")"; fi
done
rm -rf "$W/d"; put "$W/d" raw "clean"; rm "$W/repo/fleet-private-data/x.json"
if checks "$W/d"; then no "no datasets passed"; else ok "no datasets fails closed"; fi

# every Ship's wasm job runs both halves before it packages
ROOT="$(cd "$HERE/../../../.." && pwd)"
missing=0
for f in $(grep -lE '\.wasm\.zip|wasmJsBrowserDistribution' "$ROOT"/1_cicd/src/cicd/ship-*.yml "$ROOT"/1_cicd/src/cicd/static-web.yml); do
  grep -q 'WASM-MANAGED\|zip -q' "$f" || continue
  for verb in scrub check; do grep -q "cloud-android-wasm-public.py $verb " "$f" || { echo "    ${f##*/} never runs $verb"; missing=1; }; done
done
[ "$missing" = 0 ] && ok "every wasm publisher scrubs and checks" || no "a wasm publisher skips the guard"
echo "wasm-public: $pass passed, $fail failed"
[ "$fail" = 0 ]
