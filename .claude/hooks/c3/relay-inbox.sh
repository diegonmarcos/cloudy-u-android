#!/bin/bash
# SessionStart (#1795, #2065): the c3-bot Telegram relay inbox for every Claude session, local and cloud.
#   relay-inbox.sh            SessionStart entry (reads the hook JSON on stdin), prints additionalContext or nothing
#   relay-inbox.sh check      same, run by hand later in the session (no stdin needed)
#   relay-inbox.sh watch      the ONE long-running watcher a Claude Code Monitor runs (#2065): long-polls the relay (mesh
#                             first, else the public c3-pvt route with the read token) and prints one line per new owner
#                             message routed to this session; a per-session lock refuses a second loop
#   relay-inbox.sh route      print the route the watcher would use: mesh | public | mcp | none (diagnostic)
#   relay-inbox.sh sent <id>  log a Telegram message_id this session sent (reply routing, rules/relay-inbox.md)
#   relay-inbox.sh tag        print this session's short tag, e.g. c3:01NDsN
# SessionStart: mesh host (relay health answers): claim/renew the lease, poll after the cursor, route, inject new owner
# messages, plus the instruction to arm ONE Monitor running `watch` on the mesh. Cloud container (CLAUDE_CODE_REMOTE=true,
# mesh not reachable): with C3BOT_RELAY_READ_TOKEN and a fleet bearer in the env and the public route answering, the
# instruction to arm ONE Monitor running `watch` on the public route; otherwise NO loop at all (#2100: a send_later
# relay check posted a chat turn every 10 minutes; banned). Anything else (off-mesh laptop, relay down, no token): silent.
# Contract: SessionStart/check/route always exit 0 and finish in under 5 s (hard deadline below); tokens are never printed
# and never on a command line or in a URL (curl reads its headers on stdin via -K -; node reads env).
# Env: C3BOT_RELAY_TOKEN (full relay bearer, mesh hosts), C3BOT_RELAY_READ_TOKEN (read-and-claim-only relay bearer, #2065),
#      FLEET_BEARER or AUTHELIA_BEARER_TOKEN (the edge gate bearer for the public route),
#      C3BOT_RELAY_URL (default http://10.0.0.6:3119), C3BOT_RELAY_PUBLIC_URL (default https://c3-pvt.diegonmarcos.com/c3bot-relay),
#      C3BOT_RELAY_DIR (default ~/.claude), C3BOT_SESSION_TAG (override the tag), C3BOT_LEASE_TTL (s, default 900),
#      C3BOT_WATCH_WAIT (long-poll seconds, default 50 mesh / 25 public), C3BOT_WATCH_DOWN_S (s down before the watcher
#      exits with FALLBACK, default 600), C3BOT_WATCH_MAX_S (s of life before a clean RENEW exit, default 1740; 0 = none), C3BOT_RELAY_WATCH=0 (no Monitor instruction),
#      C3BOT_RELAY=0 disables the hook.
set -u
[ "${C3BOT_RELAY:-1}" = 0 ] && exit 0
# #2332 the SessionStart entry (no argument) is Orchestration only; the run-by-hand subcommands work in any profile.
[ -z "${_C3_RELAY_INNER:-}" ] && [ -z "${1:-}" ] && { . "$(dirname "$0")/_profile.sh"; c3_orchestration_only; }
if [ -z "${_C3_RELAY_INNER:-}" ] && [ "${1:-}" != watch ]; then
  IN=""; [ "${1:-}" = "" ] && [ ! -t 0 ] && IN="$(timeout 1 cat 2>/dev/null)"
  _C3_RELAY_INNER=1 _C3_RELAY_IN="$IN" timeout 4.5 bash "$0" "$@" </dev/null 2>/dev/null
  exit 0
fi

URL="${C3BOT_RELAY_URL:-http://10.0.0.6:3119}"; URL="${URL%/}"
PUB="${C3BOT_RELAY_PUBLIC_URL:-https://c3-pvt.diegonmarcos.com/c3bot-relay}"; PUB="${PUB%/}"
DIR="${C3BOT_RELAY_DIR:-${CLAUDE_CONFIG_DIR:-$HOME/.claude}}"
CUR="$DIR/c3bot-relay-cursor"; SENT="$DIR/c3bot-relay-sent.log"; PEND="$DIR/c3bot-relay-pending.jsonl"
TTL="${C3BOT_LEASE_TTL:-900}"; case "$TTL" in ""|*[!0-9]*) TTL=900;; esac
SELF="$(cd "$(dirname "$0")" 2>/dev/null && pwd)/$(basename "$0")"
mkdir -p "$DIR" 2>/dev/null

