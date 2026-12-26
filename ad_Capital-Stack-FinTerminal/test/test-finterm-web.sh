#!/usr/bin/env bash
# #2354 Capital-Stack-FinTerminal on the web, partial mode (#2351): the page the generated web root builds from the app's own commonMain.
#
# What this holds about the built page (CLOUD_WEB_DIST):
#  1. it is a page: index.html loads the app's script, and beside that script sit (at least) two real WebAssembly modules - the app's and skiko's;
#  2. it carries the document bundle of the generated web root;
#  3. its navigation is the declaration's: every section label of build.json::ui, and, while a screen is not in build.json::web.screens_on_web,
#     the words that list it as on the APK only;
#  4. it fits build.json::web.size_budget_mb and its JS glue names no Android.
#
# Then it plants each defect in a synthetic dist and requires the checks to go red, so a check that cannot fail does not count as a check. That
# part needs no build and always runs.
#
# The REAL dist exists only in the wasm job of ship-capital-stack-finterminal.yml, which sets CLOUD_WEB_REQUIRE_DIST=1 and CLOUD_WEB_DIST: there a
# missing dist is a FAILURE. Elsewhere the real-dist half SKIPS with its reason.
#
# Usage: ./test-finterm-web.sh   (static, no network)
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APPD="$(cd "$HERE/.." && pwd)"
DIST="${CLOUD_WEB_DIST:-}"
BUDGET_MB="$(jq -r '.web.size_budget_mb // empty' "$APPD/build.json")"
[ -n "$BUDGET_MB" ] || { echo "FAIL build.json::web.size_budget_mb is not declared"; exit 1; }

PASS=0; FAIL=0
ok()  { PASS=$((PASS + 1)); echo "PASS  $1"; }
bad() { FAIL=$((FAIL + 1)); echo "FAIL  $1"; }

# the strings the page must hold: the section labels of the declaration, and the listing of what is not on the web yet
want_strings() {
  jq -r '.ui.sections[].label' "$APPD/build.json"
  if [ "$(jq '[.ui.sections[].id] - .web.screens_on_web | length' "$APPD/build.json")" -gt 0 ]; then
    printf '%s\n' "on the APK only" web_apk_only web_nav_
  fi
}

