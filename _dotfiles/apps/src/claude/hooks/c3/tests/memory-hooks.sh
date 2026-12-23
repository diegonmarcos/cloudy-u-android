#!/bin/bash
# Tests of the Agents Memory hooks (#2098): memory-session-start.sh (local checkout, auto-loaded project, am-api over
# a stub, unreachable) and memory-stop-push.sh (push, refuse deleted entry, refuse hand-edited index, refuse secret).
H="$(cd "$(dirname "$0")/.." && pwd)"; . "$H/_memory.sh"
D="$(AM_DIR= am_dir)" || { echo "FAIL memory hooks: am tool not found from $H"; exit 1; }
T="$(mktemp -d)"; fails=0; n=0; SRV=""
export C3_MEMORY_DEFAULT_REPO=   # the "no checkout" cases must not find this machine's real memory repo
cleanup() { [ -n "$SRV" ] && kill "$SRV" 2>/dev/null; rm -rf "$T"; }; trap cleanup EXIT
chk() { n=$((n+1)); if printf '%s' "$2" | grep -qF -- "$3"; then :; else echo "FAIL $1: [$3] not found"; printf '%s\n' "$2" | head -3 | sed 's/^/    /'; fails=$((fails+1)); fi; }
nchk() { n=$((n+1)); if printf '%s' "$2" | grep -qF -- "$3"; then echo "FAIL $1: [$3] must not appear"; fails=$((fails+1)); fi; }
g() { git -C "$1" -c user.email=t@t -c user.name=t "${@:2}"; }
# fixture memory repo with a bare origin
git init -q --bare -b main "$T/origin.git"; R="$T/cloud-me-pvt-my-ai"; M="$R/4___ASSETS___/4.3.Memory"
mkdir -p "$M/home-diego/memory" "$M/home-diego/memory-entries" "$M/cloud-x/_repo" "$R/4___ASSETS___/4.2.Config"
ln -s ../../cloud-x "$M/home-diego/memory-entries/cloud-x"
printf '%s\n' '---' 'name: Fixture fact' 'description: a fixture fact for the hook tests' 'type: reference' '---' '' 'Body.' > "$M/cloud-x/_repo/reference_fixture.md"
printf '%s\n' '{"memory":{"homes":["home-diego"],"files":[],"repos":{"cloud-x":["_repo"]},"framework_dirs":["_index","_ledger"]}}' > "$R/4___ASSETS___/4.2.Config/layout.json"
node "$D/am.mjs" migrate --write --root "$R" >/dev/null
g "$T" init -q 2>/dev/null; g "$R" init -q -b main && g "$R" add -A && g "$R" commit -qm seed && g "$R" remote add origin "$T/origin.git" && g "$R" push -q origin main && g "$R" branch -q -u origin/main 2>/dev/null
run_ss() { env -u FLEET_BEARER -u AUTHELIA_BEARER_TOKEN -u AUTHELIA_TOKEN_URL HOME="$T/home" "$@" bash "$H/memory-session-start.sh" < /dev/null 2>/dev/null; }
mkdir -p "$T/home"
# 1. local checkout, project not auto-loaded: the index itself is injected
o="$(run_ss AM_ROOT="$R" CLAUDE_PROJECT_DIR="$T/proj")"
chk "local: valid hook JSON" "$o" '"hookEventName":"SessionStart"'
chk "local: injects the generated index" "$o" "fixture.md"
chk "local: names the checkout" "$o" "local checkout $R"
# 2. project already auto-loads the index: short status only (not paid twice)
slug="$(printf '%s' "$T/proj" | sed 's|[/.]|-|g')"; mkdir -p "$T/home/.claude/projects/$slug/memory"; : > "$T/home/.claude/projects/$slug/memory/MEMORY.md"
o="$(run_ss AM_ROOT="$R" CLAUDE_PROJECT_DIR="$T/proj")"
chk "auto-loaded: status line" "$o" "index auto-loaded for this project"
nchk "auto-loaded: index not injected twice" "$o" "fixture.md"
# 3. no checkout: am-api stub (requires the bearer; the bearer must not appear in any process argv)
cat > "$T/stub.mjs" <<'JS'
import http from 'node:http'; import fs from 'node:fs';
const s = http.createServer((q, r) => {
  fs.appendFileSync(process.argv[3], (q.headers.authorization || 'none') + ' ' + q.url + '\n');
  if (q.headers.authorization !== 'Bearer test-fleet-bearer') { r.writeHead(401); return r.end('{}'); }
  if (q.url.startsWith('/index')) { r.writeHead(200, {'content-type': 'text/markdown'}); return r.end('# Claude Auto Memory\n- [Stub](../memory-entries/cloud-x/_repo/reference_stub.md)\n'); }
  r.writeHead(404); r.end();
}).listen(0, '127.0.0.1', () => fs.writeFileSync(process.argv[2], String(s.address().port)));
JS
node "$T/stub.mjs" "$T/port" "$T/req.log" & SRV=$!
for i in $(seq 1 50); do [ -s "$T/port" ] && break; sleep 0.1; done; P="$(cat "$T/port")"
o="$(run_ss AM_ROOT=/nonexistent CLAUDE_PROJECT_DIR="$T/none" AM_API_URL="http://127.0.0.1:$P" AM_API_PUBLIC_URL= FLEET_BEARER=test-fleet-bearer)"
chk "am-api: index from the service" "$o" "reference_stub.md"
chk "am-api: names the route" "$o" "am-api http://127.0.0.1:$P"
chk "am-api: bearer sent in the header" "$(cat "$T/req.log")" "Bearer test-fleet-bearer /index?profile=interactive"
o="$(run_ss AM_ROOT=/nonexistent CLAUDE_PROJECT_DIR="$T/none" AM_API_URL="http://127.0.0.1:$P" AM_API_PUBLIC_URL=)"
chk "am-api without a bearer: loud, not silent" "$o" "AGENTS MEMORY UNREACHABLE"
chk "am-api without a bearer: says the status" "$o" "HTTP 401"
# 4. nothing reachable
o="$(run_ss AM_ROOT=/nonexistent CLAUDE_PROJECT_DIR="$T/none" AM_API_URL="http://127.0.0.1:9" AM_API_PUBLIC_URL=)"
chk "unreachable: WITHOUT memory" "$o" "runs WITHOUT memory recall"
# 5. Stop: a proper write is committed and pushed
echo "x" > "$T/b.md"; node "$D/am.mjs" add --root "$R" --scope S1 --repo cloud-x --type project --slug new-one --description "a new one" --body-file "$T/b.md" >/dev/null
AM_ROOT="$R" bash "$H/memory-stop-push.sh" 2>/dev/null
chk "stop: pushed to origin" "$(git -C "$T/origin.git" log --oneline -1 main)" "memory: auto-save at session stop"
# 6. Stop refuses a deleted entry
rm "$M/cloud-x/_repo/reference_fixture.md"; e="$(AM_ROOT="$R" bash "$H/memory-stop-push.sh" 2>&1)"
chk "stop: refuses a deleted entry" "$e" "NOT committing, entries deleted or blanked"
g "$R" checkout -q -- .
# 7. Stop refuses a hand-edited index
echo "- hand" >> "$M/home-diego/memory/MEMORY.md"; e="$(AM_ROOT="$R" bash "$H/memory-stop-push.sh" 2>&1)"
chk "stop: refuses a hand-edited index" "$e" "generated index is out of sync"
g "$R" checkout -q -- .
# 8. Stop refuses a secret pattern
printf '\nkey AK%s%s\n' IA ABCDEFGHIJKLMNOP >> "$M/cloud-x/_repo/reference_fixture.md"; node "$D/am.mjs" index --root "$R" >/dev/null
e="$(AM_ROOT="$R" bash "$H/memory-stop-push.sh" 2>&1)"
chk "stop: refuses a secret" "$e" "am lint found an error"
nchk "stop: the secret did not reach origin" "$(git -C "$T/origin.git" log -p main 2>/dev/null)" "ABCDEFGHIJKLMNOP"
echo "memory hooks: $n checks, $fails failure(s)"
[ $fails = 0 ]