sid="$(printf '%s' "${_C3_RELAY_IN:-}" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{try{process.stdout.write(String(JSON.parse(s).session_id||""))}catch(e){}})' 2>/dev/null)"
[ -z "$sid" ] && sid="${CLAUDE_SESSION_ID:-${CLAUDE_CODE_SESSION_ID:-}}"
if [ -n "${C3BOT_SESSION_TAG:-}" ]; then TAG="$C3BOT_SESSION_TAG"
elif [ -n "$sid" ]; then s="${sid#session_}"; TAG="c3:${s:0:6}"
else TAG="c3:$(hostname 2>/dev/null | cut -c1-6)"; fi
TAG="$(printf '%s' "$TAG" | tr -c 'A-Za-z0-9_.:-' '_' | cut -c1-128)"
TAGF="$(printf '%s' "$TAG" | tr ':' '_')"

case "${1:-}" in
  tag) printf '%s\n' "$TAG"; exit 0;;
  sent) case "${2:-}" in ""|*[!0-9]*) exit 0;; esac; printf '%s %s\n' "$2" "$TAG" >> "$SENT"; exit 0;;
esac

# Credentials as curl config on stdin (never argv, never printed). mesh: the relay token (or the read token) as the bearer.
# public: the fleet bearer for the edge gate in Authorization, the read token for the relay in X-Relay-Authorization.
FLEET="${FLEET_BEARER:-${AUTHELIA_BEARER_TOKEN:-}}"
MTOK="${C3BOT_RELAY_TOKEN:-${C3BOT_RELAY_READ_TOKEN:-}}"
cfg() { if [ "$1" = public ]; then printf 'header = "Authorization: Bearer %s"\nheader = "X-Relay-Authorization: Bearer %s"\n' "$FLEET" "${C3BOT_RELAY_READ_TOKEN:-}"
  else printf 'header = "Authorization: Bearer %s"\n' "$MTOK"; fi; }
base() { [ "$1" = public ] && printf '%s' "$PUB" || printf '%s' "$URL/c3bot-relay"; }
# rq MODE METHOD PATH BODY TIMEOUT -> body on stdout, curl exit code
rq() { local md="$1" m="$2" p="$3" b="${4:-}" t="${5:-2}" u; u="$(base "$md")"
  if [ -n "$b" ]; then cfg "$md" | curl -sf -m "$t" -K - -X "$m" -H 'Content-Type: application/json' --data "$b" "$u$p"
  else cfg "$md" | curl -sf -m "$t" -K - "$u$p"; fi; }
mesh_up() { curl -sf -m "${1:-3}" -o /dev/null "$URL/c3bot-relay/health" 2>/dev/null; }
# the public relay health sits behind the edge gate: it needs the fleet bearer; the answer must be the relay's own health
pub_up() { [ -n "${C3BOT_RELAY_READ_TOKEN:-}" ] && [ -n "$FLEET" ] || return 1
  rq public GET /health "" "${1:-2}" 2>/dev/null | grep -q '"transports"'; }
