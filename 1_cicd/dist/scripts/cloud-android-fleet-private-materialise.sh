# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-fleet-private-materialise.sh ───
#!/bin/sh
# cloud-android-fleet-private-materialise (#1566): copy the fleet-private
# datasets checked out at .fleet-private/ into the (gitignored) paths that the
# Gradle build and the testers read. Fails loud when a declared dataset is
# missing, so a red build names the dataset instead of a tester diffing air.
set -eu
ROOT="${1:-$(pwd)}"
MAP="$ROOT/1_cicd/src/data/fleet-private-paths.json"
SRC="$ROOT/.fleet-private/fleet-data/2/fleet"
[ -f "$MAP" ] || { echo "fleet-private-materialise: no $MAP"; exit 1; }
[ -d "$SRC" ] || { echo "fleet-private-materialise: private checkout missing at $SRC (token cannot read cloud-me-pvt-configs?)"; exit 1; }
# The testers compare these datasets with the public tree, and the two live in
# two repositories. A push or pull-request run is therefore paired with the
# private revision that existed when its public commit was made, so the same
# commit always gets the same datasets, however late it runs. A dispatch is an
# explicit "build with the current data" and keeps the private main.
case "${GITHUB_EVENT_NAME:-}" in
  push|pull_request)
    cut=$(git -C "$ROOT" log -1 --format=%ct HEAD)
    rev=$(git -C "$ROOT/.fleet-private" rev-list -1 --before="@$cut" HEAD)
    [ -n "$rev" ] || { echo "fleet-private-materialise: no private revision at or before this commit (shallow private checkout?)"; exit 1; }
    # only the paired datasets: the vault-names guard keeps reading today's names
    git -C "$ROOT/.fleet-private" checkout -q "$rev" -- fleet-data/2/fleet
    newer=$(git -C "$ROOT/.fleet-private" rev-list --count "$rev..origin/main" 2>/dev/null || echo 0)
    echo "fleet-private-materialise: paired with private revision $rev ($newer newer not used: push the private half first, then the public commit)"
    ;;
esac
python3 - "$ROOT" "$SRC" "$MAP" <<'PY'
import json, os, shutil, sys
root, src, mp = sys.argv[1:4]
n = 0
for ds, rel in json.load(open(mp))["datasets"].items():
    s = os.path.join(src, ds + ".json")
    if not os.path.isfile(s):
        sys.exit("fleet-private-materialise: dataset %s not in cloud-me-pvt-configs" % ds)
    d = os.path.join(root, rel)
    os.makedirs(os.path.dirname(d), exist_ok=True)
    shutil.copyfile(s, d)
    n += 1
print("fleet-private-materialise: %d dataset(s) materialised" % n)
PY
