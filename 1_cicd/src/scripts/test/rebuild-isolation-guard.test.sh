#!/usr/bin/env bash
# #870 rebuild-isolation guard: proves it goes red on each way isolation can break,
# then holds the real tree + every rebuild-scenarios.json scenario to it.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
G="$ROOT/1_cicd/src/scripts/cloud-android-rebuild-isolation-guard.py"
SC="$ROOT/1_cicd/src/data/rebuild-scenarios.json"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
cd "$ROOT"

mut() {  # mut <dir> <workflow> <extra path line>: add a watched path to a copy of the source workflows
    cp -r 1_cicd/src/cicd/. "$1/"
    python3 - "$1/$2" "$3" <<'PY'
import sys
p, extra = sys.argv[1:3]
t = open(p).read()
t = t.replace("      # ── end MANAGED-PATHS-HEADER ──\n", "      # ── end MANAGED-PATHS-HEADER ──\n      - \"%s\"\n" % extra, 1)
open(p, "w").write(t)
PY
}
red() {  # red <label> <workflow> <path> <guard args...>
    local label="$1" wf="$2" extra="$3"; shift 3
    local d; d="$(mktemp -d)"; mut "$d" "$wf" "$extra"
    if python3 "$G" --wf "$d" "$@" >/dev/null 2>&1; then fail "$label stayed green"; else ok "$label goes red"; fi
    rm -rf "$d"
}
red "an app watching an engine lib (drive -> libs/gh)"            ship-cloud-drive.yml  "ab_cloud-libs-shared/libs/gh/**"            static
red "an app watching a shared manifest"                           ship-cloud-news.yml   "aa_cloud-superapp/data/constellation-fleet.json" static
red "an app watching a static lib it does not compile"            ship-cloud-news.yml   "ab_cloud-libs-shared/libs/ui-kit/**"        static
red "an app watching another app's dir"                           ship-cloud-news.yml   "ac_cloud-mail/**"                           static
red "predicted rebuild of an app that owns no changed path (another app's dir edit fans to ship-cloud-myterminal.yml)" ship-cloud-myterminal.yml "ab_cloud-terminal-store/**" --files ab_cloud-terminal-store/x.kt

# #2216 a hand-written wasm page compiles exactly web.json::libs through fleet-ui (page_closure): it may watch no lib outside that
# closure, and it must watch every lib inside it. #2456 no page workflow is left in the tree, so the page under test is a fixture over a web root that is.
PAGE="1_cicd/src/scripts/test/fixtures/rebuild-isolation-page.yml"
page() {  # page <label> <python edit of the workflow text t> <expect: red|green>
    local d; d="$(mktemp -d)"; cp -r 1_cicd/src/cicd/. "$d/"; cp "$PAGE" "$d/ship-cloud-vault-wasm.yml"
    python3 - "$d/ship-cloud-vault-wasm.yml" "$2" <<'PY'
import sys
p, code = sys.argv[1:3]; t = open(p).read(); exec(code); open(p, "w").write(t)
PY
    if python3 "$G" --wf "$d" static >/dev/null 2>&1; then r=green; else r=red; fi
    [ "$r" = "$3" ] && ok "$1 is $3" || fail "$1 is $r, want $3"
    rm -rf "$d"
}
grep -q '"ab_cloud-libs-shared/libs/updater/src/commonMain/\*\*"' "$PAGE" || fail "the page fixture no longer watches a web.json lib to mutate"
page "a page watching a lib outside its fleet-ui closure (perms)" 't = t.replace("    paths:\n", "    paths:\n      - \"ab_cloud-libs-shared/libs/perms/src/commonMain/**\"\n", 1)' red
page "a page that stops watching a lib of its closure (updater)" 't = "\n".join(l for l in t.split("\n") if "libs/updater/src/commonMain" not in l)' red
page "a page watching a closure lib its APK does not compile (updater)" 'pass' green
python3 - <<'PY' && ok "the page closure is web.json::libs, read through fleet-ui's declaration" || fail "page_closure does not follow fleet-ui"
import importlib.util, json, os
spec = importlib.util.spec_from_file_location("g", "1_cicd/src/scripts/cloud-android-rebuild-isolation-guard.py"); g = importlib.util.module_from_spec(spec); spec.loader.exec_module(g)
root = os.getcwd()
want = set(json.load(open("ab_cloud-libs-shared/web/web.json"))["libs"])
assert g.page_closure(root, "ac_cloud-vault/web") == want, g.page_closure(root, "ac_cloud-vault/web")
assert g.page_closure(root, "ac_cloud-shopping") is None
PY