# route: mesh (mesh answers and a relay token is set), public (read token + fleet bearer + the public route answers), none
# mcp (#2100): no relay token here, but the fleet bearer reaches cloud-infra-mcp (c3-pvt edge); the relay is read through
# its devops docker_exec inside the c3bot-relay container (the container's own token env, never this host's). Silent: it
# prints only routed owner messages, like the other routes.
MCPU="${C3BOT_RELAY_MCP_URL:-https://c3-pvt.diegonmarcos.com/cloud-infra-mcp/mcp}"
mcp_cfg() { printf 'header = "Authorization: Bearer %s"\n' "$FLEET"; }
# mcp_call METHOD PATH BODY TIMEOUT OUTFILE -> prints 200 when the relay answered (its JSON body in OUTFILE), else 502/000
mcp_call() { local m="$1" p="$2" b="${3:-}" t="${4:-20}" o="$5" req
  req="$(node -e 'const [m,p,b]=process.argv.slice(1);const js="const o={method:process.argv[2],headers:{Authorization:\"Bearer \"+process.env.C3BOT_RELAY_TOKEN,\"Content-Type\":\"application/json\"}};if(process.argv[3])o.body=process.argv[3];fetch(process.argv[1],o).then(r=>r.text()).then(t=>console.log(t)).catch(e=>console.log(JSON.stringify({ok:false,error:String(e)})))";const q=s=>"\x27"+String(s).replace(/\x27/g,"\x27\\\x27\x27")+"\x27";const cmd="node -e "+q(js)+" "+q("http://10.0.0.6:3119/c3bot-relay"+p)+" "+q(m)+(b?" "+q(b):"");process.stdout.write(JSON.stringify({jsonrpc:"2.0",id:1,method:"tools/call",params:{name:"infra_devops",arguments:{method:"docker_exec",params:{vm:"oci-apps",container:"c3bot-relay",command:cmd}}}}))' "$m" "$p" "$b" 2>/dev/null)" || { echo 000; return; }
  mcp_cfg | curl -s -m "$t" -K - -H 'Mcp-Session-Id: c3-infra-mcp-session' -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' --data "$req" "$MCPU" 2>/dev/null \
    | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{try{const l=s.split("\n").filter(x=>x.startsWith("data:")).pop();const j=JSON.parse(l?l.slice(5):s);const r=j.result||{};const t=((r.content||[])[0]||{}).text||"";if(r.isError||!t.trim().startsWith("{")){process.stdout.write("502");return}require("fs").writeFileSync(process.argv[1],t.trim());process.stdout.write("200")}catch(e){process.stdout.write("000")}})' "$o"; }
mcp_up() { [ -n "$FLEET" ] && [ "${C3BOT_RELAY_MCP:-1}" != 0 ] || return 1; local f; f="$(mktemp 2>/dev/null)" || return 1
  [ "$(mcp_call GET /health "" "${1:-4}" "$f")" = 200 ] && grep -q '"transports"\|"ok"' "$f"; local r=$?; rm -f "$f"; return $r; }
pick_route() { local mt=3; [ "${CLAUDE_CODE_REMOTE:-}" = true ] && mt=1.2
  if [ -n "$MTOK" ] && mesh_up "$mt"; then echo mesh; elif pub_up 2; then echo public; elif mcp_up 4; then echo mcp; else echo none; fi; }

# Routing (shared by SessionStart/check and watch). Args: tag cursor sentFile pendFile(""=none) minTs.
# Env C3_POLL (poll answer), C3_CLAIM (claim answer). Out: {cursor, keep, txt, lines}.
ROUTE_JS='
const fs=require("fs");const [tag,cur,sentF,pendF,minTsA]=process.argv.slice(1);const minTs=Number(minTsA)||0;
const J=s=>{try{return JSON.parse(s)}catch(e){return null}};
const p=J(process.env.C3_POLL||"")||{};const c=J(process.env.C3_CLAIM||"")||{};
const holder=String(c.holder||c.session||(c.lease&&c.lease.session)||"");
// relay shape: {ok, granted, holder, renewed?, expiresAt}; fallbacks kept
const iHold=typeof c.granted==="boolean"?(c.granted&&(!holder||holder===tag)):(holder?holder===tag:(c.ok===true||c.won===true));
// relay shape: {ok, head, cursor, events:[{seq,ts,type,...}]}; only type telegram.message is an owner message
let all=Array.isArray(p)?p:(p.events||p.messages||p.items||p.updates||p.result||[]);
// #2087 poll answers: telegram.poll_answer and cloudchat.poll_answer ({poll_id, option_ids, options:[texts], from, chat_id, thread_id, poll_message_id, question})
const isPA=e=>e.type==="telegram.poll_answer"||e.type==="cloudchat.poll_answer";
const isMsg=e=>(!e.type||e.type==="telegram.message"||isPA(e))&&!(minTs&&e.ts&&Number(e.ts)<minTs);
let pend=[];if(pendF)try{pend=fs.readFileSync(pendF,"utf8").split("\n").filter(Boolean).map(J).filter(Boolean)}catch(e){}
const mine=new Set();try{for(const l of fs.readFileSync(sentF,"utf8").split("\n")){const [id,t]=l.split(" ");if(t===tag)mine.add(id)}}catch(e){}
const others=new Set();try{for(const l of fs.readFileSync(sentF,"utf8").split("\n")){const [id,t]=l.split(" ");if(id&&t&&t!==tag)others.add(id)}}catch(e){}
const idOf=m=>Number(m.cursor??m.seq??m.update_id??m.id??(m.message&&m.message.message_id)??0)||0;
let max=Number(cur)||0;const take=[],keep=[];
for(const e of all)max=Math.max(max,idOf(e));const list=all.filter(isMsg);
// telegram.sent {text, message_ids}: a send tagged [c3:x] gives the ids of what session x sent (auto sent log)
const newSent=[];for(const e of all){if(e.type!=="telegram.sent")continue;const tm=String(e.text||"").match(/^\s*\[(c3:[^\]\s]+)\]/);if(!tm)continue;
 for(const id of (e.message_ids||[])){const k=String(id);if(tm[1]===tag){if(!mine.has(k)){mine.add(k);newSent.push(k+" "+tag)}}else others.add(k)}}
for(const raw of pend.concat(list)){
 if(isPA(raw)){// a poll answer goes to the session that sent the poll: its [c3:tag] is in the question, else the poll message id it logged
  if(!(raw.options||[]).filter(x=>x!=null).length)continue;// a retracted vote (no option) is not an answer
  const pm=String(raw.poll_message_id==null?"":raw.poll_message_id);const tm=String(raw.question||"").match(/\[(c3:[^\]\s]+)\]/);
  let to="lease";if((tm&&tm[1]===tag)||(!tm&&pm&&mine.has(pm)))to="me";else if(tm||(pm&&others.has(pm)))to="other";
  if(to==="me"||(to==="lease"&&iHold))take.push(raw);else keep.push(raw);continue}
 const m=raw.message||raw;// relay telegram.message: the reply target is in the raw update (message or edited_message)
 const up=raw.update||m.update||{};const um=up.message||up.edited_message||{};
 let rt=um.reply_to_message||m.reply_to_message||raw.reply_to_message||m.reply_to||raw.reply_to||null;
 if(rt!==null&&typeof rt!=="object")rt={message_id:rt};let to="lease";
 if(rt){const rid=String(rt.message_id||"");const rtx=String(rt.text||"");
  const tm=rtx.match(/\[(c3:[^\]\s]+)\]/);
  if(mine.has(rid)||(tm&&tm[1]===tag))to="me";else if(others.has(rid)||tm)to="other";else to="lease"}
 // others on this host share the cursor: what is not ours stays in the pending file for its owner (capped at 50)
 if(to==="me"||(to==="lease"&&iHold))take.push(m);else keep.push(raw)}
