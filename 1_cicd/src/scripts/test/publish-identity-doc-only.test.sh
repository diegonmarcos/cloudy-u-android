#!/usr/bin/env bash
# #1783 P3 + P1b: edits that cannot change an APK move no publish identity.
# A doc-only edit of the fleet manifest, a README, a test source set: 0 publishes. Another app's
# declaration in the manifest: 0 publishes for this app (its slice did not move). A real change: publishes.
# Drives the REAL cloud-android-source-identity.sh on a fixture git repo. bash, python3, git, jq; no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
SRC="$ROOT/1_cicd/src"
ID="$SRC/scripts/cloud-android-source-identity.sh"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
F="$W/fx"
MAN="ab_cloud-libs-shared/libs/fleetconfig-model/src/main/assets/fleet-config.json"
LIB="ab_cloud-libs-shared/libs"

mkdir -p "$F/1_cicd/src/data" "$F/1_cicd/src/scripts" "$F/1_cicd/src/cicd" "$F/ac_cloud-a" "$F/ac_cloud-b" "$F/ac_cloud-plan" \
         "$F/$LIB/fleetconfig-model/src/main/assets" "$F/$LIB/fleetconfig-model/src/test" "$F/$LIB/other/src/main/assets" "$F/$LIB/other/src/test" "$F/$LIB/other/src/main/java"
cp "$SRC/data/identity-exclusions.json" "$F/1_cicd/src/data/"
cp "$SRC/scripts/cloud-android-fleet-slice.py" "$F/1_cicd/src/scripts/"
echo "{\"manifest_watchers\": {\"$MAN\": [\"ac_cloud-plan\"]}}" > "$F/1_cicd/src/data/rebuild-isolation.json"
for a in a b plan; do echo '{}' > "$F/ac_cloud-$a/build.json"; echo "class X$a" > "$F/ac_cloud-$a/X.kt"; done
echo 'plugins { }' > "$F/$LIB/fleetconfig-model/build.gradle"; echo 'plugins { }' > "$F/$LIB/other/build.gradle"
echo 'class T' > "$F/$LIB/fleetconfig-model/src/test/T.kt"; echo 'class T' > "$F/$LIB/other/src/test/T.kt"
echo '# readme' > "$F/$LIB/other/README.md"; echo '# asset doc' > "$F/$LIB/other/src/main/assets/shipped.md"; echo 'class O' > "$F/$LIB/other/src/main/java/O.kt"
cat > "$F/$MAN" <<'J'
{"_doc":"d","schema_version":1,"contract":1,"classes":{"config":"c"},"migrate":["config"],"kinds":{"prefs":"p"},
 "stores":{"sa":{"kind":"prefs","class":"config","doc":"store a","used_by":["ac_cloud-a"]},"sb":{"kind":"prefs","class":"config","doc":"store b","used_by":["ac_cloud-b"]}},
 "bundle":{"_doc":"b","k":1},"resolve":{},
 "apps":{"a":{"package":"p.a","module":"ac_cloud-a","libs":[]},"b":{"package":"p.b","module":"ac_cloud-b","libs":[]},"plan":{"package":"p.plan","module":"ac_cloud-plan","libs":[]}},"libs":{}}
J
mkwf() {  # mkwf <app> <slug> [with-exclusion]
    { echo 'name: x'; echo 'env:'; echo "  WORK_DIR: ac_cloud-$1"; echo 'on:'; echo '  push:'; echo '    paths:'
      echo "      - \"ac_cloud-$1/**\""; echo "      - \"$LIB/fleetconfig-model/**\""; echo "      - \"$LIB/other/**\""
      [ -z "${2:-}" ] || echo "      - \"!$MAN\""; } > "$F/1_cicd/src/cicd/ship-cloud-$1.yml"
}
mkwf a ex; mkwf b ex; mkwf plan
git -C "$F" init -q . && git -C "$F" add -A && git -C "$F" -c user.email=t@t -c user.name=t commit -qm base
export CLOUD_ANDROID_ROOT="$F"
ident() { sh "$ID" compute "ac_cloud-$1" 2>/dev/null; }
snap() { A="$(ident a)"; B="$(ident b)"; P="$(ident plan)"; }
commit() { git -C "$F" add -A && git -C "$F" -c user.email=t@t -c user.name=t commit -qm "$1"; }
pubs() {  # pubs <label> <expected-count> ; compares to the last snap, then re-snaps
    local a="$A" b="$B" p="$P"; snap; local n=0
    [ "$a" = "$A" ] || n=$((n+1)); [ "$b" = "$B" ] || n=$((n+1)); [ "$p" = "$P" ] || n=$((n+1))
    if [ "$n" -eq "$2" ]; then ok "$1: $n publish(es)"; else fail "$1: expected $2 publish(es), got $n"; fi
}
snap
[ -n "$A" ] && [ "$A" != "$B" ] || fail "fixture: identities are empty or equal"