# #1783: the manifest rule is enforced where the manifest lies inside a watched lib dir
# #1566 made fleet-config.json a served private dataset, so no manifest is tracked inside libs/ any more; the rule is
# proven against a scratch index that tracks one (info-only, empty blob), never against a file in the real tree.
FCJ=ab_cloud-libs-shared/libs/fleetconfig-model/src/main/assets/fleet-config.json
IDX="$(mktemp)"; cp "$(git rev-parse --git-path index)" "$IDX"
GIT_INDEX_FILE="$IDX" git update-index --add --info-only --cacheinfo 100644,e69de29bb2d1d6434b8b29ae775ad8c2e48c5391,"$FCJ"
d="$(mktemp -d)"; cp -r 1_cicd/src/cicd/. "$d/"
grep -q 'fleet-config.json"' "$d/ship-cloud-news.yml" || fail "ship-cloud-news.yml carries no fleet-config.json exclusion to mutate"
sed -i '/"!ab_cloud-libs-shared\/libs\/fleetconfig-model\/src\/main\/assets\/fleet-config.json"/d' "$d/ship-cloud-news.yml"
if grep -q "shared manifest .*fleet-config.json starts this app" <<<"$(GIT_INDEX_FILE="$IDX" python3 "$G" --wf "$d" static 2>&1 || true)"; then ok "an app whose push filter lost the fleet-config.json exclusion goes red"; else fail "dropping the fleet-config.json exclusion stayed green (the manifest rule is not enforced)"; fi
rm -rf "$d"
d="$(mktemp -d)"; mut "$d" ship-cloud-superapp.yml "ab_cloud-libs-shared/libs/fleetconfig-model/src/main/assets/fleet-config.json"
if grep -q "starts this app" <<<"$(GIT_INDEX_FILE="$IDX" python3 "$G" --wf "$d" static 2>&1 || true)"; then fail "a planner (SuperApp) watching the manifest was flagged"; else ok "the planners named in manifest_watchers may watch the manifest"; fi
rm -rf "$d"; rm -f "$IDX"

# a static lib must never be predicted as a lib APK, nor a lib change rebuild another lib
d="$(mktemp -d)"; cp -r 1_cicd/src/cicd/. "$d/"
cp ab_cloud-libs-shared/lib-apks/build.json "$d/.bj" 2>/dev/null
if python3 "$G" --wf "$d" --files ab_cloud-libs-shared/libs/news/src/main/java/x.kt >/dev/null; then ok "an engine lib change is isolated on the real tree"; else fail "an engine lib change violates isolation"; fi
rm -rf "$d"

out="$(python3 "$G" --files ab_cloud-libs-shared/libs/news/src/main/java/x.kt)"
grep -q "0 app(s)  | 1 lib APK(s) news" <<<"$out" || grep -Eq "predicted: 0 app\(s\) *\| 1 lib APK\(s\) news" <<<"$out" \
    && ok "libs/news -> exactly one lib APK, no app" || fail "libs/news did not predict exactly 'news' and no app: $out"
out="$(python3 "$G" --files ab_cloud-libs-shared/libs/account/src/main/java/x.kt)"
grep -Eq "predicted: 3 app\(s\) ac_cloud-c3-webserver ac_cloud-me aa_cloud-superapp *\| 0 lib APK" <<<"$out" \
    && ok "libs/account (static) -> every app that compiles it (the C3 WebServer since #1845, Cloud Me since #2091, the SuperApp since #2159 as the account door host; Cloud Account was retired), no lib APK" || fail "libs/account prediction wrong: $out"

python3 "$G" static && ok "the real workflows hold the static ownership rule" || fail "the real workflows watch something their app does not own"
python3 "$G" --scenarios "$SC" >/dev/null && ok "every rebuild scenario is isolated" || fail "a rebuild scenario violates isolation"
python3 "$ROOT/1_cicd/src/scripts/cloud-android-lib-apks-engines.py" check "$ROOT" && ok "lib_apks.exclude matches the engine discovery" || fail "lib_apks.exclude out of date: run build.sh workflow"

echo
[ "$FAILURES" -eq 0 ] && { echo "== RESULT(#870 rebuild isolation): held =="; exit 0; }
echo "== RESULT(#870 rebuild isolation): $FAILURES check(s) failed =="; exit 1