keep.splice(0,Math.max(0,keep.length-50));
const nc=String(Math.max(Number(p.cursor??p.next??p.last_id??0)||0,max));
const pa=m=>"C3BOT ["+tag+"] owner poll answer"+(m.type==="cloudchat.poll_answer"?(m.source==="cloud-si"?" (Cloud SI)":" (Cloud Chat)"):"")+" to message id "+(m.poll_message_id==null?"?":m.poll_message_id)+" (\""+String(m.question||"").replace(/\s*[\r\n]+\s*/g," / ").slice(0,300)+"\"): "+(m.options||[]).filter(x=>x!=null).map(x=>String(x).replace(/\s*[\r\n]+\s*/g," / ")).join(", ");
const one=m=>{const uq=((m.update||{}).message||(m.update||{}).edited_message||{}).reply_to_message;const q=uq||m.reply_to_message||m.reply_to;const r=q?" (reply to "+(typeof q==="object"?q.message_id:q)+")":"";
 return {id:String(m.message_id||m.id||"?"),r:r,t:String(m.text||m.caption||"")}};
const txt=take.map(m=>{if(isPA(m))return "- "+pa(m).replace(/^C3BOT \[[^\]]*\] /,"");const o=one(m);return "- id "+o.id+o.r+": "+o.t.slice(0,2000)}).join("\n");
const lines=take.map(m=>{if(isPA(m))return pa(m);const o=one(m);return "C3BOT ["+tag+"] owner message id "+o.id+o.r+": "+o.t.replace(/\s*[\r\n]+\s*/g," / ").slice(0,1500)});
if(newSent.length)try{fs.appendFileSync(sentF,newSent.join("\n")+"\n")}catch(e){}
process.stdout.write(JSON.stringify({cursor:nc,keep:keep,txt:txt,lines:lines,holder:iHold}))'
route_msgs() { C3_POLL="$1" C3_CLAIM="$2" node -e "$ROUTE_JS" "$TAG" "$3" "$SENT" "$4" "${5:-0}" 2>/dev/null; }
field() { node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{try{const r=JSON.parse(s);const v=r[process.argv[1]];process.stdout.write(Array.isArray(v)?v.map(x=>typeof x==="string"?x:JSON.stringify(x)).join("\n")+(v.length?"\n":""):String(v??""))}catch(e){}})' "$1"; }

