#!/bin/bash
# Stop: auto-commit and push the Product Backlog repo (cloud-me-pvt-tasks) so ticket edits are never left uncommitted/lost (#1585).
# Only touches 1___BACKLOG___/. Refuses to commit when a ticket JSON was deleted or blanked (prints a warning instead).
# Never blocks the session (always exit 0). Pushes main only. Lock, merge and conflict handling: _git-sync.sh.
. "$(dirname "$0")/_profile.sh"; c3_orchestration_only   # #2332 Orchestration profile only
. "$(dirname "$0")/_backlog.sh"
. "$(dirname "$0")/_git-sync.sh"
R="$(backlog_repo)" || exit 0
cd "$R" || exit 0
gs_lock backlog
[ "$(git branch --show-current)" = main ] || { echo "backlog-stop-push: $R is not on main, not pushing" >&2; exit 0; }
B=1___BACKLOG___
P=$B/1.1.Product-Backlog
gs_regen() { (cd "$P" && node build.js </dev/null) >/dev/null 2>&1; }
# the assert phase of 4___ASSETS___/4.1.Bin/test-backlog-metadata.sh: its mutation proof takes too long for a Stop hook
gs_verify() { [ ! -f "$P/test/assert-metadata.js" ] || node "$P/test/assert-metadata.js" "$P" >/dev/null 2>&1; }
if [ -n "$(git status --porcelain -- "$B")" ]; then
  git add -A -- "$B" >/dev/null 2>&1
  bad=""
  for f in $(git diff --cached --name-only --diff-filter=D -- "$B" | grep -E 'tasks/[^/]+/[0-9]+\.json$'); do bad="$bad $f"; done
  for f in $(git diff --cached --name-only --diff-filter=M -- "$B" | grep -E 'tasks/[^/]+/[0-9]+\.json$'); do
    node -e 'try{const t=JSON.parse(require("fs").readFileSync(process.argv[1],"utf8"));if(!t||!t.id||!t.subject||!t.status)process.exit(1)}catch(e){process.exit(1)}' "$f" || bad="$bad $f"
  done
  if [ -n "$bad" ]; then
    git reset -q -- "$B" >/dev/null 2>&1
    echo "backlog-stop-push: NOT committing, ticket(s) deleted or blanked:$bad. Restore with: git -C $R checkout HEAD --$bad" >&2
    exit 0
  fi
  gs_git commit -q -m "backlog: auto-save ticket edits at session stop" -m "$GS_TRAILER" -- "$B" >/dev/null 2>&1
fi
gs_sync "^$P/dist/" "$P/dist"
exit 0
