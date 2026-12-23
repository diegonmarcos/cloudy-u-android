# Shared by the Stop hooks that push a SHARED clone (backlog, memory): one lock per repo (.git/agents.lock, the same one
# the agents use), fetch + merge (never rebase), and no merge or rebase ever left in progress. Run from the repo root.

gs_git() { git -c user.name="${GIT_AUTHOR_NAME:-claude-$GS_WHO}" -c user.email="${GIT_AUTHOR_EMAIL:-noreply@anthropic.com}" "$@"; }
GS_TRAILER="Co-Authored-By: Claude <noreply@anthropic.com>"

# gs_lock <who>: take the repo lock for the rest of the script; exit 0 when it is busy or someone else's merge/rebase is open.
gs_lock() {
  GS_WHO="$1"
  { exec 9>>"$(git rev-parse --git-common-dir)/agents.lock" && flock -w "${C3_GIT_LOCK_WAIT:-60}" 9; } || {
    echo "$GS_WHO-stop-push: repo lock not acquired, leaving changes local in $PWD" >&2; exit 0; }
  local s
  for s in rebase-merge rebase-apply MERGE_HEAD; do
    [ ! -e "$(git rev-parse --git-path "$s")" ] || {
      echo "$GS_WHO-stop-push: WARNING, $s exists in $PWD (unfinished rebase or merge), not touching it" >&2; exit 0; }
  done
}

# Abort OUR merge. What gs_regen rewrote is staged first: merge --abort refuses over unstaged changes to merged files.
gs_abort() {
  [ -e "$(git rev-parse --git-path MERGE_HEAD)" ] || return 0
  local p; for p in "${GS_REBUILT[@]}"; do git add -A -- "$p" >/dev/null 2>&1; done
  git merge --abort >/dev/null 2>&1
}

# gs_resolve <generated-regex> <generated-pathspec>...: finish a conflicted merge when only generated files conflict, with
# the caller's gs_regen (rewrite them) and gs_verify (check the result).
gs_resolve() {
  local f re="$1" files=()
  shift
  mapfile -d '' files < <(git diff --name-only -z --diff-filter=U)
  [ "${#files[@]}" -gt 0 ] || return 1
  for f in "${files[@]}"; do [[ $f =~ $re ]] || return 1; done
  GS_REBUILT=("$@")
  if gs_regen && ! grep -qs '^<<<<<<< ' "${files[@]}" && git add -- "${files[@]}" && gs_verify &&
    gs_git commit -q -m "$GS_WHO: merge origin/main, generated files rebuilt" -m "$GS_TRAILER" >/dev/null 2>&1; then
    return 0
  fi
  return 1
}

# gs_sync <generated-regex> <generated-pathspec>...: push the local commits of main, merging origin/main first.
gs_sync() {
  [ -n "$(git log origin/main..main --oneline 2>/dev/null)" ] || return 0
  timeout 40 git fetch -q origin main >/dev/null 2>&1 || { echo "$GS_WHO-stop-push: fetch failed, commits kept locally in $PWD" >&2; return 0; }
  GS_REBUILT=(); trap gs_abort EXIT; trap 'exit 0' HUP INT TERM   # a hook timeout must not leave our merge open
  if ! gs_git merge -q --no-edit -m "$GS_WHO: merge origin/main" -m "$GS_TRAILER" FETCH_HEAD >/dev/null 2>&1 && ! gs_resolve "$@"; then
    gs_abort
    echo "$GS_WHO-stop-push: WARNING, could not merge origin/main, merge aborted, commits kept locally in $PWD" >&2; return 0
  fi
  timeout 40 git push -q origin main >/dev/null 2>&1 || echo "$GS_WHO-stop-push: push failed, commits kept locally in $PWD" >&2
}
