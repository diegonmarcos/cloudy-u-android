#!/usr/bin/env bash
# data-sources-guard.test -- #2264: cloud-android-data-sources-guard.py is GREEN on the real tree and RED, naming the rule, on each planted
# defect (the mutants): the sheet drops the section (DS0), an app loses its entry or is keyed by another package (DS1), an app that reads
# repo-backed data declares none (DS2), a repository that does not exist or a false visibility (DS3), a source without a role (DS4),
# content or a credential in the served file, or the dataset no longer served (DS5), an empty list with no reviewed reason or a reason beside
# a non-empty list (DS6).
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-data-sources-guard.py"
[ -f "$GUARD" ] || { echo "ERROR missing $GUARD"; exit 1; }
export PYTHONDONTWRITEBYTECODE=1
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
T="$WORK/t"
BN=ab_cloud-libs-shared/libs/bottomnav/src/androidMain
DECL=data/fleet/data-sources.json
VIEW=$BN/kotlin/com/diegonmarcos/superapp/bottomnav/AppProfileView.kt
ME=ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/ProfileTabs.kt
TASKS=ac_cloud-tasks/app/src/commonMain/kotlin/com/diegonmarcos/cloudagenda/data/BacklogData.kt

out="$(python3 -I "$GUARD" "$ROOT" 2>&1)"; rc=$?
if [ "$rc" -eq 0 ]; then ok "the real tree passes"; else fail "the real tree is red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL | head; fi

fresh() {
    rm -rf "$T"
    for f in "$DECL" "$VIEW" "$ME" "$TASKS" ac_cloud-tasks/build.json data/fleet/manifest.json ab_cloud-libs-shared/libs/repos/repos-github.sot.json; do
        mkdir -p "$T/$(dirname "$f")"; cp "$ROOT/$f" "$T/$f"
    done
}
edit() {  # python statement over the declaration `d`
    python3 -I -c "import json,sys; p=sys.argv[1]; d=json.load(open(p)); a=d['apps']; t=a['com.diegonmarcos.cloudagenda']; $1; json.dump(d,open(p,'w'))" "$T/$DECL"
}
expect_red() {  # name rule
    local o rc; o="$(python3 -I "$GUARD" "$T" 2>&1)"; rc=$?
    if [ "$rc" -ne 0 ] && grep -q "FAIL $2" <<<"$o"; then ok "$1 -> red ($2)"; else fail "$1 was not red on $2 (rc=$rc)"; printf '%s\n' "$o" | head -3; fi
}
fresh; o="$(python3 -I "$GUARD" "$T" 2>&1)"; [ $? -eq 0 ] && ok "the synthetic fleet is green" || { fail "the synthetic fleet is red"; printf '%s\n' "$o" | head -3; }
fresh; sed -i 's/DataSourcesSection(source/Nothing(source/' "$T/$VIEW"; expect_red "the sheet drops Data sources" DS0
fresh; sed -i 's/DataSourcesSection(Modifier/Nothing(Modifier/' "$T/$ME"; expect_red "Cloud Me's Profile drops Data sources" DS0
fresh; edit "del a['com.diegonmarcos.cloudagenda']"; expect_red "an app without an entry" DS1
fresh; edit "a['com.x.other']=a.pop('com.diegonmarcos.cloudagenda')"; expect_red "an entry keyed by another package" DS1
fresh; edit "t['data_sources']=[]"; expect_red "an app reading a repository declares none" DS2
fresh; edit "t['data_sources'][0]['repo']='no-such-repo'"; expect_red "a repository that does not exist" DS3
fresh; edit "t['data_sources'][0]['visibility']='public'"; expect_red "a private repository declared public" DS3
fresh; edit "t['data_sources'][0]['role']=''"; expect_red "a source without a role" DS4
fresh; edit "t['data_sources'][0]['content']='file body'"; expect_red "repository content in the served file" DS5
fresh; edit "t['data_sources'][0]['data']='token=abc'"; expect_red "a credential shape in the served file" DS5
fresh; edit "d.pop('schemaVersion')"; expect_red "the served file without a schemaVersion" DS5
fresh; sed -i '/"data-sources":/d' "$T/data/fleet/manifest.json"; expect_red "the dataset is no longer served" DS5
fresh; edit "v=a['com.diegonmarcos.cloudvault']; v.pop('none_reason')"; expect_red "an empty list without a reason" DS6
fresh; edit "a['com.diegonmarcos.cloudvault']['none_reason']='  '"; expect_red "an empty list with a blank reason" DS6
fresh; edit "t['none_reason']='reads nothing'"; expect_red "a reason beside declared sources" DS6

if [ "$FAILURES" -eq 0 ]; then echo "data-sources guard test: all green, every mutation proven red"; else echo "$FAILURES failure(s)"; exit 1; fi