# manifest: doc-only edit (every doc / _doc string)
python3 - "$F/$MAN" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p))
d["_doc"] = "reworded"; d["stores"]["sa"]["doc"] = "reworded store a"; d["bundle"]["_doc"] = "x"
json.dump(d, open(p, "w"), indent=2)
PY
commit "manifest doc-only"; pubs "doc-only edit of the fleet manifest (doc + _doc keys, reformatted)" 0

# manifest: another app's declaration -> only the planner (whole manifest) moves
python3 - "$F/$MAN" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["stores"]["sb"]["keys"] = ["new_pref"]
json.dump(d, open(p, "w"), indent=2)
PY
commit "b declares a pref"; pubs "a new pref key in app b's store: b and the planner move, app a does not" 2

# manifest: a declaration for app a only
python3 - "$F/$MAN" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["stores"]["sa"]["keys"] = ["a_pref"]
json.dump(d, open(p, "w"), indent=2)
PY
commit "a declares a pref"; pubs "a new pref key in app a's store: a and the planner move" 2

# README and test sources in a shared lib
echo "more words" >> "$F/$LIB/other/README.md"; commit "readme"; pubs "README edit inside a shared lib" 0
echo "class T2" >> "$F/$LIB/other/src/test/T.kt"; echo "class T2" >> "$F/$LIB/fleetconfig-model/src/test/T.kt"; commit "tests"; pubs "test source edit inside shared libs" 0

# mutants: what can reach an APK must still publish
echo "changed" >> "$F/$LIB/other/src/main/assets/shipped.md"; commit "asset md"; pubs "M1 a .md under assets/ (ships in the APK) still publishes all 3" 3
echo "class O2" >> "$F/$LIB/other/src/main/java/O.kt"; commit "code"; pubs "M2 a lib code edit still publishes all 3" 3
echo "class XA2" >> "$F/ac_cloud-a/X.kt"; commit "app a"; pubs "M3 an app's own code edit publishes that app only" 1
python3 - "$F/$MAN" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["stores"]["sa"]["kind"] = "encrypted"
json.dump(d, open(p, "w"), indent=2)
PY
commit "a kind"; pubs "M4 a real (non-doc) field change in app a's store still publishes a and the planner" 2

# #1566 the manifest is a fleet-private dataset: untracked, materialised by CI. An unchanged one must not move any identity
# (reading it from git failed, and the failure line is a fresh timestamp: every app republished every run).
PRIV="fleet-private-data/fleet-config.json"
cp "$SRC/data/fleet-private-paths.json" "$F/1_cicd/src/data/"
mkdir -p "$F/fleet-private-data"; cp "$F/$MAN" "$F/$PRIV"; echo 'fleet-private-data/' > "$F/.gitignore"
git -C "$F" rm -q "$MAN"; commit "manifest goes private"; snap
pubs "private manifest, nothing changed" 0
[ -z "$(sh "$ID" compute ac_cloud-a 2>&1 >/dev/null)" ] && ok "private manifest: the slice identity does not fail" || fail "private manifest: the slice identity reports an error"
python3 - "$F/$PRIV" <<'EOF'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["stores"]["sa"]["keys"] = ["private_pref"]
json.dump(d, open(p, "w"), indent=2)
EOF
pubs "M5 a change in app a's store of the private manifest publishes a and the planner" 2
mv "${F:?}/${PRIV:?}" "${W:?}/held.json"
err="$(sh "$ID" compute ac_cloud-a 2>&1 >/dev/null)"
case "$err" in *fleet-config.json*"fleet slice identity failed"*) ok "a missing private manifest names the underlying error" ;; *) fail "missing private manifest, got: $err" ;; esac
pubs "M6 a missing private manifest still fails towards publishing" 3
mv "${W:?}/held.json" "${F:?}/${PRIV:?}"
# mutant: a slice that reads the manifest from git again must be caught
sed 's/^    private = materialised(root, manifest)$/    private = None/' "$SRC/scripts/cloud-android-fleet-slice.py" > "$F/1_cicd/src/scripts/cloud-android-fleet-slice.py"
snap; pubs "mutant caught: reading the private manifest from git moves every identity with nothing changed" 3

