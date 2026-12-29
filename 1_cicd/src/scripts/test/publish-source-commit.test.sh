#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ every published <asset>.source names the git commit it was built ║
# ║ from — a full 40-hex sha that exists in this repository          ║
# ╚══════════════════════════════════════════════════════════════════╝
#
# The release sidecar held one line: the publish gate's INPUT identity, a
# content digest. It answers "did the inputs move?" and nothing else, so no
# published APK could say which commit it came from. The gate now stamps two
# lines — identity, then the commit the APK's versionName baked (#826:
# ${GITHUB_SHA:-$(git rev-parse HEAD)}) — and refuses to upload a
# sidecar whose line 2 is not a 40-hex commit in this repository. `check`
# still compares line 1 only, so skipping unchanged builds is untouched.
#
#   V  verify-source, both polarities, on real fixture files
#   S  stamp writes identity + HEAD and runs verify-source before uploading;
#      check reads line 1 only
#   M  each property, broken on a copy of the gate, turns red — and the copy
#      is verified to differ before the result counts
#
# Needs git and sh only: no gh, no network.
set -uo pipefail
cd "$(dirname "$0")/../../../.."
ROOT="$PWD"
GATE=1_cicd/src/scripts/cloud-android-publish-gate.sh
[ -f "$GATE" ] || { echo "ERROR missing $GATE — unrun, not passing"; exit 1; }

pass=0; fail=0
ok()  { pass=$((pass+1)); echo "  ok    $*"; }
bad() { fail=$((fail+1)); echo "  FAIL  $*"; }

TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
HEAD_SHA="$(git rev-parse HEAD)"
IDENT="$(printf 'x' | sha256sum | cut -d' ' -f1)"   # 64 hex, the shape of the real identity
mk() { local n="$1"; shift; printf '%s\n' "$@" > "$TMP/$n"; printf '%s' "$TMP/$n"; }

GOOD="$(mk good "$IDENT" "$HEAD_SHA")"
LEGACY="$(mk legacy "$IDENT")"
DIGEST="$(mk digest "$IDENT" "$IDENT")"
SHORT="$(mk short "$IDENT" "${HEAD_SHA:0:39}")"
GHOST="$(mk ghost "$IDENT" "0123456789abcdef0123456789abcdef01234567")"
UPPER="$(mk upper "$IDENT" "$(printf '%s' "$HEAD_SHA" | tr a-f A-F)")"

# verify <gate> <file> → exit code, never through a pipe
verify() { CLOUD_ANDROID_ROOT="$ROOT" sh "$1" verify-source "$2" >/dev/null 2>&1; }

