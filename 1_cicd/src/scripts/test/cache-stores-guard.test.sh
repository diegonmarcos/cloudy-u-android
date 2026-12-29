#!/usr/bin/env bash
# cache-stores-guard.test — #2030 prove cloud-android-cache-stores-guard.py passes on the real tree and FAILS on each rule it
# holds (S0-S4), each mutation applied to a small fixture tree (a lib with the needles, two apps). No network, no Gradle.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-cache-stores-guard.py"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
pass=0; fail=0
ok()  { printf '  ok    %s\n' "$1"; pass=$((pass + 1)); }
bad() { printf '  FAIL  %s\n' "$1"; fail=$((fail + 1)); }

python3 "$GUARD" "$ROOT" >"$WORK/real.out" 2>&1 && ok "the real tree passes" || { bad "the real tree fails"; cat "$WORK/real.out"; }

# fixture: the lib files the needles name (copied from the tree), one app that declares, one that does not
fixture() {
    rm -rf "$WORK/f"; mkdir -p "$WORK/f/1_cicd/src/data"
    python3 - "$ROOT" "$WORK/f" <<'PY'
import json, os, shutil, sys
root, dst = sys.argv[1], sys.argv[2]
data = json.load(open(os.path.join(root, "1_cicd/src/data/cache-stores.json")))
for rel in data["lib_needles"]:
    os.makedirs(os.path.dirname(os.path.join(dst, rel)), exist_ok=True)
    shutil.copy(os.path.join(root, rel), os.path.join(dst, rel))
data["order"] = ["ac_cloud-x", "ac_cloud-y"]
data["required"] = ["ac_cloud-x"]
json.dump(data, open(os.path.join(dst, "1_cicd/src/data/cache-stores.json"), "w"), indent=1)
os.makedirs(os.path.join(dst, "ac_cloud-x/app/src/main/kotlin/x"))
os.makedirs(os.path.join(dst, "ac_cloud-y"))
json.dump({"name": "x", "background_network": {"stores": [
    {"id": "apks", "label": "APK cache", "path": "cache/apks", "what": "downloaded APKs", "refetch_cost": "one download per app",
     "invalidation": "deleted after install", "survives_update": False},
    {"id": "mail-db", "path": "databases/mail*.db", "what": "mail index", "refetch_cost": "full resync", "invalidation": "never", "survives_update": True},
    {"id": "tiles", "path": "app_tiles", "what": "map tiles", "refetch_cost": "MB per area", "invalidation": "30 days", "survives_update": True},
]}}, open(os.path.join(dst, "ac_cloud-x/build.json"), "w"), indent=1)
json.dump({"name": "y"}, open(os.path.join(dst, "ac_cloud-y/build.json"), "w"))
open(os.path.join(dst, "ac_cloud-x/app/src/main/kotlin/x/Stores.kt"), "w").write(
    'val a = File(context.cacheDir, "apks")\nval b = context.getDatabasePath("mail2.db")\nval c = ctx.getDir("tiles", 0)\n'
    'val d = Room.databaseBuilder(ctx, Db::class.java, "mail.db").build()\n'
    # a string after the builder that is not its name (a thread name) is no database
    'fun warm() { Room.databaseBuilder(ctx, Db::class.java, "mail.db")\n  .build().also { Thread({ it.query() }, "db-warmup").start() } }\n')
# a folder named only in a test is not the app's store
os.makedirs(os.path.join(dst, "ac_cloud-x/app/src/test/kotlin/x"))
open(os.path.join(dst, "ac_cloud-x/app/src/test/kotlin/x/T.kt"), "w").write('val t = File(context.filesDir, "only-in-tests")\n')
PY
}
x="$WORK/f/ac_cloud-x/build.json"
edit() { python3 - "$x" "$1" <<'PY'
import json, sys
p, code = sys.argv[1], sys.argv[2]
d = json.load(open(p)); s = d["background_network"]["stores"]
exec(code)
json.dump(d, open(p, "w"), indent=1)
PY
}
expect() {  # expect <rule> <label>
    if python3 "$GUARD" "$WORK/f" >"$WORK/out" 2>&1; then bad "$2: the guard passed"
    elif grep -q "^FAIL $1 " "$WORK/out"; then ok "$2 ($1)"
    else bad "$2: failed without $1"; cat "$WORK/out"; fi
}

fixture; python3 "$GUARD" "$WORK/f" >"$WORK/out" 2>&1 && ok "the fixture passes" || { bad "the fixture fails"; cat "$WORK/out"; }

fixture; sed -i 's/public object FleetCacheStores/object FleetCacheStoresGone/' "$WORK/f/ab_cloud-libs-shared/libs/ui-nav-bars/src/androidMain/kotlin/com/diegonmarcos/superapp/fleetconfigs/FleetCacheData.kt"
expect S0 "the lib loses the declared-stores model"
fixture; sed -i 's/1L shl 20/1L shl 30/' "$WORK/f/ab_cloud-libs-shared/libs/ui-nav-bars/src/androidMain/kotlin/com/diegonmarcos/superapp/fleetconfigs/FleetCacheData.kt"
expect S0 "the undeclared threshold is no longer 1 MB"
fixture; sed -i 's/cache_stores  :/stores_gone   :/' "$WORK/f/ab_cloud-libs-shared/libs/ui-nav-bars/fleet-configs.gradle"
expect S0 "the build no longer bakes the stores"
fixture; edit 's[1]["id"] = "apks"';                         expect S1 "a store id declared twice"
fixture; edit 's[0]["id"] = "APK Cache"';                    expect S1 "a store id that is no slug"
fixture; edit 's[0]["path"] = "/data/data/x/cache/apks"';    expect S1 "an absolute path"
fixture; edit 's[0]["path"] = "cache/../../etc"';            expect S1 "a path that climbs out"
fixture; edit 's[0]["what"] = ""';                           expect S1 "a store that does not say what it holds"
fixture; edit 'del s[0]["refetch_cost"]';                    expect S1 "a store with no refetch cost"
fixture; edit 's[0]["invalidation"] = " "';                  expect S1 "a store with no invalidation rule"
fixture; edit 's[0]["survives_update"] = "yes"';             expect S1 "survives_update that is not a boolean"
fixture; edit 'd["background_network"]["stores"] = []';      expect S2 "a required app with an empty list"
fixture; edit 'del d["background_network"]';                 expect S2 "a required app that declares nothing"
fixture; edit 'del s[0]';                                    expect S3 "a folder the sources name (cache/apks) left undeclared"
fixture; edit 'del s[1]';                                    expect S3 "a database the sources name left undeclared"
fixture; edit 'del s[2]';                                    expect S3 "a getDir folder left undeclared"
fixture; printf 'val e = File(ctx.noBackupFilesDir, "secrets")\n' >> "$WORK/f/ac_cloud-x/app/src/main/kotlin/x/Stores.kt"
expect S3 "a new no_backup folder in the sources"
fixture; printf 'val f = context.getExternalFilesDir("mirrors")\n' >> "$WORK/f/ac_cloud-x/app/src/main/kotlin/x/Stores.kt"
expect S3 "a new external files folder in the sources"
fixture; python3 - "$WORK/f/1_cicd/src/data/cache-stores.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d["order"].append("ac_cloud-nowhere"); json.dump(d, open(sys.argv[1], "w"))
PY
expect S4 "the rollout order names an app that does not exist"

echo "cache-stores-guard.test: $pass ok, $fail failure(s)"
[ "$fail" -eq 0 ]
