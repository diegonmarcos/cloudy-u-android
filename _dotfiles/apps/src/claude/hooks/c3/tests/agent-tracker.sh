#!/bin/bash
# agent-tracker.sh (#2219, #2330) against a fake local endpoint: every hook event posts the right v2 row, activity is throttled per agent, nothing but the
# declared fields ever leaves (no prompt, tool input or output, file content, environment value or token), and it never fails or delays the session.
# Mutants of the tracker must each fail these checks. No real endpoint or credential. TRACKER_DIR = run against another copy of the hooks (the mutants).
H="${TRACKER_DIR:-$(cd "$(dirname "$0")/.." && pwd)}"; P="$H/agent-tracker.sh"; fail=0
W="$(mktemp -d)"; mkdir -p "$W/st" "$W/plain-dir"; git init -q "$W/clone" && git -C "$W/clone" remote add origin https://u:sekret@example.invalid/o/my-repo.git
cat > "$W/srv.js" <<'E2'
const fs = require("fs"), [log, port] = process.argv.slice(2);
require("http").createServer((q, r) => { let b = ""; q.on("data", (d) => (b += d)); q.on("end", () => {
  if (q.url.startsWith("/slow")) return;   // never answers
  fs.appendFileSync(log, q.method + " " + q.url + " " + b + "\n"); r.writeHead(202); r.end(); });
}).listen(0, "127.0.0.1", function () { fs.writeFileSync(port, String(this.address().port)); });
E2
node "$W/srv.js" "$W/log" "$W/port" </dev/null >/dev/null 2>&1 & SRV=$!
trap 'kill "$SRV" 2>/dev/null; rm -r "$W"' EXIT
i=0; while [ ! -s "$W/port" ] && [ $i -lt 100 ]; do sleep 0.1; i=$((i+1)); done
U="http://127.0.0.1:$(cat "$W/port")"
export AI_USAGE_STATE="$W/st" AI_USAGE_HOST=h1 C3_AI_USAGE_MESH_URL="$U" C3_AI_USAGE_URL="$U" NO_PROXY=127.0.0.1 no_proxy=127.0.0.1
export C3_AI_USAGE_TOKEN=SENTINEL-token SOME_SECRET=SENTINEL-env
unset C3_BEACON_CHILD CLAUDE_PROJECT_DIR
ok() { [ "$1" = 0 ] || { echo "FAIL agent-tracker: $2"; fail=1; }; }
# every content-bearing field a hook can carry, stuffed with a marker (and nested look-alikes of the id fields)
LOADED='"prompt":"SENTINEL-prompt","tool_input":{"command":"SENTINEL-in","agent_id":"SENTINEL-nested","content":"SENTINEL-file"},"tool_response":{"stdout":"SENTINEL-out","session_id":"SENTINEL-nested2"},"last_assistant_message":"SENTINEL-reply","transcript_path":"/x/SENTINEL.jsonl","agent_transcript_path":"/x/SENTINEL2.jsonl","background_tasks":[{"description":"SENTINEL-task"}]'
run() { : > "$W/log"; printf '{"session_id":"s-1","cwd":"%s","hook_event_name":"%s",%s%s}' "$1" "$2" "${3:+$3,}" "$LOADED" | AI_USAGE_SYNC=1 bash "$P" > "$W/out" 2>&1; ok $? "$2 exit code"; [ ! -s "$W/out" ]; ok $? "$2 printed output"; }
body() { sed -n 's/^POST \/ai\/usage\/claude //p' "$W/log" | jq -r "$1" 2>/dev/null; }
is() { [ "$(body "$1")" = "$2" ]; ok $? "$3: $(cat "$W/log")"; }
row='[.schema,.kind,.session_id,.agent,.repo,.host,.status,(.observed_at|type),(.ended|tostring)]|join(" ")'
sub='[.agent_id,.agent_type,.parent_session_id,(.started_at|type)]|join(" ")'
clean() { ! grep -q 'SENTINEL\|sekret' "$W/log"; ok $? "$1 leaked content, a secret or the remote URL: $(cat "$W/log")"
  [ -z "$(body 'keys - ["source","schema","kind","host","session_id","parent_session_id","agent_id","agent_type","name","agent","repo","model","tool","status","started_at","observed_at","ended","running_agents"] | join(",")')" ]; ok $? "$1 sent an undeclared field"; }
for t in "SessionStart started null" "UserPromptSubmit working null" "Stop waiting null" "SessionEnd ended true"; do
  set -- $t; run "$W/clone" $1
  is "$row" "2 session s-1 claude my-repo h1 $2 number $3" "$1 body"; is .agent_id null "$1 is a session row"; clean $1
