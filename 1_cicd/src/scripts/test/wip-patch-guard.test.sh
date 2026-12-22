#!/usr/bin/env bash
# #2216 mutation test of 1_cicd/src/scripts/cloud-android-wip-patch-guard.py: a probe patch under 1_cicd/src/data/wip/ is held for 7 days, then red;
# a file there that is not a probe patch is red at once. Each case is a throwaway git repo with its own commit dates.
set -u
ROOT="$(cd "$(dirname "$0")/../../../.." && pwd)"
G="$ROOT/1_cicd/src/scripts/cloud-android-wip-patch-guard.py"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
pass=0; fail=0
ok() { pass=$((pass + 1)); echo "ok   $1"; }
no() { fail=$((fail + 1)); echo "FAIL $1"; }
NOW=2000000000
repo() {  # $1 file name, $2 age in days at which it was committed
    rm -rf "$T/r"; mkdir -p "$T/r/1_cicd/src/data/wip"; git -C "$T/r" init -q
    echo "diff" > "$T/r/1_cicd/src/data/wip/$1"
    when=$((NOW - $2 * 86400))
    git -C "$T/r" add -A
    GIT_AUTHOR_DATE="@$when" GIT_COMMITTER_DATE="@$when" git -C "$T/r" -c user.name=t -c user.email=t@t commit -qm wip
}
run() { WIP_GUARD_NOW=$NOW python3 -I "$G" "$T/r" >"$T/log" 2>&1; }

rm -rf "$T/r"; mkdir -p "$T/r"; git -C "$T/r" init -q
run && ok "no wip directory: held" || { no "no wip directory"; cat "$T/log"; }
repo l1.patch 2;           run && ok "a 2-day-old patch is held" || { no "2-day-old patch"; cat "$T/log"; }
repo l1.patch.gz.b64 6;    run && ok "a 6-day-old encoded patch is held" || { no "6-day-old encoded patch"; cat "$T/log"; }
repo l1.patch 8;           if run; then no "an 8-day-old patch is held (must be red)"; elif grep -q "FAIL W1" "$T/log"; then ok "an 8-day-old patch is red (W1)"; else no "8-day-old: red without W1"; cat "$T/log"; fi
repo notes.txt 0;          if run; then no "a non-patch file is held (must be red)"; elif grep -q "FAIL W2" "$T/log"; then ok "a non-patch file is red (W2)"; else no "non-patch: red without W2"; cat "$T/log"; fi
repo README.md 400;        run && ok "the directory README is not a patch and never ages" || { no "README"; cat "$T/log"; }
# uncommitted: git does not know it yet, so it is new
rm -rf "$T/r"; mkdir -p "$T/r/1_cicd/src/data/wip"; git -C "$T/r" init -q; echo d > "$T/r/1_cicd/src/data/wip/new.patch"
run && ok "an uncommitted patch is new" || { no "uncommitted patch"; cat "$T/log"; }
# the guard itself is mutated: a wider limit must turn the 8-day case green, so the test sees the limit it pins
sed 's/^MAX_DAYS = 7$/MAX_DAYS = 30/' "$G" > "$T/mut.py"
repo l1.patch 8
if WIP_GUARD_NOW=$NOW python3 -I "$T/mut.py" "$T/r" >/dev/null 2>&1; then ok "mutation (MAX_DAYS 30) is caught by the 8-day case"; else no "mutation not caught"; fi
# the real repository
python3 -I "$G" "$ROOT" && ok "the repository holds" || no "the repository fails"
echo "wip-patch-guard test: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
