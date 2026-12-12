#!/bin/bash
# relay-inbox.sh (#1795, #2065): mesh path, non-mesh (cloud) path, no token, relay down, lease winner, reply routing,
# token never in argv/output, exit 0 and under 5 s; #2065 watch (Monitor) mode: public route with the read token in its
# own header, one loop per session (lock), fallback to the send_later check, route probe. curl is stubbed on PATH (no
# server is started).
H="$(cd "$(dirname "$0")/.." && pwd)"; fail=0; n=0
W="$(mktemp -d)"; mkdir -p "$W/bin"
cat > "$W/bin/curl" <<'EOF2'
#!/bin/bash
# stub: argv -> FAKE_LOG, the -K - config (headers) -> FAKE_CFG; -o FILE and -w CODE honoured; poll answers can be a
# sequence (FAKE_SEQ dir with files 1, 2, ...; after the last one the relay "goes away": exit 7 / code 000)
printf '%s\n' "$*" >> "$FAKE_LOG"; cat >> "${FAKE_CFG:-/dev/null}"
o=""; w=""; prev=""; for a in "$@"; do case "$prev" in -o) o="$a";; -w) w="$a";; esac; prev="$a"; u="$a"; done
emit() { local code="$1" body="$2"; if [ -n "$o" ] && [ "$o" != /dev/null ]; then printf '%s' "$body" > "$o"; else printf '%s' "$body"; fi
  [ -n "$w" ] && printf '%s' "$code"; [ "$code" = 200 ] || { [ -z "$w" ] && exit 22; }; exit 0; }
down() { [ -n "$w" ] && printf '000'; exit 7; }
case "$u" in
  http://mcp.test/*) # cloud-infra-mcp stub: the relay path is inside the JSON-RPC body; the answer is MCP-wrapped (SSE)
    [ "${FAKE_MCP:-up}" = up ] || down
    case "$*" in *"/c3bot-relay/health"*) b='{"ok":true,"transports":["poll"]}';; *"/c3bot-relay/claim"*) b="${FAKE_CLAIM:-}";;
      *) if [ -n "${FAKE_SEQ:-}" ]; then i=$(( $(cat "$FAKE_SEQ/n" 2>/dev/null || echo 0) + 1 )); echo "$i" > "$FAKE_SEQ/n"; [ -f "$FAKE_SEQ/$i" ] || down; b="$(cat "$FAKE_SEQ/$i")"; else b="${FAKE_POLL:-}"; fi;; esac
    printf 'data: '; node -e 'process.stdout.write(JSON.stringify({result:{content:[{type:"text",text:process.argv[1]}]}}))' "$b"; printf '\n'; exit 0;;
  http://pub.test/*/health) [ "${FAKE_PUB:-down}" = up ] && emit 200 '{"ok":true,"transports":["ws","sse","poll"]}'; down;;
  */c3bot-relay/health) [ "${FAKE_HEALTH:-up}" = up ] && exit 0; [ "$FAKE_HEALTH" = slow ] && sleep 10; exit 7;;
  */claim) emit 200 "${FAKE_CLAIM:-}";;
  */poll*)
    if [ -n "${FAKE_SEQ:-}" ]; then i=$(( $(cat "$FAKE_SEQ/n" 2>/dev/null || echo 0) + 1 )); echo "$i" > "$FAKE_SEQ/n"
      [ -f "$FAKE_SEQ/$i" ] || down; emit "${FAKE_CODE:-200}" "$(cat "$FAKE_SEQ/$i")"; fi
    emit "${FAKE_CODE:-200}" "${FAKE_POLL:-}";;
esac
EOF2
chmod +x "$W/bin/curl"
TOKV="tok-$(date +%s%N)-secret"
run() { # dir tag [VAR=value...] [subcommand] ; prints hook stdout (token and cloud flag unset unless given)
  local d="$1" tag="$2" ev=() av=(); shift 2
  for x in "$@"; do case "$x" in *=*) ev+=("$x");; *) av+=("$x");; esac; done; set -- "${ev[@]}"
  env -u C3BOT_RELAY_TOKEN -u C3BOT_RELAY_READ_TOKEN -u FLEET_BEARER -u AUTHELIA_BEARER_TOKEN -u CLAUDE_CODE_REMOTE PATH="$W/bin:$PATH" FAKE_LOG="$W/argv.log" FAKE_CFG="$W/cfg.log" \
    C3BOT_RELAY_DIR="$d" C3BOT_SESSION_TAG="$tag" C3BOT_RELAY_URL=http://relay.test C3BOT_RELAY_PUBLIC_URL=http://pub.test/c3bot-relay C3BOT_RELAY_WATCH=0 "$@" \
    bash "$H/relay-inbox.sh" "${av[@]}" < /dev/null; }
# watch mode (no 4.5 s wrapper): same env, a hard 30 s cap so a broken loop fails the test instead of hanging it
runw() { local d="$1" tag="$2"; shift 2
  env -u C3BOT_RELAY_TOKEN -u C3BOT_RELAY_READ_TOKEN -u FLEET_BEARER -u AUTHELIA_BEARER_TOKEN -u CLAUDE_CODE_REMOTE PATH="$W/bin:$PATH" FAKE_LOG="$W/argv.log" FAKE_CFG="$W/cfg.log" \
    C3BOT_RELAY_DIR="$d" C3BOT_SESSION_TAG="$tag" C3BOT_RELAY_URL=http://relay.test C3BOT_RELAY_PUBLIC_URL=http://pub.test/c3bot-relay C3BOT_WATCH_DOWN_S=0 "$@" \
    timeout 30 bash "$H/relay-inbox.sh" watch < /dev/null; }