# check <dist-dir>  → prints one FAIL line per broken property, returns #fails
check() {
  local dist="$1" n=0 w nw=0 t text js kb
  [ -f "$dist/index.html" ] || { echo "FAIL  index.html is missing"; n=$((n + 1)); }
  grep -q 'capital-stack-finterminal\.js' "$dist/index.html" 2>/dev/null || { echo "FAIL  index.html does not load capital-stack-finterminal.js"; n=$((n + 1)); }
  [ -s "$dist/capital-stack-finterminal.js" ] || { echo "FAIL  capital-stack-finterminal.js is missing or empty"; n=$((n + 1)); }
  for w in "$dist"/*.wasm; do
    [ -s "$w" ] || continue
    if [ "$(head -c 4 "$w" | od -An -tx1 | tr -d ' \n')" = "0061736d" ]; then nw=$((nw + 1))
    else echo "FAIL  $(basename "$w") is not a WebAssembly module (no \\0asm magic)"; n=$((n + 1)); fi
  done
  [ "$nw" -ge 2 ] || { echo "FAIL  $nw WebAssembly module(s); the page needs its own and skiko's"; n=$((n + 1)); }
  find "$dist/composeResources" -name app-bundle.json 2>/dev/null | grep -q . \
    || { echo "FAIL  composeResources/ carries no app-bundle.json"; n=$((n + 1)); }
  # Kotlin/Wasm keeps string literals in the module's data (one or two bytes a character), not in the JS glue: drop the zero bytes and look in both
  text="$(mktemp)"; cat "$dist"/*.wasm "$dist/capital-stack-finterminal.js" 2>/dev/null | tr -d '\000' > "$text"
  while IFS= read -r t; do
    grep -qaF -- "$t" "$text" || { echo "FAIL  the navigation string '$t' is in neither the wasm modules nor the glue"; n=$((n + 1)); }
  done < <(want_strings)
  rm -f "$text"
  kb="$(du -sk "$dist" | cut -f1)"
  [ "$kb" -le $((BUDGET_MB * 1024)) ] || { echo "FAIL  dist is ${kb} KB, over the ${BUDGET_MB} MB budget"; n=$((n + 1)); }
  for js in "$dist"/capital-stack-finterminal*.js "$dist"/capital-stack-finterminal*.mjs; do
    [ -f "$js" ] || continue
    if grep -qE '(^|[^A-Za-z0-9_])android\.[A-Za-z]|androidx\.(activity|fragment|core|lifecycle|navigation|appcompat)' "$js"; then
      echo "FAIL  $(basename "$js") names android: $(grep -oE '.{0,20}(android\.[A-Za-z]|androidx\.(activity|fragment|core|lifecycle|navigation|appcompat)).{0,20}' "$js" | head -1)"; n=$((n + 1))
    fi
  done
  [ "$n" -eq 0 ] && echo "PASS  dist is a page, carries the declared navigation, fits ${BUDGET_MB} MB, names no android"
  return "$n"
}

# ── the real dist ────────────────────────────────────────────────────────────
if [ -n "$DIST" ] && [ -d "$DIST" ]; then
  out="$(check "$DIST")"; rc=$?
  printf '%s\n' "$out" | sed 's/^/  /'
  [ "$rc" -eq 0 ] && ok "the built dist holds ($DIST)" || bad "the built dist is red"
elif [ "${CLOUD_WEB_REQUIRE_DIST:-}" = "1" ]; then
  bad "CLOUD_WEB_REQUIRE_DIST=1 but CLOUD_WEB_DIST '$DIST' does not exist — the wasm build produced nothing"
else
  echo "SKIP  built dist: CLOUD_WEB_DIST is not set (the wasm job of ship-capital-stack-finterminal.yml sets it and CLOUD_WEB_REQUIRE_DIST=1)"
fi

# ── the checks can fail: plant each defect in a synthetic dist ───────────────
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
stage() {
  rm -rf "$W/d"; mkdir -p "$W/d/composeResources/r/files"
  printf '<html><script src="capital-stack-finterminal.js"></script></html>' > "$W/d/index.html"
  printf 'var app = "androidx.compose.ui.window";' > "$W/d/capital-stack-finterminal.js"
  printf '\0asm\1\0\0\0' > "$W/d/aaaa1111.wasm"; { printf '\0asm\1\0\0\0'; want_strings; } > "$W/d/bbbb2222.wasm"
  echo '{}' > "$W/d/composeResources/r/files/app-bundle.json"
}
mutant() {  # mutant <label> <shell-edit-of-$W/d> <expected-substring>
  stage
  eval "$2"
  local out; out="$(check "$W/d")"; local rc=$?
  if [ "$rc" -ne 0 ] && grep -qF -- "$3" <<<"$out"; then ok "$1 goes red ($3)"
  else bad "$1 stayed green or named the wrong thing (rc=$rc)"; printf '%s\n' "$out" | sed 's/^/    /'; fi
}
stage
out="$(check "$W/d")"; rc=$?
[ "$rc" -eq 0 ] && ok "the unbroken synthetic dist is green (Compose's androidx.compose.* names included)" || { bad "the unbroken synthetic dist is red"; printf '%s\n' "$out" | sed 's/^/    /'; }
mutant "no index.html"                  'rm "$W/d/index.html"'                                            "index.html is missing"
mutant "index.html forgets the script"  'printf "<html></html>" > "$W/d/index.html"'                      "does not load capital-stack-finterminal.js"
mutant "no script"                      'rm "$W/d/capital-stack-finterminal.js"'                                        "capital-stack-finterminal.js is missing"
mutant "only one wasm module"           'rm "$W/d/bbbb2222.wasm"'                                         "1 WebAssembly module(s)"
mutant "a wasm that is not wasm"        'printf "<html>404</html>" > "$W/d/bbbb2222.wasm"'                "not a WebAssembly module"
mutant "no document bundle"             'rm "$W/d/composeResources/r/files/app-bundle.json"'              "no app-bundle.json"
mutant "no navigation in the page"      'printf "\0asm\1\0\0\0" > "$W/d/bbbb2222.wasm"'                   "the navigation string 'MARKZ'"
mutant "screens not on the web unlisted" '{ printf "\0asm\1\0\0\0"; jq -r ".ui.sections[].label" "$APPD/build.json"; } > "$W/d/bbbb2222.wasm"' "the navigation string 'on the APK only'"
mutant "over the size budget"           'head -c $(( (BUDGET_MB + 1) * 1048576 )) /dev/zero > "$W/d/capital-stack-finterminal.js.map"' "over the ${BUDGET_MB} MB budget"
mutant "android.* in the glue"          'printf "var c = \"android.content.Context\";" > "$W/d/capital-stack-finterminal.js"' "capital-stack-finterminal.js names android"
mutant "androidx.fragment in the glue"  'printf "var c = \"androidx.fragment.app.Fragment\";" > "$W/d/capital-stack-finterminal.js"' "capital-stack-finterminal.js names android"

echo "$PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
