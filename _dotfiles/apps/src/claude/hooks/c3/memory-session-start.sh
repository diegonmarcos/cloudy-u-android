#!/bin/bash
# SessionStart (#2098 P3/P8): the Agents Memory read path. Never blocks, always exit 0, always says what it did.
#  1. A local checkout of cloud-me-pvt-my-ai: fast-forward pull (best effort). When Claude Code already auto-loads the
#     index for this project (~/.claude/projects/<slug>/memory/MEMORY.md exists), inject only a short status line (the
#     index is not paid for twice); otherwise inject the generated index itself.
#  2. No checkout (cloud sessions): read the index from am-api, mesh first, then the public c3-pvt route with the fleet
#     bearer (FLEET_BEARER / AUTHELIA_BEARER_TOKEN, else minted from the AUTHELIA_* client credentials). The bearer
#     travels as curl config on stdin, never in argv, never printed.
#  3. Neither: say loudly that this session runs WITHOUT memory.
# Env: AM_API_URL (mesh), AM_API_PUBLIC_URL (public), AM_PROFILE (index profile, default interactive), C3_MEMORY_HOOK=0 off.
. "$(dirname "$0")/_profile.sh"; c3_orchestration_only   # #2332 Orchestration profile only
. "$(dirname "$0")/_memory.sh"
emit() { node -e 'process.stdout.write(JSON.stringify({hookSpecificOutput:{hookEventName:"SessionStart",additionalContext:process.argv[1]}}))' "$1"; exit 0; }
[ "${C3_MEMORY_HOOK:-1}" = 0 ] && exit 0
D="$(am_dir)" || emit "AGENTS MEMORY: the am tool (.claude/agents-memory) is not in this checkout; run sh 0_claude-sot/deploy-all.sh in _git-repos-master. This session runs WITHOUT memory recall."
S="$D/memory.schema.json"
sch() { node -e 'const s=require(process.argv[1]);const v=process.argv[2].split(".").reduce((o,k)=>o&&o[k],s);process.stdout.write(String(v??""))' "$S" "$1"; }
RULE="Memory rules: read the index, then ONE entry when it matters; search with am recall / GET /recall; write with am add or POST /entry on am-api (containers and subagents propose); never a secret or a verbatim owner quote (skill fragment memory-system, 0_claude-sot/agents-memory)."
R="$(memory_repo)"
if [ -n "$R" ]; then
  timeout 8 git -C "$R" pull -q --ff-only >/dev/null 2>&1
  H="$(sch store.homes.0)"; IDX="$R/$(sch store.root)/$H/$(sch store.index)"
  slug="$(printf '%s' "${CLAUDE_PROJECT_DIR:-$PWD}" | sed 's|[/.]|-|g')"
  if [ -f "$HOME/.claude/projects/$slug/memory/MEMORY.md" ]; then
    n="$(node "$D/am.mjs" health --root "$R" 2>/dev/null | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{try{const h=JSON.parse(s);const c=h.counts||{};process.stdout.write(h.entries+" entries ("+Object.entries(c).map(([k,v])=>v+" "+k).join(", ")+")")}catch(e){process.stdout.write("?")}})')"
    emit "AGENTS MEMORY: index auto-loaded for this project from $R; store $n. $RULE"
  fi
  [ -f "$IDX" ] && emit "AGENTS MEMORY (local checkout $R; pointers are relative to $(dirname "$IDX")):
$(cat "$IDX")
$RULE"
  emit "AGENTS MEMORY: $R has no generated index at $IDX (run am index). This session runs WITHOUT memory recall."
fi
command -v curl >/dev/null 2>&1 || emit "AGENTS MEMORY: no local checkout and no curl to reach am-api. This session runs WITHOUT memory recall."
# an empty AM_API_URL / AM_API_PUBLIC_URL disables that route
MESH="${AM_API_URL-$(sch api.mesh_url)}"; PUB="${AM_API_PUBLIC_URL-$(sch api.public_url)}"; PROF="${AM_PROFILE:-interactive}"
TOK="${FLEET_BEARER:-${AUTHELIA_BEARER_TOKEN:-}}"
if [ -z "$TOK" ] && [ -n "${AUTHELIA_TOKEN_URL:-}" ] && [ -n "${AUTHELIA_OIDC_CLIENT_ID:-}" ] && [ -n "${AUTHELIA_OIDC_CLIENT_SECRET:-}" ]; then
  TOK="$(printf 'url = "%s"\nuser = "%s:%s"\ndata = "grant_type=client_credentials&scope=authelia.bearer.authz"\n' \
    "$AUTHELIA_TOKEN_URL" "$AUTHELIA_OIDC_CLIENT_ID" "$AUTHELIA_OIDC_CLIENT_SECRET" | curl -s --max-time 8 -K - 2>/dev/null | sed -n 's/.*"access_token" *: *"\([^"]*\)".*/\1/p')"
fi
cfg() { [ -n "$TOK" ] && printf 'header = "Authorization: Bearer %s"\n' "$TOK"; printf 'header = "X-AM-Client: claude-code"\n'; }
OUT="$(mktemp 2>/dev/null || echo /tmp/am-idx.$$)"
for base in "$MESH" "$PUB"; do
  [ -n "$base" ] || continue
  t=2; [ "$base" = "$PUB" ] && t=8
  code="$(cfg | curl -s -o "$OUT" -w '%{http_code}' --connect-timeout "$t" --max-time $((t+4)) -K - "$base/index?profile=$PROF" 2>/dev/null)"
  if [ "$code" = 200 ] && [ -s "$OUT" ]; then
    body="$(cat "$OUT")"; rm -f "$OUT"
    emit "AGENTS MEMORY (am-api $base, profile $PROF; read an entry with GET $base/entry?id=<repo>/<child>/<file without .md>, search with GET $base/recall?q=<words>; pointers ../memory-entries/<id>.md map to those ids):
$body
$RULE"
  fi
  last="$base -> HTTP ${code:-000}"
done
rm -f "$OUT"
emit "AGENTS MEMORY UNREACHABLE: no local checkout of cloud-me-pvt-my-ai and am-api did not answer ($last). This session runs WITHOUT memory recall, which is not the same as having nothing to remember."
