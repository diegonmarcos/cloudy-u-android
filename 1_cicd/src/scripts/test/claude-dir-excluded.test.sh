#!/usr/bin/env bash
# #2208: <app>/.claude/** is tooling config (the Claude SoT refreshes repo-scoped settings copies into app folders), not app source. A
# .claude-only change starts no ship and moves no publish identity; adding the generated `!<app>/.claude/**  # claude-excl` line moves
# none either; a real source change still does. Real generated workflows for the trigger half, a fixture git repo for the identity half.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
ID="$ROOT/1_cicd/src/scripts/cloud-android-source-identity.sh"
FG="$ROOT/1_cicd/src/scripts/cloud-android-fanout-budget-guard.py"
F=0; ok() { printf 'ok     %s\n' "$1"; }; fail() { printf 'FAIL   %s\n' "$1"; F=$((F + 1)); }
# trigger half: every generated ship workflow of an app excludes its .claude dir, and a .claude-only change starts 0 ships
miss=0; n=0
for w in "$ROOT"/1_cicd/src/cicd/ship-*.yml; do
  app="$(sed -n 's/^  WORK_DIR: \([^ ]*\)$/\1/p' "$w" | head -n1)"
  [ -n "$app" ] && [ -f "$ROOT/$app/build.json" ] || continue
  case "$w" in *-wasm.yml|*/ship-cloud-libs.yml|*/ship-cloud-keyboard-libs.yml) continue ;; esac
  n=$((n + 1))
  c="$(grep -c "^      - \"!$app/.claude/\*\*\"  # claude-excl$" "$w")"
  [ "$c" = 1 ] || { miss=$((miss + 1)); echo "       $(basename "$w"): no .claude exclusion"; }
done
[ "$n" -gt 0 ] && [ "$miss" -eq 0 ] && ok "all $n ship workflows of an app exclude <app>/.claude/**" || fail "$miss of $n ship workflows lack the .claude exclusion"
out="$(python3 "$FG" --files ac_cloud-vault/.claude/settings.json aa_cloud-superapp/.claude/settings.json 2>&1)"
grep -q "starts 0 app ship" <<< "$out" && ok "a .claude-only change starts 0 ships" || fail "a .claude-only change starts ships: $out"
out="$(python3 "$FG" --files ac_cloud-vault/app/src/main/Foo.kt 2>&1)"
grep -q "starts 1 app ship" <<< "$out" && ok "a real source change still starts its ship" || fail "a source change no longer starts its ship: $out"
# identity half, on a fixture
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
Fx="$W/fx"; WF="$Fx/1_cicd/src/cicd/ship-cloud-a.yml"
mkdir -p "$Fx/1_cicd/src/cicd" "$Fx/ac_cloud-a"
echo '{}' > "$Fx/ac_cloud-a/build.json"; echo 'class A' > "$Fx/ac_cloud-a/A.kt"
cat > "$WF" <<'Y'
name: x
env:
  WORK_DIR: ac_cloud-a
on:
  push:
    paths:
      - "ac_cloud-a/**"
jobs:
  build_and_publish:
    runs-on: ubuntu-latest
    steps:
      - run: echo build
Y
git -C "$Fx" init -q . && git -C "$Fx" add -A && git -C "$Fx" -c user.email=t@t -c user.name=t commit -qm base
export CLOUD_ANDROID_ROOT="$Fx"
ident() { sh "$ID" compute ac_cloud-a 2>/dev/null; }
commit() { git -C "$Fx" add -A && git -C "$Fx" -c user.email=t@t -c user.name=t commit -qm "$1"; }
sed -i 's|      - "ac_cloud-a/\*\*"|      - "ac_cloud-a/**"\n      - "!ac_cloud-a/.claude/**"  # claude-excl|' "$WF"; commit "generated exclusion line"
# (adding the line changes how the app tree is recorded once -- its children instead of one tree sha -- so the identity is taken after it)
BASE="$(ident)"; [ -n "$BASE" ] || fail "fixture: empty identity"
mkdir -p "$Fx/ac_cloud-a/.claude"; echo '{"a":1}' > "$Fx/ac_cloud-a/.claude/settings.json"; commit "claude settings"
[ "$(ident)" = "$BASE" ] && ok "a .claude-only change moves no identity" || fail "N2 a .claude change moved the identity"
echo '{"a":2}' > "$Fx/ac_cloud-a/.claude/settings.json"; commit "claude settings v2"
[ "$(ident)" = "$BASE" ] && ok "a second .claude refresh moves no identity" || fail "N3 a .claude refresh moved the identity"
echo 'class A2' > "$Fx/ac_cloud-a/A.kt"; commit "real source"
[ "$(ident)" != "$BASE" ] && ok "M1 a real source change still moves the identity" || fail "M1 a source change stayed hidden"
echo 'class A' > "$Fx/ac_cloud-a/A.kt"; commit "revert source"
sed -i 's/echo build$/echo build2/' "$WF"; commit "build step"
[ "$(ident)" != "$BASE" ] && ok "M2 a workflow edit outside the marked line still moves the identity" || fail "M2 a workflow edit stayed hidden"
[ "$F" -eq 0 ] && echo "all ok" || { echo "$F failure(s)"; exit 1; }
