#!/bin/bash
# #2330 coverage guard: every carrier declared publishes to Stores > Agents. Carriers are read from the declarations: the plugin (hooks.json, local sessions via
# enabledPlugins), settings.project.json (cloud sessions) and every repo of mirror-repos.txt with a clone under $BASE. The dispatched agent containers are guarded
# where they are declared (cloudy-u-containers test-agent-tracker-carriers.mjs). Usage: agent-tracker-coverage.sh <0_claude-sot dir>
# The repo that holds the SoT: 0_claude-sot's parent here, the clone's top level for the child mirror (da_my-ai/data/claude).
SOT="$(cd "$1" && pwd)"; HOME_REPO="$(git -C "$SOT" rev-parse --show-toplevel 2>/dev/null || (cd "$SOT/.." && pwd))"
BASE="${BASE:-$(cd "$HOME_REPO/.." && pwd)}"; fail=0
EVENTS="SessionStart UserPromptSubmit Stop SessionEnd SubagentStart SubagentStop PostToolUse"
wired() { # <settings or hooks.json> <label>
  local ev; for ev in $EVENTS; do
    jq -e --arg ev "$ev" 'any(.hooks[$ev][]?; (.matcher // "") == "" and any(.hooks[]; .command | test("agent-tracker.sh")))' "$1" >/dev/null 2>&1 || { echo "UNWIRED $2: $ev"; fail=1; }
  done
  jq -e 'any(.hooks.PreToolUse[]?; .matcher == "Agent" and any(.hooks[]; .command | test("agent-tracker.sh")))' "$1" >/dev/null 2>&1 || { echo "UNWIRED $2: PreToolUse(Agent)"; fail=1; }
}
wired "$SOT/cloud-marketplace/c3-infra/hooks/hooks.json" plugin
wired "$SOT/settings.project.json" settings.project.json
repos="$HOME_REPO"
while read -r name alias _; do d="$BASE/${alias:-${name##*/}}"; [ ! -e "$d/.git" ] || [ "$d" -ef "$HOME_REPO" ] || repos="$repos $d"; done < <(grep -vE '^\s*(#|$)' "$SOT/mirror-repos.txt")
for r in $repos; do
  n="$(basename "$(cd "$r" && pwd)")"; wired "$r/.claude/settings.json" "$n"
  for f in agent-tracker.sh ai-usage-post.sh; do cmp -s "$SOT/cloud-marketplace/c3-infra/hooks/$f" "$r/.claude/hooks/c3/$f" || { echo "UNWIRED $n: .claude/hooks/c3/$f"; fail=1; }; done
done
[ $fail = 0 ] && echo "coverage: ok"
exit $fail