# v_all <gate>: 0 when every polarity holds
v_all() {
    local g="$1" r=0
    verify "$g" "$GOOD"   || r=1
    verify "$g" "$LEGACY" && r=1
    verify "$g" "$DIGEST" && r=1
    verify "$g" "$SHORT"  && r=1
    verify "$g" "$GHOST"  && r=1
    verify "$g" "$UPPER"  && r=1
    return $r
}
# the script's CODE, comment lines stripped
_code() { grep -vE '^[[:space:]]*#' "$1"; }
s_stamp() {
    [ "$(_code "$1" | grep -cF 'COMMIT="${GITHUB_SHA:-$(git -C "$ROOT" rev-parse HEAD)}"')" -eq 1 ] &&
    [ "$(_code "$1" | grep -cF "printf '%s\n%s\n' \"\$IDENTITY\" \"\$COMMIT\" > \"\$tmp/\$ASSET.source\"")" -eq 1 ] &&
    [ "$(_code "$1" | grep -cF 'if ! _verify_source "$tmp/$ASSET.source"; then')" -eq 1 ]
}
s_check() {
    [ "$(_code "$1" | grep -cF 'prev="$(head -n 1 "$tmp/$ASSET.source" | tr -d')" -eq 1 ]
}

echo "── V verify-source ──"
verify "$GATE" "$GOOD"   && ok "identity + HEAD's 40-hex sha accepted"         || bad "a real commit was refused"
verify "$GATE" "$LEGACY" && bad "a one-line (digest-only) sidecar passed"        || ok "digest-only legacy sidecar refused"
verify "$GATE" "$DIGEST" && bad "a 64-hex content digest passed as a commit"     || ok "content digest on line 2 refused"
verify "$GATE" "$SHORT"  && bad "a 39-hex abbreviation passed"                   || ok "abbreviated sha refused"
verify "$GATE" "$GHOST"  && bad "a 40-hex sha that is no commit here passed"     || ok "40-hex non-commit refused"
verify "$GATE" "$UPPER"  && bad "an uppercase sha passed"                         || ok "non-canonical (uppercase) sha refused"

echo "── S stamp/check wiring ──"
s_stamp "$GATE" && ok "stamp writes identity + the baked commit (GITHUB_SHA, else HEAD) and verifies before upload" || bad "stamp can upload a sidecar naming no commit"
s_check "$GATE" && ok "check compares line 1 only" || bad "check compares the commit too — every push would republish"
cmp -s <(sed 1d 1_cicd/dist/scripts/cloud-android-publish-gate.sh) "$GATE" \
    && ok "dist mirror equals source" || bad "dist/scripts copy drifted from the source the CI runs"

echo "── C compile_seconds (#2121: line 3 of the sidecar, shown as the Store's Compiling time) ──"
s_compile() {
    [ "$(_code "$1" | grep -cF "printf 'compile_seconds=%s\n' \"\$_secs\" >> \"\$tmp/\$ASSET.source\"")" -eq 1 ] &&
    [ "$(_code "$1" | grep -cF 'actions/runs/${GITHUB_RUN_ID:-0}')" -eq 1 ]
}
s_compile "$GATE" && ok "stamp appends compile_seconds from the Actions run start, after line 2" || bad "stamp does not record the compile time"
_cs() { sed -n '/^compile_seconds()/,/^}/p' "$GATE" > "$TMP/cs.sh"; sh -c ". $TMP/cs.sh; compile_seconds \"\$1\" \"\$2\"" _ "$1" "$2"; }
T0="$(date -u -d 2026-12-15T10:00:00Z +%s)"
[ "$(_cs 2026-12-15T10:00:00Z $((T0+754)))" = "754" ] && ok "12m34s run = 754" || bad "duration wrong"
[ -z "$(_cs garbage $T0)" ] && ok "unparseable start = no line" || bad "garbage start gave a number"
[ -z "$(_cs '' $T0)" ] && ok "empty start = no line" || bad "empty start gave a number"
[ -z "$(_cs 2026-12-15T10:00:00Z $((T0-5)))" ] && ok "start in the future = no line" || bad "negative duration written"
verify "$GATE" "$(mk three "$IDENT" "$HEAD_SHA" "compile_seconds=754")" && ok "a 3-line sidecar still passes verify-source (line 2 only)" || bad "line 3 broke verify-source"
mut_c() { local copy="$TMP/gate-c.sh"; sed -E 's/compile_seconds=%s/x=%s/' "$GATE" > "$copy"; cmp -s "$GATE" "$copy" && { bad "MUT compile: did not apply"; return; }; s_compile "$copy" && bad "MUT compile: still green" || ok "MUT compile line renamed: red"; }
mut_c

echo "── D dispatch stamping: every dispatch that published stamps; only publishing turned off does not ──"
# d_all <gate>: runs the gate's own publishing_off on real event payloads, and checks stamp is gated on nothing else
d_all() {
    local g="$1"
    sed -n '/^publishing_off()/,/^}/p' "$g" > "$TMP/po.sh"
    po() { printf '%s' "$2" > "$TMP/ev.json"; GITHUB_EVENT_NAME="$1" GITHUB_EVENT_PATH="$TMP/ev.json" sh -c ". $TMP/po.sh; publishing_off" 2>/dev/null; }
    po workflow_dispatch '{"inputs":{"create_release":"true"}}' && return 1
    po workflow_dispatch '{"inputs":null}' && return 1
    po repository_dispatch '{}' && return 1
    po push '{}' && return 1
    po workflow_dispatch '{"inputs":{"create_release":"false"}}' || return 1
    po workflow_dispatch '{"inputs":{"create_release":false}}' || return 1
    [ "$(_code "$g" | sed -n '/^stamp)/,$p' | grep -c 'workflow_dispatch.*exit 0')" -eq 1 ] &&
    [ "$(_code "$g" | grep -cF 'if publishing_off; then')" -eq 1 ]
}
d_all "$GATE" && ok "a published dispatch stamps; create_release=false does not" || bad "dispatch stamping is wrong"

echo "── M mutation proof ──"
# mut <label> <check-fn> <sed-expr>
mut() {
    local label="$1" fn="$2" expr="$3" copy="$TMP/gate.sh"
    sed -E "$expr" "$GATE" > "$copy"
    if cmp -s "$GATE" "$copy"; then bad "MUT $label: did not apply — proves nothing"; return; fi
    if "$fn" "$copy"; then bad "MUT $label: still green with the defect planted"; else ok "MUT $label: red"; fi
}
mut "existence check dropped"   v_all   's/git -C "\$ROOT" cat-file -e "\$sha\^\{commit\}" 2>\/dev\/null/true/'
mut "length check dropped"      v_all   's/\[ "\$\{#sha\}" -eq 40 \]/true/'
mut "hex check dropped"         v_all   's/\*\[!0-9a-f\]\*\|""\)/"")/'
mut "reads line 1 as the sha"   v_all   's/sha="\$\(sed -n 2p/sha="$(sed -n 1p/'
mut "stamp writes identity only" s_stamp "s/printf '%s\\\\n%s\\\\n' \"\\\$IDENTITY\" \"\\\$COMMIT\"/printf '%s\\\\n' \"\$IDENTITY\"/"
mut "stamp ignores GITHUB_SHA" s_stamp 's/COMMIT="\$\{GITHUB_SHA:-\$\(git -C "\$ROOT" rev-parse HEAD\)\}"/COMMIT="$(git -C "$ROOT" rev-parse HEAD)"/'
mut "stamp skips the verify"    s_stamp 's/if ! _verify_source "\$tmp\/\$ASSET\.source"; then/if false; then/'
mut "published dispatch skips the stamp" d_all 's/\[ "\$\(jq -r .*= "false" \]/true/'
mut "publishing-off dispatch stamps" d_all 's/if publishing_off; then/if false; then/'
mut "check reads whole file"    s_check 's/prev="\$\(head -n 1 "\$tmp\/\$ASSET\.source" \| tr -d/prev="$(cat "$tmp\/$ASSET.source" | tr -d/'

echo
echo "== RESULT: $pass passed, $fail failed =="
[ "$fail" -eq 0 ]
