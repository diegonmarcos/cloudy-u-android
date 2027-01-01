#!/usr/bin/env bash
# #1566 The APIs and Cost declarations (endpoint and store names) are fleet-private tier-2 datasets served by Cloud Account: never an APK asset.
#   S1 no apis.json / cost.json under src/main/assets/ai     S2 AiData maps both to fleet/superintel-apis and fleet/superintel-cost through FleetData
#   S3 not served = a labelled page / no key, never a crash (blank text is checked before parsing)
#   S4 #2159/#2217 the key source is the SuperApp's account door: no main source names the retired Cloud Account door, and the
#      test declarations (fixtures apis.json, cost.json) name com.diegonmarcos.superapp.accountdata as the served ones do
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
check() { local a="$1" K="$1/app/src/main/java/com/diegonmarcos/cloudsuperintel" CM="$1/app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel"
  for f in apis cost; do [ -e "$a/app/src/main/assets/ai/$f.json" ] && echo "S1 $f.json is an APK asset again"; done
  grep -q '"ai/apis.json" to "fleet/superintel-apis"' "$K/AiData.kt" || echo "S2 apis is not mapped to fleet/superintel-apis"
  grep -q '"ai/cost.json" to "fleet/superintel-cost"' "$K/AiData.kt" || echo "S2 cost is not mapped to fleet/superintel-cost"
  grep -q 'FleetData.get(ctx, ds) { t -> t }' "$K/AiData.kt" || echo "S2 AiData does not read the private datasets through FleetData"
  grep -q 'if (it.isBlank()) NotServedPage()' "$CM/ui/AiScreens.kt" || echo "S3 the pages do not handle a not-served dataset"
  grep -q 'text.isBlank()' "$K/SiAiAndroid.kt" || echo "S3 OpenRouterKey.source does not handle a not-served declaration"
  grep -rlq 'cloudaccount\.accountdata' "$K" "$CM" && echo "S4 a main source names the retired Cloud Account door"
  for f in apis cost; do python3 -c 'import json,sys
def walk(v):
    if isinstance(v, dict): return ([v["authority"]] if isinstance(v.get("authority"), str) else []) + [a for x in v.values() for a in walk(x)]
    return [a for x in v for a in walk(x)] if isinstance(v, list) else []
a = walk(json.load(open(sys.argv[1])))
sys.exit(0 if a and all(x == "com.diegonmarcos.superapp.accountdata" for x in a) else 1)' "$a/test/fixtures/$f.json" || echo "S4 fixtures/$f.json does not name the SuperApp's accountdata door"; done
  return 0; }
FAIL=0
out="$(check "$APP")"; if [ -z "$out" ]; then echo "  PASS: apis and cost are served private datasets"; else echo "$out" | sed 's/^/  FAIL: /'; FAIL=1; fi
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mutant() { rm -rf "$T/m"; mkdir -p "$T/m"; cp -r "$APP/app" "$T/m/app"; mkdir -p "$T/m/test"; cp -r "$APP/test/fixtures" "$T/m/test/fixtures"; ( cd "$T/m" && eval "$2" )
  if check "$T/m" | grep -q "$3"; then echo "  PASS: mutant '$1' is red ($3)"; else echo "  FAIL: mutant '$1' stayed green"; FAIL=1; fi; }
mutant "the asset creeps back" 'echo "{}" > app/src/main/assets/ai/cost.json' "S1"
mutant "the mapping is dropped" "sed -i 's#\"ai/apis.json\" to \"fleet/superintel-apis\"##' app/src/main/java/com/diegonmarcos/cloudsuperintel/AiData.kt" "S2"
mutant "the retired door creeps back" "echo '// content://com.diegonmarcos.cloudaccount.accountdata' >> app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel/OpenRouterKey.kt" "S4 a main source"
mutant "a fixture keeps the retired door" "sed -i 's/superapp.accountdata/cloudaccount.accountdata/' test/fixtures/apis.json" "S4 fixtures/apis.json"
mutant "the blank guard is dropped" "sed -i 's/text.isBlank()/false/' app/src/main/java/com/diegonmarcos/cloudsuperintel/SiAiAndroid.kt" "S3"
[ "$FAIL" -eq 0 ] && echo "ALL GREEN" || { echo "RED"; exit 1; }