sent() { env C3BOT_RELAY_DIR="$1" C3BOT_SESSION_TAG="$2" bash "$H/relay-inbox.sh" sent "$3"; }
ck() { n=$((n+1)); if eval "$2"; then :; else echo "FAIL relay-inbox: $1"; fail=$((fail+1)); fi; }
P='{"messages":[{"id":11,"message_id":501,"text":"plain one"},{"id":12,"message_id":502,"text":"reply to A","reply_to_message":{"message_id":900,"text":"[c3:AAAAAA] done"}},{"id":13,"message_id":503,"text":"reply to B by log","reply_to_message":{"message_id":777,"text":"status"}},{"id":14,"message_id":504,"text":"reply to B by tag","reply_to_message":{"message_id":778,"text":"[c3:BBBBBB] x"}}],"cursor":14}'

# 1 mesh path: holder A gets the plain message and its own reply; cursor saved; token never on argv or stdout
D="$W/a"; mkdir -p "$D"; : > "$W/argv.log"
o="$(run "$D" c3:AAAAAA C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"holder":"c3:AAAAAA"}' FAKE_POLL="$P")"; rc=$?
ck "mesh exit 0" '[ $rc = 0 ]'
ck "mesh injects additionalContext" 'printf "%s" "$o" | grep -q additionalContext'
ck "mesh holder gets plain message" 'printf "%s" "$o" | grep -q "plain one"'
ck "mesh reply by tag goes to A" 'printf "%s" "$o" | grep -q "reply to A"'
ck "mesh reply tagged for B not shown to A" '! printf "%s" "$o" | grep -q "reply to B by tag"'
ck "cursor saved" '[ "$(cat "$D/c3bot-relay-cursor")" = 14 ]'
ck "poll used after=0&wait=0" 'grep -q "poll?after=0&wait=0" "$W/argv.log"'
ck "token never in argv" '! grep -q "$TOKV" "$W/argv.log"'
ck "token never printed" '! printf "%s" "$o" | grep -q "$TOKV"'
# second run: nothing new -> silent, polls after the saved cursor
: > "$W/argv.log"; o="$(run "$D" c3:AAAAAA C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"holder":"c3:AAAAAA"}' FAKE_POLL='{"messages":[],"cursor":14}')"
ck "nothing new is silent" '[ -z "$o" ]'
ck "poll after saved cursor" 'grep -q "poll?after=14" "$W/argv.log"'

# 2 lease: one winner. B is not the holder -> no plain message; B gets the reply addressed to it through its sent log
D="$W/b"; mkdir -p "$D"
sent "$D" c3:BBBBBB 777 >/dev/null; ck "sent logs the id with the tag" 'grep -qx "777 c3:BBBBBB" "$D/c3bot-relay-sent.log"'
o="$(run "$D" c3:BBBBBB C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"holder":"c3:AAAAAA"}' FAKE_POLL="$P")"
ck "non-holder does not get the plain message" '! printf "%s" "$o" | grep -q "plain one"'
ck "reply routed to B by sent log" 'printf "%s" "$o" | grep -q "reply to B by log"'
ck "reply tagged for B goes to B" 'printf "%s" "$o" | grep -q "reply to B by tag"'
ck "reply for A not shown to B" '! printf "%s" "$o" | grep -q "reply to A"'

# 3 shared host: A and B share one dir/cursor; B runs first, A still gets what was not B's (pending file)
D="$W/shared"; mkdir -p "$D"; sent "$D" c3:BBBBBB 777 >/dev/null
o="$(run "$D" c3:BBBBBB C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"holder":"c3:AAAAAA"}' FAKE_POLL="$P")"
ck "shared host: B takes only its reply" 'printf "%s" "$o" | grep -q "reply to B by log" && ! printf "%s" "$o" | grep -q "plain one"'
o="$(run "$D" c3:AAAAAA C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"holder":"c3:AAAAAA"}' FAKE_POLL='{"messages":[],"cursor":14}')"
ck "shared host: A gets the plain message and its reply from pending" 'printf "%s" "$o" | grep -q "plain one" && printf "%s" "$o" | grep -q "reply to A" && ! printf "%s" "$o" | grep -q "reply to B"'
o="$(run "$D" c3:AAAAAA C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"holder":"c3:AAAAAA"}' FAKE_POLL='{"messages":[],"cursor":14}')"
ck "shared host: delivered once" '[ -z "$o" ]'