done
run "$W/clone" SessionStart '"model":"claude-x[1m]","session_title":"my task"'; is '[.model,.name,(.started_at|type)]|join("|")' 'claude-x[1m]|my task|number' "SessionStart model and name"
run "$W/clone" SubagentStart '"agent_id":"a-1","agent_type":"Explore"'
is "$row" "2 subagent s-1 claude my-repo h1 started number null" "SubagentStart body"; is "$sub" "a-1 Explore s-1 number" "SubagentStart ids"; clean SubagentStart
run "$W/clone" PostToolUse '"agent_id":"a-1","agent_type":"Explore","tool_name":"Bash","model":"m1"'
is '[.kind,.agent_id,.status,.tool,.model]|join(" ")' "subagent a-1 working Bash m1" "subagent activity"; clean PostToolUse
run "$W/clone" PostToolUse '"agent_id":"a-1","agent_type":"Explore","tool_name":"Read"'; [ ! -s "$W/log" ]; ok $? "activity of one agent is throttled"
run "$W/clone" PostToolUse '"agent_id":"a-2","agent_type":"Explore","tool_name":"Read"'; is .agent_id a-2 "the throttle is per agent"
run "$W/clone" PostToolUse '"tool_name":"Edit"'; is '[.kind,.tool,(.agent_id|tostring)]|join(" ")' "session Edit null" "activity without an agent_id is the session's own"
run "$W/clone" SubagentStop '"agent_id":"a-1","agent_type":"Explore","stop_hook_active":false'
is '[.kind,.status,(.ended|tostring)]|join(" ")' "subagent completed true" "SubagentStop body"; clean SubagentStop
run "$W/clone" PostToolUse '"agent_id":"a-1","agent_type":"Explore","tool_name":"Read"'; is .agent_id a-1 "a resumed subagent's activity is not held by the old throttle"
run "$W/clone" SubagentStop '"agent_id":"a-9","agent_type":""'; [ ! -s "$W/log" ]; ok $? "an internal agent (empty agent_type) posted"
run "$W/clone" SubagentStart; [ ! -s "$W/log" ]; ok $? "SubagentStart without an agent_id posted"
run "$W/clone" PreToolUse '"tool_name":"Bash"'; [ ! -s "$W/log" ]; ok $? "an unwired event posted"
C3_BEACON_CHILD=1 run "$W/clone" Stop; [ ! -s "$W/log" ]; ok $? "the beacon's own CLI posted"
run "$W/plain-dir" Stop; is .repo plain-dir "repo falls back to the dir name"
# #2388 the subagent's description: PreToolUse(Agent) posts nothing, the SubagentStart of that type carries it as name, and nothing else of the call
pre() { : > "$W/log"; printf '{"session_id":"s-1","cwd":"%s","hook_event_name":"PreToolUse","tool_name":"%s","tool_input":%s,"prompt":"SENTINEL-prompt"}' "$W/clone" "$1" "$2" | AI_USAGE_SYNC=1 bash "$P" > "$W/out" 2>&1; ok $? "PreToolUse exit code"; [ ! -s "$W/out" ] && [ ! -s "$W/log" ]; ok $? "PreToolUse printed or posted: $(cat "$W/out" "$W/log")"; }
start() { run "$W/clone" SubagentStart "\"agent_id\":\"$1\",\"agent_type\":\"$2\""; }
call() { printf '{"description":"%s","subagent_type":"%s","prompt":"SENTINEL-prompt","model":"SENTINEL-model","command":"SENTINEL-in"}' "$1" "$2"; }
pre Agent "$(call 'Fix #2387 (web secrets)' Explore)"; pre Agent "$(call 'second task' Explore)"; pre Agent "$(call 'a build' build)"
start d-1 build; is .name 'a build' "the description matches the agent type"; clean "described SubagentStart"
start d-2 Explore; is .name 'Fix #2387 (web secrets)' "first description of the type"
start d-3 Explore; is .name 'second task' "parallel spawns keep their order"
start d-4 Explore; is '.name|tostring' null "a description is used once"
pre Agent '{"description":"no type given","prompt":"SENTINEL-prompt"}'; start d-5 general-purpose; is .name 'no type given' "subagent_type defaults to general-purpose"
pre Bash "$(call 'SENTINEL-bash-description' Explore)"; start d-6 Explore; is '.name|tostring' null "another tool's description was sent"
long="$(printf 'word %.0s' $(seq 1 40))"; pre Agent "$(call "$long" Explore)"; start d-7 Explore; is '.name|length' 80 "the description is capped at 80"
# fake token shapes, assembled here so no scanner reads one in this file
g="ghp_$(printf 'a1%.0s' $(seq 1 12))"; h="$(printf '0f%.0s' $(seq 1 20))"
pre Agent "$(call "use $g Bearer SENTINEL-bearer password=SENTINEL-pw $h" Explore)"; start d-8 Explore
is .name 'use [redacted] Bearer [redacted] password=[redacted] [redacted]' "the description is redacted"
pre Agent "$(call 'push https://u:sekret@example.invalid/x \"q\"' Explore)"; start d-9 Explore; is .name 'push https://[redacted]@example.invalid/x _q_' "URL credentials and quotes"
printf '1\tExplore\tstale\n' > "$W/st/claude-agent-tracker.s-1.desc"; start d-10 Explore; is '.name|tostring' null "a stale description was used"
pre Agent "$(call 'left over' Explore)"; run "$W/clone" SessionEnd; [ ! -e "$W/st/claude-agent-tracker.s-1.desc" ]; ok $? "SessionEnd keeps the queue"
# #2435 the recorded failures. Parallel spawns of one type start in any order: the agent's own record names it, never its place in the queue.
T="$W/proj/s-1"; mkdir -p "$T/subagents"
tp="\"transcript_path\":\"$T.jsonl\""
rec() { printf '{"agentType":"build","description":"%s","prompt":"SENTINEL-meta"}' "$2" > "$T/subagents/agent-$1.meta.json"; }
own() { : > "$W/log"; printf '{"session_id":"s-1","cwd":"%s","hook_event_name":"%s",%s,%s}' "$W/clone" "$1" "$2" "$tp" | AI_USAGE_SYNC=1 bash "$P"; }
kid() { printf '"agent_id":"%s","agent_type":"build"' "$1"; }
rec e-1 'media dedupe'; rec e-2 'deploy hold'
pre Agent "$(call 'media dedupe' build)"; pre Agent "$(call 'deploy hold' build)"
own SubagentStart "$(kid e-2)"; is .name 'deploy hold' "the second spawn started first: its own record names it"; clean "record-named start"
own SubagentStart "$(kid e-1)"; is .name 'media dedupe' "and the first is not given the other's name"
own PostToolUse "$(kid e-1),\"tool_name\":\"Bash\""; is .name 'media dedupe' "activity carries the name, so a wrong row is corrected"
# a turn that ends to wait on the agent's own background command is not the end of the agent
a="$T/subagents/agent-e-3.jsonl"
said() { printf '%s\n' "$1" >> "$a"; }
stop() { own SubagentStop "$(kid e-3),\"agent_transcript_path\":\"$a\""; }
state() { is '[.status,(.ended|tostring)]|join(" ")' "$1" "$2"; }
said '{"type":"user","message":{"content":[{"type":"tool_result","content":"Command running in background with ID: bw42. Output is being written to: /x"}]}}'
stop; state "waiting null" "waiting on its own background command"; clean "waiting stop"
said '{"type":"attachment","attachment":{"prompt":"<task-notification>\n<task-id>bw42</task-id>"}}'
stop; state "completed true" "the command reported back: the next stop ends it"
said '{"type":"user","message":{"content":[{"type":"tool_result","content":"Command was manually moved to the background (ID: bx7). "}]}}'
stop; state "waiting null" "a command moved to the background counts too"
said '{"type":"assistant","message":{"content":[{"type":"tool_use","id":"t9","name":"SubagentHandback","input":{}}]}}'
stop; state "completed true" "a report handed back ends it, whatever still runs"
# at the session's Stop the task registry says which subagents are in flight
own Stop '"background_tasks":[{"id":"e-1","type":"subagent","status":"running","description":"SENTINEL-d"},{"id":"bw42","type":"shell","status":"running","command":"SENTINEL-c"}]'
is '.running_agents|tostring' '["e-1"]' "the running subagents of the registry"; clean "Stop with running agents"
: > "$W/log"; printf '{"session_id":"s-1","hook_event_name":"Stop"}' | AI_USAGE_SYNC=1 bash "$P"; is '.running_agents|tostring' null "a CLI with no registry sends no list"
# external agents
: > "$W/log"; (cd "$W/clone" && AI_USAGE_SYNC=1 bash "$P" external hermes dispatch-12-9 started); ok $? "external exit code"
is "$row" "2 external dispatch-12-9 hermes my-repo h1 started number null" "external body"
: > "$W/log"; AI_USAGE_SYNC=1 bash "$P" external goose g-1 ended; is '[.kind,.status,(.ended|tostring)]|join(" ")' "external ended true" "external end"
: > "$W/log"; AI_USAGE_SYNC=1 bash "$P" external goose g-1 bogus; ok $? "a bad status fails nothing"; [ ! -s "$W/log" ]; ok $? "a bad status posted"
# a session wired before #2330 still calls ai-usage-post.sh: it hands the event over
: > "$W/log"; printf '{"session_id":"s-1","hook_event_name":"Stop"}' | AI_USAGE_SYNC=1 bash "$H/ai-usage-post.sh"; is '[.schema,.status]|join(" ")' "2 waiting" "old wiring"
run_post() { printf '{"session_id":"s-1","hook_event_name":"%s"%s}' "$1" "$2" | AI_USAGE_SYNC=1 bash "$H/ai-usage-post.sh"; }
: > "$W/log"; run_post StopFailure ',"error":"rate_limit"'; is .rate_limited true "StopFailure(rate_limit) still posts usage"
# never fails: garbage input, no input, a dead endpoint; never waits: a hanging endpoint
for in in 'not json' '' '{"hook_event_name":"Stop"}'; do printf '%s' "$in" | AI_USAGE_SYNC=1 bash "$P" > "$W/out" 2>&1; ok $? "bad input exit"; [ ! -s "$W/out" ]; ok $? "bad input output"; done
printf '{"session_id":"s-1","hook_event_name":"Stop"}' | C3_AI_USAGE_MESH_URL=http://127.0.0.1:1 C3_AI_USAGE_URL=http://127.0.0.1:1 AI_USAGE_SYNC=1 bash "$P"; ok $? "dead endpoint"
t0=$(date +%s%N); printf '{"session_id":"s-1","hook_event_name":"Stop"}' | C3_AI_USAGE_MESH_URL="$U/slow" C3_AI_USAGE_URL="$U/slow" bash "$P"; rc=$?
[ $rc = 0 ] && [ $(( ($(date +%s%N) - t0) / 1000000 )) -lt 1000 ]; ok $? "hook waited for the network"