# ── the other baked datasets (fleet-private-paths.json::baked): the identity of exactly the apps that bake each one ──
git -C "$F" checkout -q HEAD -- . ; cp "$SRC/scripts/cloud-android-fleet-slice.py" "$F/1_cicd/src/scripts/"
NAV="$LIB/ui-nav-bars"
mkdir -p "$F/$NAV" "$F/ac_cloud-a/app" "$F/ac_cloud-b/app" "$F/ac_cloud-plan/src"
echo 'plugins { }' > "$F/$NAV/fleet-configs.gradle"
echo 'apply from: "$rootDir/../ab_cloud-libs-shared/libs/ai/ai-gateway.gradle"' > "$F/ac_cloud-a/app/build.gradle"
echo '// the address comes from libs/ai/ai-gateway.gradle' > "$F/ac_cloud-b/app/build.gradle"
echo '{"ai": "fleet-private-data/ai.json"}' > "$F/ac_cloud-plan/src/nav.json"
echo '{"configs_pages":{},"perms":{"needs":["p"]}}' > "$F/ac_cloud-b/build.json"
echo '{"configs_pages":{},"perms":{"needs":[]}}' > "$F/ac_cloud-plan/build.json"
echo '{"configs_pages":{},"perms":{"needs":["p"]}}' > "$F/ac_cloud-a/build.json"
for a in b plan; do echo "      - \"$NAV/**\"" >> "$F/1_cicd/src/cicd/ship-cloud-$a.yml"; done
echo '{"v":1}' > "$F/fleet-private-data/ai.json"; echo '{"v":1}' > "$F/fleet-private-data/perms-catalogue.json"
commit "bakers"; snap
movers() { local a="$A" b="$B" p="$P" m=""; snap; [ "$a" = "$A" ] || m="${m}a"; [ "$b" = "$B" ] || m="${m}b"; [ "$p" = "$P" ] || m="${m}p"
           if [ "$m" = "$2" ]; then ok "$1: moved [$m]"; else fail "$1: expected [$2], moved [$m]"; fi; }
movers "datasets unchanged" ""
echo '{"v":2}' > "$F/fleet-private-data/ai.json"; movers "P1 ai.json: the gradle applier and the nav.json reader, not the app that only names it in a comment" ap
echo '{"v":2}' > "$F/fleet-private-data/perms-catalogue.json"; movers "P2 perms-catalogue: links ui-nav-bars AND declares perms (a links none, plan needs none)" b
out="$(sh "$ID" explain ac_cloud-a 2>&1)"; case "$out" in *'"v"'*) fail "the dataset content is printed" ;; *private:ai*) ok "explain names the dataset, not its content" ;; *) fail "explain has no private:ai line" ;; esac
mv "${F:?}/fleet-private-data/ai.json" "${W:?}/held-ai.json"; movers "P3 a missing baked dataset fails towards publishing" ap
mv "${W:?}/held-ai.json" "${F:?}/fleet-private-data/ai.json"
# mutant: an identity without the dataset lines must be caught
cp "$F/1_cicd/src/data/fleet-private-paths.json" "${W:?}/map.json"
jq 'del(.baked)' "$W/map.json" > "$F/1_cicd/src/data/fleet-private-paths.json"; snap
echo '{"v":3}' > "$F/fleet-private-data/ai.json"; movers "mutant caught: without the baked map an ai.json change publishes nothing" ""
cp "${W:?}/map.json" "$F/1_cicd/src/data/fleet-private-paths.json"