ck "shared host: B's tagged reply also to B, not A" '! printf "%s" "$o" | grep -q "reply to B by tag"'
# 3b relay shapes (orchestrator spec): events[] with seq/type, reply_to as an id or object, claim granted:false
D="$W/shape"; mkdir -p "$D"; sent "$D" c3:BBBBBB 777
E='{"ok":true,"head":23,"cursor":23,"events":[{"seq":20,"type":"telegram.message","message_id":601,"text":"ev plain"},{"seq":21,"type":"relay.ack","text":"not an owner msg"},{"seq":22,"type":"telegram.message","message_id":602,"text":"ev reply B","reply_to":777},{"seq":23,"type":"telegram.message","message_id":603,"text":"ev reply A","reply_to":{"message_id":905,"text":"[c3:AAAAAA] hi"}}]}'
o="$(run "$D" c3:BBBBBB C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"ok":true,"granted":false,"holder":"c3:AAAAAA","expiresAt":1}' FAKE_POLL="$E")"
ck "events: B gets reply by numeric reply_to" 'printf "%s" "$o" | grep -q "ev reply B"'
ck "events: granted:false gets no plain message" '! printf "%s" "$o" | grep -q "ev plain"'
ck "events: non-message types are skipped" '! printf "%s" "$o" | grep -q "not an owner msg"'
ck "events: cursor = relay cursor" '[ "$(cat "$D/c3bot-relay-cursor")" = 23 ]'
o="$(run "$D" c3:AAAAAA C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"ok":true,"granted":true,"holder":"c3:AAAAAA","renewed":true,"expiresAt":1}' FAKE_POLL='{"ok":true,"head":23,"cursor":23,"events":[]}')"
ck "events: granted holder A gets plain + its reply from pending" 'printf "%s" "$o" | grep -q "ev plain" && printf "%s" "$o" | grep -q "ev reply A" && ! printf "%s" "$o" | grep -q "ev reply B" && ! printf "%s" "$o" | grep -q "not an owner"'
o="$(run "$D" c3:AAAAAA C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"ok":false}' FAKE_POLL='{"ok":true,"cursor":23,"events":[]}')"
ck "claim failed: nothing delivered" '[ -z "$o" ]'
ck "tag fits relay session regex" 'printf "%s" "$(env C3BOT_RELAY_DIR="$D" C3BOT_SESSION_TAG="c3:bad tag/x" bash "$H/relay-inbox.sh" tag)" | grep -qxE "[A-Za-z0-9_.:-]{1,128}"'
# 3c real relay event: reply target in update.message.reply_to_message; telegram.sent fills the sent log
D="$W/real"; mkdir -p "$D"
X='{"ok":true,"head":33,"cursor":33,"events":[{"seq":30,"type":"telegram.sent","chat_id":1,"text":"[c3:BBBBBB] build green","message_ids":[880]},{"seq":31,"type":"telegram.message","source":"telegram","update_id":9,"chat_id":1,"from":{"id":1,"username":"o","name":"O"},"message_id":701,"text":"real reply B","date":1,"update":{"update_id":9,"message":{"message_id":701,"text":"real reply B","reply_to_message":{"message_id":880}}}},{"seq":32,"type":"telegram.message","message_id":702,"text":"real edit A","update":{"edited_message":{"message_id":702,"reply_to_message":{"message_id":881,"text":"[c3:AAAAAA] hi"}}}},{"seq":33,"type":"telegram.message","message_id":703,"text":"real plain","update":{"message":{"message_id":703}}}]}'
o="$(run "$D" c3:BBBBBB C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"ok":true,"granted":false,"holder":"c3:AAAAAA"}' FAKE_POLL="$X")"
ck "real: telegram.sent tagged B logs 880 for B" 'grep -qx "880 c3:BBBBBB" "$D/c3bot-relay-sent.log"'
ck "real: B gets the reply to 880 via update.message" 'printf "%s" "$o" | grep -q "real reply B" && printf "%s" "$o" | grep -q "reply to 880"'
ck "real: B gets neither the edit for A nor the plain" '! printf "%s" "$o" | grep -q "real edit A" && ! printf "%s" "$o" | grep -q "real plain"'
o="$(run "$D" c3:AAAAAA C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"ok":true,"granted":true,"holder":"c3:AAAAAA"}' FAKE_POLL='{"ok":true,"cursor":33,"events":[]}')"
ck "real: holder A gets its edited reply and the plain, not B's" 'printf "%s" "$o" | grep -q "real edit A" && printf "%s" "$o" | grep -q "real plain" && ! printf "%s" "$o" | grep -q "real reply B"'
# 4 no token on a mesh host: silent, no poll
D="$W/c"; mkdir -p "$D"; : > "$W/argv.log"
o="$(run "$D" c3:CCCCCC FAKE_POLL="$P")"; rc=$?
ck "no token: exit 0 and silent" '[ $rc = 0 ] && [ -z "$o" ]'
ck "no token: no poll" '! grep -q poll "$W/argv.log"'

# 5 relay down off a cloud container: silent; in a cloud container: the send_later instruction
o="$(run "$D" c3:CCCCCC C3BOT_RELAY_TOKEN="$TOKV" FAKE_HEALTH=down)"; rc=$?
ck "relay down local: exit 0 and silent" '[ $rc = 0 ] && [ -z "$o" ]'
o="$(run "$D" c3:CCCCCC FAKE_HEALTH=down CLAUDE_CODE_REMOTE=true)"; rc=$?
ck "cloud path: exit 0" '[ $rc = 0 ]'
ck "cloud path: no relay loop, one c3-bot message" 'printf "%s" "$o" | grep -q "NO relay loop" && ! printf "%s" "$o" | grep -q "delay_minutes" && ! printf "%s" "$o" | grep -q "docker_exec" && printf "%s" "$o" | grep -q "ONE c3-bot message"'
ck "cloud path: tagged and never repeats" 'printf "%s" "$o" | grep -q "\[c3:CCCCCC\]" && printf "%s" "$o" | grep -q "never repeat"'
ck "cloud path: valid JSON" 'printf "%s" "$o" | node -e "let s=\"\";process.stdin.on(\"data\",d=>s+=d).on(\"end\",()=>JSON.parse(s))"'

