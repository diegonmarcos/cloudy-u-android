# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-workflow-lock.sh ───
# shellcheck shell=sh
# cloud-android-workflow-lock -- sourced by the workflow generator: it purges and re-emits dist, so two runs in one clone corrupt each
# other. It takes the clone's ONE lock (<root>/.git/agents.lock, the lock of every git write) for the life of the run, waiting up to
# WORKFLOW_LOCK_TIMEOUT seconds; a caller that already holds it (`flock .git/agents.lock -c 'sh build.sh workflow'`, or one that
# exports AGENTS_LOCK_HELD=1 while it holds the flock) is not asked twice.
#   workflow_lock <repo-root>
_workflow_lock_held() {   # does this process or an ancestor already hold the flock on $1? (Linux: fdinfo lists the locks of a descriptor)
    _p=$$
    while [ "${_p:-0}" -gt 1 ]; do
        for _fd in /proc/"$_p"/fd/*; do
            [ "$_fd" -ef "$1" ] || continue   # builtins: a fork per descriptor took seconds on a loaded machine
            grep -q '^lock:.*FLOCK' "/proc/$_p/fdinfo/${_fd##*/}" 2>/dev/null && return 0
        done
        while read -r _pk _pv; do [ "$_pk" != PPid: ] || { _p="$_pv"; break; }; done < "/proc/$_p/status"
    done
    return 1
}
workflow_lock() {
    [ "${AGENTS_LOCK_HELD:-}" != 1 ] || return 0
    [ -d "$1/.git" ] && command -v flock >/dev/null 2>&1 || return 0
    _lk="$(cd "$1/.git" && pwd -P)/agents.lock"
    _workflow_lock_held "$_lk" && return 0
    exec 9>>"$_lk"
    flock -w "${WORKFLOW_LOCK_TIMEOUT:-600}" 9 || { echo "workflow generator: $_lk is still held after ${WORKFLOW_LOCK_TIMEOUT:-600} s; nothing was changed" >&2; exit 1; }
}