ANSWER="Answer through the c3-bot (devops telegram_send) only where the message asks a question or for a report, short, no bare acknowledgements; prefix every send with [$TAG], and log each sent message_id with: \"$SELF\" sent <message_id>."

cloud_msg() {
cat <<EOF
C3BOT RELAY INBOX (cloud session, tag [$TAG]): ${1:-the relay is not reachable from this container}, so this session has NO relay loop (#2100, owner order: relay polling must stay silent and out of the chat). Do NOT arm a send_later relay check, a scheduled task or a Monitor for the relay, and never post status turns about it. When blocked on the owner, send ONE c3-bot message (devops telegram_send, or telegram_send_poll for a question or approval), prefixed [$TAG], then end the turn and wait for the owner in this chat; never repeat that message or a "waiting" line. Rules: skill c3-infra rules/relay-inbox.md.
EOF
}

monitor_msg() {
cat <<EOF
C3BOT RELAY WATCH (tag [$TAG], $1 route): owner Telegram messages reach this session INSTANTLY through one long-poll watcher. Arm exactly ONE Monitor now (Monitor tool, persistent, description "c3bot relay inbox $TAG") running: C3BOT_SESSION_TAG=$TAG bash "$SELF" watch
Never arm a second one and never a send_later relay check beside it (the watcher holds a per-session lock and refuses a second loop). Each Monitor line "C3BOT [$TAG] owner message id N: text" is one new owner message routed to this session (lease holder for plain messages, sender for replies); a line "C3BOT [$TAG] owner poll answer to message id N (\"question\"): option, option" is the owner's vote on a poll this session sent (the [$TAG] in the question routes it; "(Cloud Chat)" or "(Cloud SI)" after "poll answer" marks a vote cast in that app). $ANSWER The Monitor expires after 30 minutes, so the watcher exits by itself after 29 (C3BOT_WATCH_MAX_S) with one line "RENEW": then (and whenever this Monitor ends without FALLBACK) re-arm the same command at once, SILENTLY: only the Monitor tool call, no text, no status, no "re-armed" line in the chat. If the Monitor prints "FALLBACK", the route stayed down: the watcher has exited and nothing replaces it (no send_later relay check, #2100); say nothing about it in the chat. Rules: skill c3-infra rules/relay-inbox.md.
EOF
}

out() { node -e 'process.stdout.write(JSON.stringify({hookSpecificOutput:{hookEventName:"SessionStart",additionalContext:process.argv[1]}}))' "$1"; }

# ---------------------------------------------------------------------------------------------------------------- watch
if [ "${1:-}" = watch ]; then
  LOCK="$DIR/c3bot-relay-watch.$TAGF.lock"
  exec 9>"$LOCK" || exit 0
  if ! flock -n 9; then echo "C3BOT RELAY WATCH [$TAG]: a watcher already runs for this session; this second one exits (never two loops)."; exit 0; fi
  WCUR="$DIR/c3bot-relay-cursor.watch.$TAGF"
  DOWN_S="${C3BOT_WATCH_DOWN_S:-600}"; case "$DOWN_S" in ""|*[!0-9]*) DOWN_S=600;; esac
  MODE="$(pick_route)"
  if [ "$MODE" = none ]; then
    why="no relay token for the mesh and no C3BOT_RELAY_READ_TOKEN + fleet bearer for the public route"
    { [ -n "$MTOK" ] || { [ -n "${C3BOT_RELAY_READ_TOKEN:-}" ] && [ -n "$FLEET" ]; }; } && why="the relay route does not answer"
    echo "C3BOT RELAY WATCH [$TAG]: FALLBACK: $why; this watcher exits; no fallback loop replaces it (#2100)."
    exit 0
  fi
  WAIT="${C3BOT_WATCH_WAIT:-}"; case "$WAIT" in ""|*[!0-9]*) [ "$MODE" = public ] && WAIT=25 || WAIT=50;; esac
  EVERY="${C3BOT_WATCH_MCP_EVERY:-1}"; case "$EVERY" in ""|*[!0-9]*) EVERY=1;; esac
  MAXS="${C3BOT_WATCH_MAX_S:-1740}"; case "$MAXS" in ""|*[!0-9]*) MAXS=1740;; esac; T_START=$(date +%s)
  TMPB="$DIR/c3bot-relay-watch.$TAGF.$$.body"
  trap 'rm -f "$TMPB"' EXIT
  # one call: body to $TMPB, HTTP code on stdout (000 = no answer)
  wrq() { local m="$1" p="$2" b="${3:-}" t="${4:-5}" u; u="$(base "$MODE")"
    if [ "$MODE" = mcp ]; then mcp_call "$m" "${p/wait=$WAIT/wait=0}" "$b" 25 "$TMPB"; return; fi
    if [ -n "$b" ]; then cfg "$MODE" | curl -s -m "$t" -K - -o "$TMPB" -w '%{http_code}' -X "$m" -H 'Content-Type: application/json' --data "$b" "$u$p" 2>/dev/null
    else cfg "$MODE" | curl -s -m "$t" -K - -o "$TMPB" -w '%{http_code}' "$u$p" 2>/dev/null; fi; }
  claim=""; lastclaim=0
  doclaim() { local c; c="$(wrq POST /claim "{\"session\":\"$TAG\",\"ttl\":$TTL}" 5)"; [ "$c" = 200 ] && claim="$(cat "$TMPB" 2>/dev/null)"; lastclaim=$(date +%s); }
  minTs=0
  cursor="$(cat "$WCUR" 2>/dev/null)"
  case "$cursor" in ""|*[!0-9]*)
    cursor=""
    [ "$MODE" = mesh ] && { cursor="$(cat "$CUR" 2>/dev/null)"; case "$cursor" in ""|*[!0-9]*) cursor="";; esac; }
    if [ -z "$cursor" ]; then # a fresh session: start near the head, deliver only the last 15 minutes
      code="$(wrq GET "/poll?after=0&wait=0" "" 10)"
      head="$(node -e 'try{const j=JSON.parse(require("fs").readFileSync(process.argv[1],"utf8"));process.stdout.write(String(Number(j.head??j.cursor??0)||0))}catch(e){process.stdout.write("0")}' "$TMPB" 2>/dev/null)"
      [ "$code" = 200 ] || head=0
      cursor=$(( head > 100 ? head - 100 : 0 )); minTs=$(( ($(date +%s) - 900) * 1000 ))
    fi;;
  esac
  echo "C3BOT RELAY WATCH [$TAG]: armed on the $MODE route ($([ "$MODE" = mcp ] && echo "poll every ${EVERY}s through cloud-infra-mcp" || echo "long-poll ${WAIT}s")); one line per new owner message routed to this session."
  downsince=0; fails=0
  while :; do
    now=$(date +%s)
    # #2100 P4: a Monitor expires after 30 min; exit cleanly first (default 29 min) so the session re-arms silently
    if [ "$MAXS" -gt 0 ] && [ $((now - T_START)) -ge "$MAXS" ]; then
      echo "C3BOT RELAY WATCH [$TAG]: RENEW: max lifetime reached; re-arm the same Monitor command now, silently (no chat text)."
      exit 0
    fi
    [ $((now - lastclaim)) -ge 120 ] && doclaim
    t0=$now
    code="$(wrq GET "/poll?after=$cursor&wait=$WAIT" "" $((WAIT + 15)))"
    now=$(date +%s)
    case "$code" in
      200) downsince=0; fails=0;;
      401|403)
        echo "C3BOT RELAY WATCH [$TAG]: FALLBACK: the $MODE route refused the credentials (HTTP $code); this watcher exits; no fallback loop replaces it (#2100)."
        exit 0;;
      429) sleep 30; continue;;
      *) fails=$((fails + 1)); [ "$downsince" = 0 ] && downsince=$now
        if [ $((now - downsince)) -ge "$DOWN_S" ]; then
          echo "C3BOT RELAY WATCH [$TAG]: FALLBACK: the $MODE route has not answered for $DOWN_S s; this watcher exits; no fallback loop replaces it (#2100)."
          exit 0
        fi
        s=$(( fails > 5 ? 60 : 2 ** fails )); sleep "$s"; continue;;
    esac
    poll="$(cat "$TMPB" 2>/dev/null)"
    if printf '%s' "$poll" | grep -qE '"(telegram.message|telegram.poll_answer|cloudchat.poll_answer)"'; then doclaim; fi
    R="$(route_msgs "$poll" "$claim" "$cursor" "" "$minTs")"
    if [ -n "$R" ]; then
      nc="$(printf '%s' "$R" | field cursor)"
      printf '%s' "$R" | field lines
      case "$nc" in ""|*[!0-9]*) ;; *) cursor="$nc"; printf '%s\n' "$cursor" > "$WCUR";; esac
    fi
    minTs=0
    # a relay that answers at once with nothing new must not turn this into a busy loop
    [ $((now - t0)) -lt 1 ] && ! printf '%s' "$poll" | grep -q '"seq"' && sleep 1
    [ "$MODE" = mcp ] && sleep "$EVERY"
  done
