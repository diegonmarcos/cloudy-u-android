#!/usr/bin/env bash
# web-shared-guard.test (#2203): green on a conforming synthetic app, red naming H1..H4 on each break.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-web-shared-guard.py"
export PYTHONDONTWRITEBYTECODE=1
F=0; ok(){ printf 'ok     %s\n' "$1"; }; bad(){ printf 'FAIL   %s\n' "$1"; F=$((F+1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT; T="$W/t"; A="$T/ac_cloud-fix"; K="$A/app/src/main/java/p"
stage() {
  rm -rf "$T"; mkdir -p "$K" "$A/data" "$A/web"
  printf 'package p\nimport androidx.compose.runtime.Composable\nobject Pure { fun one() = Other.two() }\nobject Other { fun two() = 2 }\n' > "$K/Pure.kt"
  printf 'package p\nobject Droid { fun x() = 1 }\n' > "$K/Droid.kt"
  echo '{"root":"app/src/main/java/p","count":1,"files":["Pure.kt"]}' > "$A/data/web_shared.json"
  echo 'val x = 1' > "$A/web/build.gradle.kts"
}
expect() { local out; out="$(python3 "$GUARD" "$T")"; [[ $? -ne 0 && "$out" == *"$1"* ]] && ok "$2" || bad "$2 not caught: $out"; }
stage; python3 "$GUARD" "$T" >/dev/null && ok "conforming app passes" || bad "conforming app is red"
stage; printf 'package p\nimport com.diegonmarcos.superapp.updater.report.PhoneStoreReport\nimport com.diegonmarcos.superapp.fleetxray.FleetXrayExport\nimport com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow\nobject Pure { fun one() = 1 }\n' > "$K/Pure.kt"; python3 "$GUARD" "$T" >/dev/null && ok "the shared libs (updater.report, fleetxray, navbartop, themebg, uiicons) may be imported" || bad "a shared lib import is refused"
stage; printf 'package p\nimport com.diegonmarcos.superapp.perms.PermsPlan\nobject Pure { fun one() = 1 }\n' > "$K/Pure.kt"; expect "H2 " "H2 an import of a lib the wasm root does not compile"
stage; echo '{"root":"app/src/main/java/p","count":2,"files":["Pure.kt"]}' > "$A/data/web_shared.json"; expect "H1 " "H1 count differs from the list"
stage; echo '{"root":"app/src/main/java/p","count":1,"files":["Gone.kt"]}' > "$A/data/web_shared.json"; expect "H1 " "H1 listed file missing"
stage; printf 'package p\nimport android.content.Context\nobject Pure { fun one() = 1 }\n' > "$K/Pure.kt"; expect "H2 " "H2 android import"
stage; printf 'package p\nobject Pure { fun one() = "%%d".format(1) }\n' > "$K/Pure.kt"; expect "H2 " "H2 String.format"
stage; printf 'package p\nobject Pure { fun one() = Droid.x() }\n' > "$K/Pure.kt"; expect "H3 " "H3 dependency outside the list"
stage; echo 'val s = "Droid.kt"' > "$A/web/build.gradle.kts"; expect "H4 " "H4 gradle names an unlisted file"
[ "$F" -eq 0 ] && { echo "all ok"; exit 0; } || exit 1