# ── the gate: a moved fleet-private input is never handed to lib-usage (real gate and identity, stub decider and release) ──
mkdir -p "$W/gate" "$W/bin" "$W/rel" "$F/1_cicd/dist/scripts"
cp "$SRC/scripts/cloud-android-publish-gate.sh" "$ID" "$W/gate/"
printf 'print("skip: stub")\n' > "$W/gate/cloud-android-lib-usage.py"
printf 'cp "$2" "%s/"\n' "$W/rel" > "$F/1_cicd/dist/scripts/cloud-android-release-swap.sh"
cat > "$W/bin/gh" <<G
#!/bin/sh
case "\$1 \$2" in
  "release view") ls "$W/rel" ;;
  "release download") while [ \$# -gt 0 ]; do case "\$1" in --pattern) p="\$2" ;; --dir) d="\$2" ;; esac; shift; done; cp "$W/rel/\$p" "\$d/" ;;
esac
G
chmod +x "$W/bin/gh"
echo '{"configs_pages":{},"release":{"gh_release":{"asset_name":"a.apk"}}}' > "$F/ac_cloud-a/build.json"; commit "a releases"
: > "$W/rel/a.apk"; : > "$W/rel/a.apk.sha256"
gate() { env -u GITHUB_SHA -u GITHUB_REF -u GITHUB_OUTPUT -u GITHUB_EVENT_NAME PATH="$W/bin:$PATH" sh "${GATE:-$W/gate/cloud-android-publish-gate.sh}" "$1" ac_cloud-a 2>&1; }
want() { local o; o="$(gate check)"; case "$o" in *"skip=$2"*) ok "$1: skip=$2" ;; *) fail "$1: expected skip=$2, got: $o" ;; esac; }
gate stamp >/dev/null
grep -q '^private=[0-9a-f]\{64\}$' "$W/rel/a.apk.source" && ok "stamp records the private hash" || fail "no private= line in the sidecar"
want "G1 nothing changed" true
echo 'class More' >> "$F/ac_cloud-a/X.kt"; commit "public"; want "G2 only public source moved: lib-usage is consulted (stub says skip)" true
python3 - "$F/$PRIV" <<'EOF'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["stores"]["sa"]["keys"] = ["gate_pref"]
json.dump(d, open(p, "w"), indent=2)
EOF
want "G3 the app's private manifest slice moved: publish" false
gate stamp >/dev/null; want "G4 stamped again: unchanged" true
echo '{"v":4}' > "$F/fleet-private-data/ai.json"; want "G5 a baked dataset moved: publish" false
sed 's/^    if \[ "\$PRIVATE" != "\$prev_private" \]; then$/    if false; then/' "$W/gate/cloud-android-publish-gate.sh" > "$W/gate/mutant.sh"
GATE="$W/gate/mutant.sh" want "mutant caught: a gate that ignores the private hash skips the same change" true
sed -i '/^private=/d' "$W/rel/a.apk.source"; want "G6 a sidecar with no private hash is unknown: publish" false

# a GHCR-only leg is judged by its own sidecar, never the default leg's
leg() { env -u GITHUB_SHA -u GITHUB_REF -u GITHUB_OUTPUT -u GITHUB_EVENT_NAME LIB_USAGE_GATE=0 PATH="$W/bin:$PATH" sh "${GATE:-$W/gate/cloud-android-publish-gate.sh}" "$1" ac_cloud-a x86_64 ${2---ghcr-only} 2>&1; }
legwant() { local o; o="$(leg check "${3---ghcr-only}")"; case "$o" in *"skip=$2"*) ok "$1: skip=$2" ;; *) fail "$1: expected skip=$2, got: $o" ;; esac; }
gate stamp >/dev/null
legwant "L1 the default leg stamped first: the GHCR leg still publishes" false
legwant "mutant caught: a GHCR leg judged by the default leg's sidecar skips its push" true ""
leg stamp >/dev/null
[ -f "$W/rel/a.apk.x86_64.source" ] && ok "L2 the GHCR leg stamps a sidecar of its own" || fail "no a.apk.x86_64.source"
legwant "L3 its own sidecar, no release asset needed: unchanged" true
echo 'class Leg' >> "$F/ac_cloud-a/X.kt"; commit "leg"; gate stamp >/dev/null
legwant "L4 the source moved and only the default leg stamped: the GHCR leg publishes" false

echo
[ "$FAILURES" -eq 0 ] && { echo "== RESULT(#1783 doc-only publish identity): held =="; exit 0; }
echo "== RESULT(#1783 doc-only publish identity): $FAILURES check(s) failed =="; exit 1
