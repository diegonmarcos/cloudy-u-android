#!/bin/bash
# ai-usage-beacon.sh ensure / hook self-heal: dead -> restarted, alive -> no-op and fast, throttle respected, pid reuse
# (stale loop.pid after a container restart) detected, gated to cloud sessions. tmux and claude are stubs on PATH; no real CLI.
H="$(cd "$(dirname "$0")/.." && pwd)"; B="$H/ai-usage-beacon.sh"; fail=0; n=0
W="$(mktemp -d)"; mkdir -p "$W/bin" "$W/st"
cat > "$W/bin/tmux" <<'E2'
#!/bin/bash
shift 2   # -L socket
case "$1" in
  has-session) [ -f "$FAKE_DIR/cli" ] || exit 1;;
  new-session) echo x >> "$FAKE_DIR/starts"; : > "$FAKE_DIR/cli";;
  kill-server) rm -f "$FAKE_DIR/cli";;
  capture-pane) echo "for shortcuts";;
esac
exit 0
E2
printf '#!/bin/bash\nexit 0\n' > "$W/bin/claude"; chmod +x "$W/bin/tmux" "$W/bin/claude"
export FAKE_DIR="$W" PATH="$W/bin:$PATH" C3_BEACON_DIR="$W/st" CLAUDE_CODE_REMOTE=true; unset C3_USAGE_BEACON C3_BEACON_CHILD
ok() { n=$((n+1)); [ "$1" = 1 ] || { echo "FAIL beacon-ensure: $2"; fail=$((fail+1)); }; }
up() { local i=0; while [ $i -lt 60 ]; do [ -f "$W/cli" ] && kill -0 "$(cat "$W/st/loop.pid" 2>/dev/null)" 2>/dev/null && return 0; sleep 0.25; i=$((i+1)); done; return 1; }
starts() { wc -l < "$W/starts" 2>/dev/null || echo 0; }
ms() { echo $(( $(date +%s%N) / 1000000 )); }
# fastest of 5 runs: the limit is on the script's own cost, one sample on a loaded runner measures the scheduler
best() { local i t0 d m=999999; for i in 1 2 3 4 5; do t0=$(ms); "$@" </dev/null; d=$(($(ms)-t0)); [ $d -lt $m ] && m=$d; done; echo $m; }
# 1 dead -> restarted (loop + CLI)
"$B" ensure force </dev/null; rc=$?; ok $([ $rc = 0 ] && echo 1 || echo 0) "ensure exits 0"
up; ok $([ $? = 0 ] && echo 1 || echo 0) "dead beacon not restarted by ensure"
S1="$(starts)"; P1="$(cat "$W/st/loop.pid")"
# 2 alive -> no-op and fast
d=$(best "$B" ensure force)
ok $([ "$(starts)" = "$S1" ] && [ "$(cat "$W/st/loop.pid")" = "$P1" ] && echo 1 || echo 0) "alive beacon was touched"
ok $([ $d -lt 50 ] && echo 1 || echo 0) "alive ensure took $d ms (>= 50)"
# 3 throttle: kill the loop; a non-forced ensure inside the window must not restart it, after the window it must
kill "$P1"; sleep 0.3; rm -f "$W/cli"
"$B" ensure </dev/null; sleep 1
ok $([ ! -f "$W/cli" ] && echo 1 || echo 0) "throttle ignored: restarted inside 60 s"
d=$(best "$B" ensure); ok $([ $d -lt 50 ] && echo 1 || echo 0) "throttled ensure took $d ms (>= 50)"
echo 1 > "$W/st/ensure.stamp"; "$B" ensure </dev/null; up
ok $([ $? = 0 ] && echo 1 || echo 0) "expired throttle did not restart"
# 4 stale pidfile pointing at an unrelated live process (pid reuse after a container restart)
P2="$(cat "$W/st/loop.pid")"; kill "$P2"; sleep 0.3; rm -f "$W/cli"
sleep 300 & SP=$!; echo "$SP" > "$W/st/loop.pid"
"$B" ensure force </dev/null; up
ok $([ $? = 0 ] && [ "$(cat "$W/st/loop.pid")" != "$SP" ] && echo 1 || echo 0) "reused pid mistaken for the loop"
kill "$SP" 2>/dev/null
# 5 loop alive, CLI gone -> CLI restarted, loop untouched
i=0; while [ -e "$W/st/startcli.lock" ] && [ $i -lt 40 ]; do sleep 0.25; i=$((i+1)); done   # let the loop finish its own CLI start
P3="$(cat "$W/st/loop.pid")"; rm -f "$W/cli"; "$B" ensure force </dev/null
i=0; while [ $i -lt 40 ] && [ ! -f "$W/cli" ]; do sleep 0.25; i=$((i+1)); done
ok $([ -f "$W/cli" ] && [ "$(cat "$W/st/loop.pid")" = "$P3" ] && echo 1 || echo 0) "CLI-only death not repaired"
# 6 gating: disabled / not a cloud session -> nothing starts; SessionStart hook form starts it
kill "$P3"; sleep 0.3; rm -f "$W/cli" "$W/st/loop.pid"
C3_USAGE_BEACON=0 "$B" ensure force </dev/null; env -u CLAUDE_CODE_REMOTE "$B" ensure force </dev/null; sleep 1
ok $([ ! -f "$W/st/loop.pid" ] && [ ! -f "$W/cli" ] && echo 1 || echo 0) "ensure ran while disabled or outside the cloud"
echo '{"source":"resume"}' | "$B" hook; up; ok $([ $? = 0 ] && echo 1 || echo 0) "SessionStart hook did not start the beacon"
# cleanup (own pidfile only)
kill "$(cat "$W/st/loop.pid" 2>/dev/null)" 2>/dev/null; rm -rf "$W"
echo "beacon-ensure: $n cases, $fail failed"; [ "$fail" = 0 ]
