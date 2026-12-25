# Profile detection (#2332), sourced by hooks that belong to the Orchestration profile.
# C3_PROFILE=agent (dispatched containers) or an agent_id in the hook input (a subagent) means Agent; otherwise Orchestration.
# c3_orchestration_only exits 0 in the Agent profile; in Orchestration it leaves stdin unread for the hook (the input is fed back).
c3_profile() { # <hook input json>  prints agent | orchestration
  [ "${C3_PROFILE:-}" = agent ] && { echo agent; return 0; }
  case "$1" in
    *'"agent_id"'*)
      printf '%s' "$1" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{let a;try{a=JSON.parse(s).agent_id}catch(e){}process.exit(a?0:1)})' 2>/dev/null \
        && { echo agent; return 0; } ;;
  esac
  echo orchestration
}
c3_orchestration_only() {
  [ "${C3_PROFILE:-}" = agent ] && { [ -t 0 ] || timeout 2 cat >/dev/null; exit 0; }
  [ -t 0 ] && return 0
  local in; in="$(timeout 2 cat 2>/dev/null)"   # bounded: a hand run has no end of input
  [ "$(c3_profile "$in")" = orchestration ] || exit 0
  exec <<<"$in"
}
