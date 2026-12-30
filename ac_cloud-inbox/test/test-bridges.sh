#!/bin/sh
# #2498 the declared networks against cloudy-u-containers; the second run proves a renamed service turns it red.
set -eu
dir=$(cd "$(dirname "$0")" && pwd)
python3 "$dir/bridges.py" check
tmp=$(mktemp -d)
git init -q "$tmp"
mkdir "$tmp/user-comm_matrix-mautrix-renamed"
echo '{}' > "$tmp/user-comm_matrix-mautrix-renamed/build.json"
git -C "$tmp" add user-comm_matrix-mautrix-renamed/build.json
git -C "$tmp" -c user.name=t -c user.email=t@example.invalid commit -qm mutant
if CONTAINERS_DIR="$tmp" python3 "$dir/bridges.py" check >/dev/null; then echo "FAIL: the mutant passed"; exit 1; fi
rm -rf "$tmp"
echo PASS
