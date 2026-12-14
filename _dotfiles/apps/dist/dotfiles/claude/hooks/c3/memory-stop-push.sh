#!/bin/bash
# Stop (#2098 P9): commit and push the memory repo (cloud-me-pvt-my-ai) so no memory write is left local. Mirrors
# backlog-stop-push.sh: only 4___ASSETS___/4.3.Memory/ and the layout declaration are staged; it refuses to commit when an
# entry file was deleted or blanked (nothing in memory is ever deleted), when the generated index is out of sync
# (am index --check) or when am lint finds an error; it never force-pushes and pushes main only. Always exit 0.
. "$(dirname "$0")/_memory.sh"
[ "${C3_MEMORY_HOOK:-1}" = 0 ] && exit 0
R="$(memory_repo)" || exit 0
D="$(am_dir)" || exit 0
cd "$R" || exit 0
[ "$(git branch --show-current)" = main ] || { echo "memory-stop-push: $R is not on main, not pushing" >&2; exit 0; }
M=4___ASSETS___/4.3.Memory; L=4___ASSETS___/4.2.Config/layout.json
if [ -n "$(git status --porcelain -- "$M" "$L")" ]; then
  git add -A -- "$M" "$L" >/dev/null 2>&1
  bad=""
  for f in $(git diff --cached --name-only --diff-filter=D -- "$M" | grep -E '\.md$|\.jsonl$'); do bad="$bad $f"; done
  for f in $(git diff --cached --name-only --diff-filter=M -- "$M" | grep -E '\.md$'); do [ -s "$f" ] || bad="$bad $f"; done
  if [ -n "$bad" ]; then git reset -q -- "$M" "$L" >/dev/null 2>&1
    echo "memory-stop-push: NOT committing, entries deleted or blanked:$bad. Restore with: git -C $R checkout HEAD --$bad" >&2; exit 0; fi
  if ! node "$D/am.mjs" index --check --root "$R" >/dev/null 2>&1; then git reset -q -- "$M" "$L" >/dev/null 2>&1
    echo "memory-stop-push: NOT committing, the generated index is out of sync (hand edit?). Write with am add, then am index." >&2; exit 0; fi
  if ! node "$D/am.mjs" lint --root "$R" >/dev/null 2>&1; then git reset -q -- "$M" "$L" >/dev/null 2>&1
    echo "memory-stop-push: NOT committing, am lint found an error (secret pattern or invalid front matter). Run: node $D/am.mjs lint --root $R" >&2; exit 0; fi
  git -c user.name="${GIT_AUTHOR_NAME:-claude-memory}" -c user.email="${GIT_AUTHOR_EMAIL:-noreply@anthropic.com}" commit -q -m "memory: auto-save at session stop (#2098)" -m "Co-Authored-By: Claude <noreply@anthropic.com>" >/dev/null 2>&1
fi
if [ -n "$(git log origin/main..main --oneline 2>/dev/null)" ]; then
  timeout 40 git pull -q --rebase origin main >/dev/null 2>&1
  timeout 40 git push -q origin main >/dev/null 2>&1 || echo "memory-stop-push: push failed, commits kept locally in $R" >&2
fi
exit 0