# mutants: each broken tracker must be caught by the checks above
if [ -z "${TRACKER_DIR:-}" ] && [ $fail = 0 ]; then
  while IFS='~' read -r label from to; do
    mkdir -p "$W/m"; cp "$H/ai-usage-post.sh" "$H/agent-tracker.sh" "$W/m/"
    M_FROM="$from" M_TO="$to" node -e 'const fs=require("fs"),f=process.argv[1],s=fs.readFileSync(f,"utf8"),a=process.env.M_FROM; if(!s.includes(a))process.exit(3); fs.writeFileSync(f,s.replace(a,()=>process.env.M_TO))' "$W/m/agent-tracker.sh"; ok $? "mutant '$label' no longer applies"
    if TRACKER_DIR="$W/m" bash "$0" >/dev/null 2>&1; then ok 1 "mutant '$label' survived"; fi
  done <<'E3'
no throttle~[ $(( now - prev )) -ge "$MIN" ] || return 0~true
tool input sent~.model, .session_title,~.model, .tool_input.command,
subagent as session row~kind=subagent~kind=session
internal agents posted~[ -n "$aid" ] && [ -n "$atype" ] || return 0~true
stop not ended~else status=completed; ended=true; fi~else status=completed; fi
session end not flagged~status=ended; ended=true~status=ended
exit code follows the send~if [ "${AI_USAGE_SYNC:-0}" = "1" ]; then track "$@" >/dev/null 2>&1~if [ "${AI_USAGE_SYNC:-0}" = "1" ]; then track "$@" >/dev/null 2>&1; exit 1
description not attached~started=$now; name="$DESC"~started=$now
named by queue order~DESC="$(own_name)"; [ -n "$DESC" ] || ~
stop while waiting ends~if waiting; then status=waiting; else status=completed; ended=true; fi~status=completed; ended=true
handback ignored~! tail -n 6 "$t" | grep -q~true || grep -q
finished command still counts~grep -q "<task-id>$id</task-id>\|Successfully stopped task: $id" "$t" || return 0~return 0
no running list~running="$(running_agents)"~running=""
prompt sent as description~.description]~.prompt]
other tools' descriptions~[ "$tool" != Agent ] || describe~describe
not capped~=@&[]-' '_' | cut -c1-80~=@&[]-' '_' | cat
not redacted~printf '%s' "$1" | LC_ALL=C sed -E \~printf '%s' "$1" | LC_ALL=C sed -E -e 'b' \
E3
fi
[ $fail = 0 ] && echo "agent-tracker: ok"
exit $fail
