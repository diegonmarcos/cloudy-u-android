# Shared by the Stop hooks that push a SHARED clone (backlog, memory) and by cloudy-t-infra's pre-push git hook: one lock per
# repo (.git/agents.lock, the same one the agents use), fetch + merge (never rebase), and no merge or rebase ever left in
# progress. Run from the repo root.
# Time budget: lock wait + fetch + push = 20 + 25 + 25 = 70 s, under the Stop hooks' 90 s timeout (hooks.json, settings.project.json).

GS_LOCK_WAIT="${C3_GIT_LOCK_WAIT:-20}"; GS_NET_TIMEOUT="${C3_GIT_NET_TIMEOUT:-25}"

# GS_OWN_IDENTITY=1 (pre-push, a person's own command): commit as whoever git is configured to be.
gs_git() { [ -z "${GS_OWN_IDENTITY:-}" ] || { git "$@"; return; }; git -c user.name="${GIT_AUTHOR_NAME:-claude-$GS_WHO}" -c user.email="${GIT_AUTHOR_EMAIL:-noreply@anthropic.com}" "$@"; }
GS_TRAILER="Co-Authored-By: Claude <noreply@anthropic.com>"

# gs_lock <who> [message-tag]: take the repo lock for the rest of the script; exit 0 when it is busy or someone else's
# merge/rebase is open. A caller that already holds it (a command run inside flock) passes the descriptor down: reuse it.
gs_lock() {
  GS_WHO="$1"; GS_TAG="${2:-$1-stop-push}"
  local s f fd="" lock
  lock="$(git rev-parse --git-common-dir)/agents.lock"
  for f in /proc/$$/fd/*; do [ "$f" -ef "$lock" ] && fd="${f##*/}"; done
  { { [ -n "$fd" ] || exec {fd}>>"$lock"; } && flock -w "$GS_LOCK_WAIT" "$fd"; } || {
    echo "$GS_TAG: repo lock not acquired, leaving changes local in $PWD" >&2; exit 0; }
  for s in rebase-merge rebase-apply MERGE_HEAD; do
    [ ! -e "$(git rev-parse --git-path "$s")" ] || {
      echo "$GS_TAG: WARNING, $s exists in $PWD (unfinished rebase or merge), not touching it" >&2; exit 0; }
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
  local f re="${1:-}" files=()
  [ -n "$re" ] || return 1   # no generated files declared (pre-push): any conflict aborts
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

# gs_merge [<generated-regex> <generated-pathspec>...]: fetch origin main and merge it into main; 1 when nothing was merged.
gs_merge() {
  timeout "$GS_NET_TIMEOUT" git fetch -q origin main >/dev/null 2>&1 || { echo "$GS_TAG: fetch failed, commits kept locally in $PWD" >&2; return 1; }
  GS_REBUILT=(); trap gs_abort EXIT; trap 'exit 0' HUP INT TERM   # a hook timeout must not leave our merge open
  if ! gs_git merge -q --no-edit --no-autostash -m "$GS_WHO: merge origin/main" -m "$GS_TRAILER" FETCH_HEAD >/dev/null 2>&1 && ! gs_resolve "$@"; then
    gs_abort
    echo "$GS_TAG: WARNING, could not merge origin/main, merge aborted, commits kept locally in $PWD" >&2; return 1
  fi
}

# gs_sync <generated-regex> <generated-pathspec>...: push the local commits of main, merging origin/main first.
gs_sync() {
  [ -n "$(git log origin/main..main --oneline 2>/dev/null)" ] || return 0
  gs_merge "$@" || return 0
  timeout "$GS_NET_TIMEOUT" git push -q origin main >/dev/null 2>&1 || echo "$GS_TAG: push failed, commits kept locally in $PWD" >&2
}
