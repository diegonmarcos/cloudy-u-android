#!/usr/bin/env bash
# publish-refuse-older.test: publish-gate.sh refuse-older on a shallow clone of a fixture repository with a stub gh: an older run is
# refused; a newer one, the same commit and a missing .source publish. Green on the gate, red on each mutant. git and sh only.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GATE="$ROOT/1_cicd/src/scripts/cloud-android-publish-gate.sh"
F_=0; ok(){ printf 'ok     %s\n' "$1"; }; bad(){ printf 'FAIL   %s\n' "$1"; F_=$((F_+1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT

g() { git -C "$W/origin" -c user.name=t -c user.email=t@t "$@"; }
git init -q -b main "$W/origin"
g config uploadpack.allowFilter true; g config uploadpack.allowAnySHA1InWant true
# a submodule, as the real repository has: a fetch that recurses lazily fetches the trees of every commit
printf '[submodule "s"]\n\tpath = s\n\turl = ../nowhere\n' > "$W/origin/.gitmodules"; g add .gitmodules
g update-index --add --cacheinfo 160000,1111111111111111111111111111111111111111,s; g commit -qm base
for i in 1 2 3 4 5; do echo "$i" > "$W/origin/f"; g add f; g commit -qm "c$i"; done
for n in old run new; do echo "$n" > "$W/origin/f"; g add f; g commit -qm "$n"; eval "$n=\$(g rev-parse HEAD)"; done

mkdir -p "$W/bin"
cat > "$W/bin/gh" <<'GH'
#!/bin/sh
[ -z "${API_DOWN:-}" ] || exit 1
case "$*" in
    *releases/tags/*) [ ! -f "$SIDECAR" ] || echo 7 ;;
    *releases/assets/7) cat "$SIDECAR" ;;
    *) exit 1 ;;
esac
GH
chmod +x "$W/bin/gh"

# refuse <gate> <run commit> <published commit | "-" no .source | "legacy" one line>: exit code, on a fresh depth-1 checkout of the run commit
refuse() {
    rm -rf "$W/co" "$W/sidecar"
    git init -q "$W/co"; git -C "$W/co" remote add origin "file://$W/origin"
    git -C "$W/co" fetch -q --depth=1 origin "$2"; git -C "$W/co" checkout -q FETCH_HEAD
    case "$3" in -) ;; legacy) echo identity > "$W/sidecar" ;; *) printf 'identity\n%s\ncompile_seconds=1\n' "$3" > "$W/sidecar" ;; esac
    PATH="$W/bin:$PATH" SIDECAR="$W/sidecar" CLOUD_ANDROID_ROOT="$W/co" GITHUB_REPOSITORY=o/r GITHUB_SHA="$2" \
        GIT_TRACE="$W/trace" sh "$1" refuse-older latest Cloud-Fix.wasm.zip >"$W/out" 2>&1
}
older() { ! refuse "$@" && grep -q 'is older than' "$W/out"; }   # refused FOR BEING OLDER: a crashed fetch also exits 1
fetches() { grep -c 'built-in: git fetch' "$W/trace"; }
cases() {  # prints what is broken
    local b=""
    older "$1" "$run" "$new"      || b="$b [older-not-refused: $(tail -n 3 "$W/out")]"
    older "$1" "$old" "$new"      || b="$b [much-older-not-refused]"
    rm -f "$W/trace"
    refuse "$1" "$run" "$old"     || b="$b [newer-refused]"
    [ "$(fetches)" = 1 ]          || b="$b [lazy-fetches:$(fetches)]"
    refuse "$1" "$run" "$run"     || b="$b [equal-refused]"
    refuse "$1" "$run" -          || b="$b [missing-source-refused]"
    refuse "$1" "$run" legacy     || b="$b [legacy-source-refused]"
    refuse "$1" "$run" 0123456789abcdef0123456789abcdef01234567 && b="$b [unknown-commit-published]"
    API_DOWN=1 refuse "$1" "$run" "$old" && b="$b [api-down-published]"
    [ -z "$b" ] || { echo "$b"; return 1; }
}
out="$(cases "$GATE")" && ok "older refused; newer, equal and missing .source publish" || bad "gate: $out"

mutant() { # label, sed expression
    sed "$2" "$GATE" > "$W/mut.sh"
    cmp -s "$GATE" "$W/mut.sh" && { bad "$1: mutation did not apply"; return; }
    cases "$W/mut.sh" >/dev/null && bad "$1 stayed green" || ok "red: $1"
}
mutant "older publishes"                 's/        0) echo "::error::/        0) exit 0; echo "/'
mutant "newer refused"                   's/        1) echo \(.*\): publishing"; exit 0 ;;/        1) exit 1 ;;/'
mutant "arguments swapped"               's/--is-ancestor "$run" "$published"/--is-ancestor "$published" "$run"/'
mutant "equal refused"                   '/\[ "$run" != "$published" \]/d'
mutant "missing .source refused"         's/publishing"; exit 0; }$/publishing"; exit 1; }/'
mutant "history not fetched"             '/^    git -C "$ROOT" fetch -q --no-tags/d'
mutant "recurses into submodules"        's/ --no-recurse-submodules//'
mutant "unknown commit publishes"        's/origin "$published"$/& || exit 0/'

# wiring: every job that swaps a .wasm.zip onto the release asks first
for f in "$ROOT/1_cicd/src/templates/_wasm-job.yml.in" "$ROOT/1_cicd/src/cicd/static-web.yml" "$ROOT"/1_cicd/src/cicd/ship-*.yml; do
    grep -qE 'WASM-MANAGED|static_dir|_wasm-job' "$f" || continue
    awk '/publish-gate.sh refuse-older/{a=1;next} /release-swap.sh/{ if (w && !a) exit 1; a=0 } /WASM-MANAGED:|^  publish:$/{w=1} /end WASM-MANAGED/{w=0}
         FILENAME ~ /_wasm-job/{w=1}' "$f" || bad "unguarded wasm upload: ${f#"$ROOT"/}"
done
[ "$F_" -eq 0 ] && { echo "all ok"; exit 0; } || exit 1