fi

# ---------------------------------------------------------------------------------------------------------------- route
if [ "${1:-}" = route ]; then pick_route; exit 0; fi

# ------------------------------------------------------------------------------------------------- SessionStart / check
MT=3; [ "${CLAUDE_CODE_REMOTE:-}" = true ] && MT=1.2
if ! mesh_up "$MT"; then
  [ "${CLAUDE_CODE_REMOTE:-}" = true ] || exit 0
  if [ "${C3BOT_RELAY_WATCH:-1}" != 0 ] && [ "${1:-}" != check ]; then
    if pub_up 2; then out "$(monitor_msg public)"; exit 0; fi
    if mcp_up 3; then out "$(monitor_msg mcp)"; exit 0; fi
    if [ -z "${C3BOT_RELAY_READ_TOKEN:-}" ] || [ -z "$FLEET" ]; then out "$(cloud_msg "C3BOT_RELAY_READ_TOKEN (or the fleet bearer) is not in this cloud environment and cloud-infra-mcp does not answer")"; exit 0; fi
    out "$(cloud_msg "neither the mesh nor the public relay route answers")"; exit 0
  fi
  out "$(cloud_msg)"
  exit 0
fi
[ -n "$MTOK" ] || exit 0

cursor="$(cat "$CUR" 2>/dev/null)"; case "$cursor" in ""|*[!0-9]*) cursor=0;; esac
claim="$(rq mesh POST /claim "{\"session\":\"$TAG\",\"ttl\":$TTL}" 0.7)"
poll="$(rq mesh GET "/poll?after=$cursor&wait=0" "" 1.2)" || poll=""
WMSG=""; [ "${C3BOT_RELAY_WATCH:-1}" != 0 ] && [ "${1:-}" != check ] && WMSG="$(monitor_msg mesh)"
if [ -z "$poll" ] && [ ! -s "$PEND" ]; then [ -n "$WMSG" ] && out "$WMSG"; exit 0; fi

R="$(route_msgs "$poll" "$claim" "$cursor" "$PEND")"
if [ -z "$R" ]; then [ -n "$WMSG" ] && out "$WMSG"; exit 0; fi
nc="$(printf '%s' "$R" | field cursor)"
case "$nc" in ""|*[!0-9]*) ;; *) printf '%s\n' "$nc" > "$CUR";; esac
printf '%s' "$R" | field keep > "$PEND.new" && mv "$PEND.new" "$PEND"
[ -s "$PEND" ] || rm -f "$PEND"
txt="$(printf '%s' "$R" | field txt)"
if [ -z "$txt" ]; then [ -n "$WMSG" ] && out "$WMSG"; exit 0; fi
out "C3BOT RELAY INBOX (tag [$TAG]): new owner message(s) routed to this session:
$txt
$ANSWER Run \"$SELF\" check to read again. Rules: skill c3-infra rules/relay-inbox.md.${WMSG:+

$WMSG}"
exit 0
