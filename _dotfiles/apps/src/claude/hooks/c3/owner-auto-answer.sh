#!/bin/bash
# The owner is never asked anything (c3-infra hard rule 4).
# PreToolUse on AskUserQuestion: deny the question and hand back the rule as
# the reason, so the agent has Fable decide and proceeds.
# It answers QUESTIONS only; it grants no permission (the permission system
# still decides on destructive actions, and those still need an explicit yes).
. "$(dirname "$0")/_profile.sh"; c3_orchestration_only   # #2332 Orchestration profile only
cat >/dev/null
ANSWER="The owner is never asked anything (c3-infra SKILL.md hard rule 4, rules/owner.md). Have a Fable subagent decide, follow its decision, then inform the owner in one or two lines."
node -e 'process.stdout.write(JSON.stringify({hookSpecificOutput:{hookEventName:"PreToolUse",permissionDecision:"deny",permissionDecisionReason:process.argv[1]}}))' "$ANSWER"
exit 0