# 6 deadline: a hanging relay still returns in under 5 s with exit 0
s=$(date +%s%N); o="$(run "$D" c3:CCCCCC FAKE_HEALTH=slow C3BOT_RELAY_TOKEN="$TOKV")"; rc=$?; e=$(( ($(date +%s%N)-s)/1000000 ))
ck "hang: exit 0 under 5 s (${e} ms)" '[ $rc = 0 ] && [ $e -lt 5000 ]'
# 7 disabled
o="$(run "$D" c3:CCCCCC C3BOT_RELAY=0 C3BOT_RELAY_TOKEN="$TOKV" FAKE_POLL="$P")"; ck "C3BOT_RELAY=0 is silent" '[ -z "$o" ]'
# 8 session tag from the SessionStart JSON
o="$(echo '{"session_id":"session_01NDsNpzm1"}' | env C3BOT_RELAY_DIR="$W/t" bash -c '_C3_RELAY_INNER=1 _C3_RELAY_IN="$(cat)" bash "$0" tag' "$H/relay-inbox.sh")"
ck "tag from session_id" '[ "$o" = c3:01NDsN ]'
# ---- #2065 instant push: Monitor watcher, public route, one loop, fallback
READV="read-$(date +%s%N)-scoped"; FLEETV="fleet-$(date +%s%N)-bearer"
NOWMS=$(( $(date +%s) * 1000 ))
# 9 SessionStart on a cloud container: read token + fleet bearer + public route up -> ONE Monitor instruction, no send_later
D="$W/w9"; mkdir -p "$D"; : > "$W/argv.log"; : > "$W/cfg.log"
o="$(run "$D" c3:WWWWWW FAKE_HEALTH=down CLAUDE_CODE_REMOTE=true C3BOT_RELAY_WATCH=1 C3BOT_RELAY_READ_TOKEN="$READV" AUTHELIA_BEARER_TOKEN="$FLEETV" FAKE_PUB=up)"; rc=$?
ck "cloud+token: exit 0" '[ $rc = 0 ]'
ck "cloud+token: Monitor instruction with the watch command and tag" 'printf "%s" "$o" | grep -q "Arm exactly ONE Monitor" && printf "%s" "$o" | grep -q "C3BOT_SESSION_TAG=c3:WWWWWW bash" && printf "%s" "$o" | grep -q "relay-inbox.sh\\\\\" watch"'
ck "cloud+token: public route named" 'printf "%s" "$o" | grep -q "public route"'
ck "cloud+token: no send_later loop armed beside it" '! printf "%s" "$o" | grep -q "delay_minutes"'
ck "cloud+token: valid JSON" 'printf "%s" "$o" | node -e "let s=\"\";process.stdin.on(\"data\",d=>s+=d).on(\"end\",()=>JSON.parse(s))"'
ck "cloud+token: public health asked with both headers" 'grep -q "X-Relay-Authorization: Bearer $READV" "$W/cfg.log" && grep -q "Authorization: Bearer $FLEETV" "$W/cfg.log"'
ck "cloud+token: tokens never in argv" '! grep -q "$READV" "$W/argv.log" && ! grep -q "$FLEETV" "$W/argv.log"'
ck "cloud+token: tokens never printed" '! printf "%s" "$o" | grep -q "$READV" && ! printf "%s" "$o" | grep -q "$FLEETV"'
# 10 fallback: no read token -> the send_later check (reason given); token but route down -> send_later; never the Monitor
o="$(run "$D" c3:WWWWWW FAKE_HEALTH=down CLAUDE_CODE_REMOTE=true C3BOT_RELAY_WATCH=1 AUTHELIA_BEARER_TOKEN="$FLEETV" FAKE_PUB=up)"
ck "no read token: no loop (no send_later, no Monitor)" '! printf "%s" "$o" | grep -q "delay_minutes" && printf "%s" "$o" | grep -q "C3BOT_RELAY_READ_TOKEN" && ! printf "%s" "$o" | grep -q "Arm exactly ONE Monitor"'
o="$(run "$D" c3:WWWWWW FAKE_HEALTH=down CLAUDE_CODE_REMOTE=true C3BOT_RELAY_WATCH=1 C3BOT_RELAY_READ_TOKEN="$READV" AUTHELIA_BEARER_TOKEN="$FLEETV" FAKE_PUB=down)"
ck "route down: no loop (no send_later, no Monitor)" '! printf "%s" "$o" | grep -q "delay_minutes" && printf "%s" "$o" | grep -q "neither the mesh nor the public" && ! printf "%s" "$o" | grep -q "Arm exactly ONE Monitor"'
ck "fallback arms nothing that posts to the chat" 'printf "%s" "$o" | grep -q "Do NOT arm a send_later relay check, a scheduled task or a Monitor"'
# 11 route probe
o="$(run "$D" c3:WWWWWW FAKE_HEALTH=down C3BOT_RELAY_READ_TOKEN="$READV" FLEET_BEARER="$FLEETV" FAKE_PUB=up route)"; ck "route: public" '[ "$o" = public ]'
o="$(run "$D" c3:WWWWWW FAKE_HEALTH=down C3BOT_RELAY_READ_TOKEN="$READV" FAKE_PUB=up route)"; ck "route: none without the fleet bearer" '[ "$o" = none ]'
o="$(run "$D" c3:WWWWWW C3BOT_RELAY_TOKEN="$TOKV" route)"; ck "route: mesh first" '[ "$o" = mesh ]'
# 12 mesh SessionStart: the same Monitor on the mesh URL (nothing new still names it)
o="$(run "$D" c3:WWWWWW C3BOT_RELAY_WATCH=1 C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"granted":true,"holder":"c3:WWWWWW"}' FAKE_POLL='{"ok":true,"cursor":0,"events":[]}')"
ck "mesh: Monitor instruction on the mesh route" 'printf "%s" "$o" | grep -q "mesh route" && printf "%s" "$o" | grep -q "Arm exactly ONE Monitor"'
# 13 watch on the public route: lines per routed message, backfill window, routing, cursor, headers, no token leak
D="$W/w13"; mkdir -p "$D" "$W/seq13"; : > "$W/argv.log"; : > "$W/cfg.log"
echo '{"ok":true,"head":40,"cursor":40,"events":[]}' > "$W/seq13/1"
printf '{"ok":true,"head":42,"cursor":42,"events":[{"seq":39,"ts":1,"type":"telegram.message","message_id":790,"text":"too old"},{"seq":41,"ts":%s,"type":"telegram.message","message_id":801,"text":"hello\\nnow"},{"seq":42,"ts":%s,"type":"telegram.message","message_id":802,"text":"for B","reply_to":{"message_id":9,"text":"[c3:BBBBBB] q"}}]}' "$NOWMS" "$NOWMS" > "$W/seq13/2"
printf '{"ok":true,"head":43,"cursor":43,"events":[{"seq":43,"ts":%s,"type":"telegram.message","message_id":803,"text":"reply to me","reply_to":{"message_id":10,"text":"[c3:WWWWWW] done?"}}]}' "$NOWMS" > "$W/seq13/3"
s0=$(date +%s%N)
o="$(runw "$D" c3:WWWWWW CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=up C3BOT_RELAY_READ_TOKEN="$READV" AUTHELIA_BEARER_TOKEN="$FLEETV" FAKE_SEQ="$W/seq13" FAKE_CLAIM='{"ok":true,"granted":true,"holder":"c3:WWWWWW"}')"; rc=$?
e=$(( ($(date +%s%N)-s0)/1000000 ))
ck "watch: exits 0 when the route goes away (${e} ms)" '[ $rc = 0 ]'
ck "watch: armed on the public route" 'printf "%s" "$o" | grep -q "armed on the public route (long-poll 25s)"'
ck "watch: one line for the plain message, newlines folded" 'printf "%s\n" "$o" | grep -qx "C3BOT \[c3:WWWWWW\] owner message id 801: hello / now"'
ck "watch: reply to this session delivered" 'printf "%s" "$o" | grep -q "owner message id 803 (reply to 10): reply to me"'
ck "watch: reply for another session not delivered" '! printf "%s" "$o" | grep -q "for B"'
ck "watch: backfill skips messages older than 15 minutes" '! printf "%s" "$o" | grep -q "too old"'
ck "watch: per-session cursor saved" '[ "$(cat "$D/c3bot-relay-cursor.watch.c3_WWWWWW")" = 43 ]'
ck "watch: shared cursor untouched" '[ ! -e "$D/c3bot-relay-cursor" ]'
ck "watch: long-polls the public URL with wait=25" 'grep -q "http://pub.test/c3bot-relay/poll?after=42&wait=25" "$W/argv.log"'
ck "watch: claims the lease on the public route" 'grep -q "http://pub.test/c3bot-relay/claim" "$W/argv.log"'
ck "watch: read token in X-Relay-Authorization, fleet bearer in Authorization" 'grep -q "X-Relay-Authorization: Bearer $READV" "$W/cfg.log" && grep -q "^header = \"Authorization: Bearer $FLEETV\"" "$W/cfg.log"'
ck "watch: tokens never in argv" '! grep -q "$READV" "$W/argv.log" && ! grep -q "$FLEETV" "$W/argv.log" && ! grep -q "token=" "$W/argv.log"'
ck "watch: tokens never printed" '! printf "%s" "$o" | grep -q "$READV" && ! printf "%s" "$o" | grep -q "$FLEETV"'
ck "watch: exits with FALLBACK when the route stays down, no loop replaces it" 'printf "%s" "$o" | tail -1 | grep -q "FALLBACK" && printf "%s" "$o" | tail -1 | grep -q "no fallback loop"'
ck "watch: lock released after exit" 'flock -n "$D/c3bot-relay-watch.c3_WWWWWW.lock" true'
# 14 one loop: a second watcher for the same session refuses to start while the first holds the lock
o="$( ( exec 9>"$D/c3bot-relay-watch.c3_WWWWWW.lock"; flock 9; runw "$D" c3:WWWWWW CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=up C3BOT_RELAY_READ_TOKEN="$READV" AUTHELIA_BEARER_TOKEN="$FLEETV" ) )"
ck "one loop: second watcher exits at once" 'printf "%s" "$o" | grep -q "already runs for this session" && ! printf "%s" "$o" | grep -q "armed"'
o="$( ( exec 9>"$D/c3bot-relay-watch.c3_WWWWWW.lock"; flock 9; mkdir -p "$W/seq14"; runw "$D" c3:OTHER1 CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=up C3BOT_RELAY_READ_TOKEN="$READV" AUTHELIA_BEARER_TOKEN="$FLEETV" FAKE_SEQ="$W/seq14" ) )"
ck "one loop per session: another session still starts" 'printf "%s" "$o" | grep -q "armed on the public route"'
# 15 watch fallback: no route -> FALLBACK line, exit at once; refused credentials -> FALLBACK
o="$(runw "$W/w15" c3:WWWWWW CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=down)"; rc=$?
ck "watch without token: FALLBACK and exit 0" '[ $rc = 0 ] && printf "%s" "$o" | grep -q "FALLBACK: no relay token" && ! printf "%s" "$o" | grep -q armed'
o="$(runw "$W/w15" c3:WWWWWW CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=down C3BOT_RELAY_READ_TOKEN="$READV" FLEET_BEARER="$FLEETV")"
ck "watch with token, route down: FALLBACK" 'printf "%s" "$o" | grep -q "FALLBACK: the relay route does not answer"'
mkdir -p "$W/seq15"; echo '{"ok":true,"head":5,"cursor":5,"events":[]}' > "$W/seq15/1"; echo '{"ok":false}' > "$W/seq15/2"
o="$(runw "$W/w15" c3:WWWWWW FAKE_PUB=up FAKE_HEALTH=down C3BOT_RELAY_READ_TOKEN="$READV" FLEET_BEARER="$FLEETV" FAKE_SEQ="$W/seq15" FAKE_CODE=401)"
ck "watch: refused credentials -> FALLBACK" 'printf "%s" "$o" | grep -q "refused the credentials (HTTP 401)"'
# 16 watch on the mesh: relay token as the only header, wait=50, starts from the shared cursor
D="$W/w16"; mkdir -p "$D" "$W/seq16"; echo 7 > "$D/c3bot-relay-cursor"; : > "$W/argv.log"; : > "$W/cfg.log"
printf '{"ok":true,"head":8,"cursor":8,"events":[{"seq":8,"ts":%s,"type":"telegram.message","message_id":901,"text":"mesh hi"}]}' "$NOWMS" > "$W/seq16/1"
o="$(runw "$D" c3:MMMMMM C3BOT_RELAY_TOKEN="$TOKV" FAKE_SEQ="$W/seq16" FAKE_CLAIM='{"ok":true,"granted":true,"holder":"c3:MMMMMM"}')"
ck "watch mesh: armed, message line" 'printf "%s" "$o" | grep -q "armed on the mesh route (long-poll 50s)" && printf "%s" "$o" | grep -q "owner message id 901: mesh hi"'
ck "watch mesh: polls after the shared cursor on the mesh URL" 'grep -q "http://relay.test/c3bot-relay/poll?after=7&wait=50" "$W/argv.log"'
ck "watch mesh: one Authorization header, no X-Relay header" '! grep -q X-Relay "$W/cfg.log" && grep -q "Authorization: Bearer $TOKV" "$W/cfg.log"'
ck "watch mesh: token never in argv or output" '! grep -q "$TOKV" "$W/argv.log" && ! printf "%s" "$o" | grep -q "$TOKV"'
# 17 #2087 poll answers: routed to the session that sent the poll ([c3:tag] in the question, else the poll message id it logged)
D="$W/p17"; mkdir -p "$D"; sent "$D" c3:BBBBBB 950 >/dev/null
PA='{"ok":true,"head":56,"cursor":56,"events":[{"seq":50,"type":"telegram.poll_answer","poll_id":"P1","option_ids":[0],"options":["Approve"],"from":{"id":1},"chat_id":-100,"thread_id":27,"poll_message_id":951,"question":"[c3:AAAAAA] Deploy api to prod?"},{"seq":51,"type":"telegram.poll_answer","poll_id":"P2","option_ids":[1,2],"options":["Deny","Later"],"chat_id":-100,"thread_id":5,"poll_message_id":952,"question":"[c3:BBBBBB] Which\nstack?"},{"seq":52,"type":"telegram.poll_answer","poll_id":"P3","option_ids":[0],"options":["Yes"],"poll_message_id":950,"question":"no tag here"},{"seq":53,"type":"telegram.poll_answer","poll_id":"P4","option_ids":[],"options":[],"poll_message_id":953,"question":"[c3:AAAAAA] retracted"},{"seq":54,"type":"cloudchat.poll_answer","source":"cloud-chat","poll_id":"C1","option_ids":[2],"options":["Later"],"poll_message_id":null,"question":"[c3:AAAAAA] From the phone?"},{"seq":55,"type":"telegram.poll_answer","poll_id":"P5","option_ids":[0],"options":["Ok"],"poll_message_id":999,"question":"untagged unknown"},{"seq":56,"type":"cloudchat.poll_answer","source":"cloud-si","poll_id":"S1","option_ids":[0],"options":["Approve"],"poll_message_id":954,"question":"[c3:AAAAAA] From Cloud SI?"}]}'
o="$(run "$D" c3:AAAAAA C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"ok":true,"granted":true,"holder":"c3:AAAAAA"}' FAKE_POLL="$PA")"
ck "poll: A gets its answer (SessionStart text; the exact line is checked in watch mode)" 'printf "%s\n" "$o" | grep -q "owner poll answer to message id 951 (.*\[c3:AAAAAA\] Deploy api to prod?.*): Approve"'
ck "poll: A gets the Cloud Chat answer marked as such, unknown message id as ?" 'printf "%s\n" "$o" | grep -q "owner poll answer (Cloud Chat) to message id ? (.*From the phone?.*): Later"'
ck "poll: a Cloud SI vote is marked (Cloud SI), not (Cloud Chat)" 'printf "%s\n" "$o" | grep -q "owner poll answer (Cloud SI) to message id 954 (.*From Cloud SI.*): Approve"'
ck "poll: B poll (tag in question) not shown to A" '! printf "%s" "$o" | grep -q "Which"'
ck "poll: B poll (id in B sent log) not shown to A" '! printf "%s" "$o" | grep -q "no tag here"'
ck "poll: retracted vote is not delivered" '! printf "%s" "$o" | grep -q "retracted"'
ck "poll: an untagged unknown poll goes to the lease holder" 'printf "%s" "$o" | grep -q "untagged unknown"'
o="$(run "$D" c3:BBBBBB C3BOT_RELAY_TOKEN="$TOKV" FAKE_CLAIM='{"ok":true,"granted":false,"holder":"c3:AAAAAA"}' FAKE_POLL='{"ok":true,"cursor":55,"events":[]}')"
ck "poll: B gets its tagged answer from pending, several options joined" 'printf "%s\n" "$o" | grep -q "owner poll answer to message id 952 (.*Which / stack?.*): Deny, Later"'
ck "poll: B gets the answer for the poll id it logged" 'printf "%s" "$o" | grep -q "no tag here"'
ck "poll: B is not given A's answers" '! printf "%s" "$o" | grep -q "Deploy api" && ! printf "%s" "$o" | grep -q "untagged unknown"'
# watch mode prints the same line
D="$W/p17w"; mkdir -p "$D" "$W/seq17"; echo 54 > "$D/c3bot-relay-cursor"
printf '{"ok":true,"head":60,"cursor":60,"events":[{"seq":60,"ts":%s,"type":"cloudchat.poll_answer","source":"cloud-chat","options":["Approve"],"poll_message_id":null,"question":"[c3:PPPPPP] Delete db?"},{"seq":61,"ts":%s,"type":"telegram.poll_answer","options":["Deny"],"poll_message_id":70,"question":"[c3:QQQQQQ] other"}]}' "$NOWMS" "$NOWMS" > "$W/seq17/1"
o="$(runw "$D" c3:PPPPPP C3BOT_RELAY_TOKEN="$TOKV" FAKE_SEQ="$W/seq17" FAKE_CLAIM='{"ok":true,"granted":false,"holder":"c3:ZZZZZZ"}')"
ck "poll watch: line for the tagged session even without the lease" 'printf "%s\n" "$o" | grep -qx "C3BOT \[c3:PPPPPP\] owner poll answer (Cloud Chat) to message id ? (\"\[c3:PPPPPP\] Delete db?\"): Approve"'
ck "poll watch: another session answer not printed" '! printf "%s" "$o" | grep -q "other"'
# 18 #2100 mcp route: fleet bearer only (no relay/read token), the relay read through cloud-infra-mcp
D="$W/m18"; mkdir -p "$D" "$W/seq18"; : > "$W/argv.log"; : > "$W/cfg.log"
runm() { local d="$1" tag="$2"; shift 2; run "$d" "$tag" CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=down C3BOT_RELAY_MCP_URL=http://mcp.test/mcp AUTHELIA_BEARER_TOKEN="$FLEETV" "$@"; }
o="$(runm "$D" c3:MCPMCP route)"; ck "mcp: route prints mcp with the fleet bearer and no tokens" '[ "$o" = mcp ]'
o="$(runm "$D" c3:MCPMCP route FAKE_MCP=down)"; ck "mcp: route none when cloud-infra-mcp does not answer" '[ "$o" = none ]'
o="$(run "$D" c3:MCPMCP CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=down C3BOT_RELAY_MCP_URL=http://mcp.test/mcp route)"; ck "mcp: route none without the fleet bearer" '[ "$o" = none ]'
o="$(runm "$D" c3:MCPMCP C3BOT_RELAY_WATCH=1)"
ck "mcp: SessionStart prints the Monitor instruction for the mcp route" 'printf "%s" "$o" | grep -q "mcp route" && printf "%s" "$o" | grep -q "Arm exactly ONE Monitor" && printf "%s" "$o" | grep -q "C3BOT_SESSION_TAG=c3:MCPMCP bash"'
ck "mcp: instruction says to re-arm silently on RENEW" 'printf "%s" "$o" | grep -q "RENEW" && printf "%s" "$o" | grep -q "SILENTLY" && ! printf "%s" "$o" | grep -q "delay_minutes"'
ck "mcp: SessionStart never prints the token" '! printf "%s" "$o" | grep -q "$FLEETV"'
printf '{"ok":true,"head":60,"cursor":60,"events":[]}' > "$W/seq18/1"
printf '{"ok":true,"head":62,"cursor":62,"events":[{"seq":61,"ts":%s,"type":"telegram.message","message_id":1001,"text":"via mcp\\nnow"},{"seq":62,"ts":%s,"type":"telegram.message","message_id":1002,"text":"for B","reply_to":{"message_id":9,"text":"[c3:BBBBBB] q"}}]}' "$NOWMS" "$NOWMS" > "$W/seq18/2"
printf '{"ok":true,"head":62,"cursor":62,"events":[]}' > "$W/seq18/3"
o="$(runw "$D" c3:MCPMCP CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=down C3BOT_RELAY_MCP_URL=http://mcp.test/mcp AUTHELIA_BEARER_TOKEN="$FLEETV" C3BOT_WATCH_MCP_EVERY=0 FAKE_SEQ="$W/seq18" FAKE_CLAIM='{"ok":true,"granted":true,"holder":"c3:MCPMCP"}')"
ck "mcp watch: armed on the mcp route" 'printf "%s" "$o" | grep -q "armed on the mcp route"'
ck "mcp watch: routed owner message printed as one line" 'printf "%s\n" "$o" | grep -qx "C3BOT \[c3:MCPMCP\] owner message id 1001: via mcp / now"'
ck "mcp watch: other session message not printed" '! printf "%s" "$o" | grep -q "for B"'
ck "mcp watch: only the armed/FALLBACK lines besides the one message" '[ "$(printf "%s\n" "$o" | grep -vc "^C3BOT RELAY WATCH")" = 1 ]'
ck "mcp watch: per-session cursor saved" '[ "$(cat "$D/c3bot-relay-cursor.watch.c3_MCPMCP")" = 62 ]'
ck "mcp watch: calls go to cloud-infra-mcp with the fleet bearer in config only" 'grep -q "http://mcp.test/mcp" "$W/argv.log" && grep -q "Authorization: Bearer $FLEETV" "$W/cfg.log" && ! grep -q "$FLEETV" "$W/argv.log"'
ck "mcp watch: token never printed" '! printf "%s" "$o" | grep -q "$FLEETV"'
ck "mcp watch: poll goes through docker_exec in c3bot-relay with wait=0" 'grep -q "docker_exec" "$W/argv.log" && grep -q "c3bot-relay" "$W/argv.log" && grep -q "wait=0" "$W/argv.log" && ! grep -q "wait=50" "$W/argv.log"'
mkdir -p "$W/seq18b"; printf '{"ok":true,"head":5,"cursor":5,"events":[]}' > "$W/seq18b/1"; printf '{"ok":true,"head":5,"cursor":5,"events":[]}' > "$W/seq18b/2"
o="$(runw "$W/m18b" c3:MCPMCP CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=down C3BOT_RELAY_MCP_URL=http://mcp.test/mcp AUTHELIA_BEARER_TOKEN="$FLEETV" C3BOT_WATCH_MCP_EVERY=0 FAKE_SEQ="$W/seq18b")"
ck "mcp watch: no events prints no owner line" '! printf "%s" "$o" | grep -q "owner message id" && [ "$(printf "%s\n" "$o" | grep -vc "^C3BOT RELAY WATCH")" = 0 ]'
# 19 #2100 P4 lifetime: RENEW at the max lifetime (clean exit, lock released); 0 disables it
mkdir -p "$W/seq19"; for i in 1 2 3; do printf '{"ok":true,"head":5,"cursor":5,"events":[]}' > "$W/seq19/$i"; done
o="$(runw "$W/m19" c3:MCPMCP CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=down C3BOT_RELAY_MCP_URL=http://mcp.test/mcp AUTHELIA_BEARER_TOKEN="$FLEETV" C3BOT_WATCH_MCP_EVERY=0 C3BOT_WATCH_MAX_S=1 FAKE_SEQ="$W/seq19")"; rc=$?
ck "lifetime: RENEW line then exit 0 (no FALLBACK)" '[ $rc = 0 ] && printf "%s" "$o" | tail -1 | grep -q "RENEW" && ! printf "%s" "$o" | grep -q FALLBACK'
ck "lifetime: lock released so the re-arm starts" 'flock -n "$W/m19/c3bot-relay-watch.c3_MCPMCP.lock" true'
ck "lifetime: RENEW asks for a silent re-arm" 'printf "%s" "$o" | grep -q "silently"'
rm -f "$W/seq19/n"
o="$(runw "$W/m19" c3:MCPMCP CLAUDE_CODE_REMOTE=true FAKE_HEALTH=down FAKE_PUB=down C3BOT_RELAY_MCP_URL=http://mcp.test/mcp AUTHELIA_BEARER_TOKEN="$FLEETV" C3BOT_WATCH_MCP_EVERY=0 C3BOT_WATCH_MAX_S=0 FAKE_SEQ="$W/seq19")"
ck "lifetime: MAX_S=0 never renews" '! printf "%s" "$o" | grep -q RENEW'
rm -rf "$W"
echo "relay-inbox tests: $n cases, $fail failed"; [ "$fail" = 0 ]
