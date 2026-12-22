#!/bin/bash
# ai-usage-post.sh session heartbeat (#2219) against a fake local endpoint: one post per session event with session_id,
# agent, repo and time; ended only on SessionEnd; silent; never waits for the network. No real endpoint or credential.
H="$(cd "$(dirname "$0")/.." && pwd)"; P="$H/ai-usage-post.sh"; fail=0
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
unset C3_BEACON_CHILD CLAUDE_PROJECT_DIR
ok() { [ "$1" = 0 ] || { echo "FAIL usage-heartbeat: $2"; fail=1; }; }
run() { : > "$W/log"; printf '{"session_id":"s-1","cwd":"%s","hook_event_name":"%s"%s}' "$1" "$2" "${3:-}" | AI_USAGE_SYNC=1 bash "$P" > "$W/out" 2>&1; ok $? "$2 exit code"; [ ! -s "$W/out" ]; ok $? "$2 printed output"; }
body() { sed -n 's/^POST \/ai\/usage\/claude //p' "$W/log" | jq -r "$1" 2>/dev/null; }
for ev in SessionStart UserPromptSubmit Stop SessionEnd; do
  want=null; [ $ev != SessionEnd ] || want=true
  run "$W/clone" $ev
  [ "$(body '[.session_id,.agent,.repo,.host,(.observed_at|type),(.ended|tostring)]|join(" ")')" = "s-1 claude my-repo h1 number $want" ]; ok $? "$ev body: $(cat "$W/log")"
  ! grep -q sekret "$W/log"; ok $? "$ev leaked the remote URL"
done
run "$W/plain-dir" Stop; [ "$(body .repo)" = plain-dir ]; ok $? "repo falls back to the project dir name"
run "$W/clone" StopFailure ',"error":"rate_limit"'; [ "$(body .rate_limited)" = true ]; ok $? "StopFailure(rate_limit) no longer posts"
run "$W/clone" PostToolUse; [ ! -s "$W/log" ]; ok $? "an unwired event posted"
C3_BEACON_CHILD=1 run "$W/clone" Stop; [ ! -s "$W/log" ]; ok $? "the beacon's own CLI posted"
# a hanging endpoint never delays the hook (detached send)
t0=$(date +%s%N); printf '{"session_id":"s-1","hook_event_name":"Stop"}' | C3_AI_USAGE_MESH_URL="$U/slow" C3_AI_USAGE_URL="$U/slow" bash "$P"; rc=$?
[ $rc = 0 ] && [ $(( ($(date +%s%N) - t0) / 1000000 )) -lt 1000 ]; ok $? "hook waited for the network"
[ $fail = 0 ] && echo "usage-heartbeat: ok"
exit $fail
