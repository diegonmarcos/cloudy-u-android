#!/bin/bash
# Planted cases per hook: BLOCK lines must exit 2, PASS lines must exit 0.
H="$(cd "$(dirname "$0")/.." && pwd)"; fail=0; n=0
t(){ # hook expect command
  local out rc; out="$(node -e 'process.stdout.write(JSON.stringify({tool_input:{command:process.argv[1]}}))' "$3" | "$H/$1.sh" 2>&1)"; rc=$?
  n=$((n+1)); [ "$rc" = "$2" ] || { echo "FAIL $1 expected $2 got $rc: $3"; fail=$((fail+1)); }
  if [ "$2" = 2 ] && ! printf '%s' "$out" | grep -q "BLOCKED by c3-infra hook $1"; then echo "FAIL $1 no message: $3"; fail=$((fail+1)); fi; }
# pkill / pgrep -f
t no-pkill-pgrep-f 2 'pkill -f GradleDaemon'; t no-pkill-pgrep-f 2 'x && pgrep -fl gradle'; t no-pkill-pgrep-f 2 'pkill -9 -f foo'
t no-pkill-pgrep-f 0 'pgrep GradleDaemon'; t no-pkill-pgrep-f 0 'kill 1234'; t no-pkill-pgrep-f 0 'ps aux | grep foo'
# glob rm
t no-glob-rm-tmp 2 'rm -rf /tmp/*'; t no-glob-rm-tmp 2 'rm -rf /tmp/tmp.*'; t no-glob-rm-tmp 2 'rm -f /dev/shm/a*'
t no-glob-rm-tmp 0 'rm -rf /tmp/claude-x/build'; t no-glob-rm-tmp 0 'rm -rf /home/user/wt/plg/pl'; t no-glob-rm-tmp 0 'rm foo*.txt'
# gradle
t no-local-gradle 2 './gradlew assembleDebug'; t no-local-gradle 2 'cd app && gradle test'; t no-local-gradle 2 'sudo gradle build'
t no-local-gradle 0 'gh workflow run ship.yml'; t no-local-gradle 0 'ls gradle/'; t no-local-gradle 0 'cat gradlew.bat'
# #gradle data fixtures: gradle/cases.txt ("=== <exit>" then the command), run from gradle/ so the script fixtures resolve
gc(){ [ -z "$want" ] || t no-local-gradle "$want" "$cmd"; }
want=; cmd=
pushd "$H/tests/gradle" >/dev/null
while IFS= read -r line; do
  case "$line" in "=== "*) gc; want="${line#=== }"; cmd= ;; *) cmd="${cmd:+$cmd
}$line" ;; esac
done < cases.txt; gc
popd >/dev/null
# push
t main-only-push 2 'git push origin feature/x'; t main-only-push 2 'git push -u origin HEAD:dev'; t main-only-push 2 'git push --all'
t main-only-push 0 'git push origin main'; t main-only-push 0 'git -C . push origin main'; t main-only-push 0 'git push origin HEAD:main'; t main-only-push 0 'git push origin --delete old'
t main-only-push 0 'git push origin main 2>&1 | tail -1'; t main-only-push 0 'git status'
# #2386 shell rules: quotes are not part of the refspec; wrapped pushes are read like direct ones
t main-only-push 0 'git push origin "HEAD:main"'; t main-only-push 0 'sh -c "git push origin HEAD:main"'; t main-only-push 0 "bash -lc 'git fetch && git push origin main'"
t main-only-push 0 'flock .git/agents.lock git push origin HEAD:main'; t main-only-push 0 "flock -w 60 .git/agents.lock sh -c 'git fetch -q && git push origin HEAD:main'"
t main-only-push 0 'sh -c "git push origin HEAD:main 2>/dev/null"'; t main-only-push 0 'git commit -m "say (git push origin dev)" -- a'; t main-only-push 0 'git push origin main >log 2>&1'
t main-only-push 2 'sh -c "git push origin HEAD:dev"'; t main-only-push 2 "flock .git/agents.lock sh -c 'git push origin feature/x'"; t main-only-push 2 'flock .git/agents.lock git push origin HEAD:dev'
t main-only-push 2 'git push origin "dev"'; t main-only-push 2 'git push origin main && git push origin dev'; t main-only-push 2 'x="$(git push origin dev)"'
t main-only-push 2 "$(printf 'bash <<X\ngit push origin dev\nX')"; t main-only-push 2 'git push origin >log dev'
# mutants: each breaks one part of the reader and must change the verdict of its planted case
pm(){ local d rc; d="$(mktemp -d)"; cp -L "$H/_lib.sh" "$d/"; sed "$1" "$H/main-only-push.sh" > "$d/m.sh"; n=$((n+1))
  node -e 'process.stdout.write(JSON.stringify({tool_input:{command:process.argv[1]}}))' "$3" | bash "$d/m.sh" >/dev/null 2>&1; rc=$?
  { [ "$rc" = "$2" ] && ! cmp -s "$H/main-only-push.sh" "$d/m.sh"; } || { echo "FAIL main-only-push mutant $1 (rc $rc): $3"; fail=$((fail+1)); }; rm -rf "$d"; }
pm 's/cur=(cur||"")+q;/cur=(cur||"")+"\\""+q+"\\"";/' 2 'git push origin "HEAD:main"'
pm 's/const r=check(w\[k+1\]);if(r)return r/0/' 0 'sh -c "git push origin HEAD:dev"'
pm 's/if(x==="flock"){.*continue}$/if(x==="flock")break;/' 0 'flock .git/agents.lock git push origin HEAD:dev'
pm 's/|:\.\*)\$/|.*)$/' 0 'git push origin dev'
# branches
t no-branch-create 2 'git checkout -b feat'; t no-branch-create 2 'git switch -c feat'; t no-branch-create 2 'git branch feat'; t no-branch-create 2 'git worktree add -b x ../x'
t no-branch-create 0 'git checkout main'; t no-branch-create 0 'git branch -D old'; t no-branch-create 0 'git branch --show-current'; t no-branch-create 0 'git branch -r'
# #2303 no staging by sweep: explicit paths only
t no-git-add-all 2 'git add -A'; t no-git-add-all 2 'git add .'; t no-git-add-all 2 'git add --all'; t no-git-add-all 2 'git commit -a'; t no-git-add-all 2 'git commit -am wip'
t no-git-add-all 2 'git commit --all -m x'; t no-git-add-all 2 'git commit -qam "x"'; t no-git-add-all 2 'git -C /r add -A'; t no-git-add-all 2 'cd r && git add -- .'
t no-git-add-all 2 "flock .git/agents.lock sh -c 'git fetch && git add -A'"; t no-git-add-all 2 'flock -w 60 l git add .'; t no-git-add-all 2 "$(printf 'bash <<X\ngit add --all\nX')"
t no-git-add-all 0 'git add -- path'; t no-git-add-all 0 'git add -- a/b.txt .github/x.yml'; t no-git-add-all 0 'git commit -F msg -- a.txt'; t no-git-add-all 0 'git commit -m "ban git add -A and commit -a"'
t no-git-add-all 0 'git commit -m -a -- f'; t no-git-add-all 0 'git commit --amend --no-edit'; t no-git-add-all 0 'echo git add -A'; t no-git-add-all 0 "grep -rn 'git add .' hooks/"; t no-git-add-all 0 "$(printf 'cat > m <<X\ngit add -A\nX\ngit add -- m')"
# secrets
T="$(mktemp -d)"; git -C "$T" init -q; echo "aws=AK""IA$(printf %s ABCDEFGHIJKLMNOP)" > "$T/a.txt"; git -C "$T" add a.txt
t no-secrets-commit 2 "git -C $T commit -m wip"
t no-secrets-commit 2 'git commit -m "token=ghp_abcdefghijklmnopqrstuvwxyz0123456789"'
git -C "$T" rm -qf --cached a.txt; echo hello > "$T/b.txt"; git -C "$T" add b.txt
t no-secrets-commit 0 "git -C $T commit -m wip"; t no-secrets-commit 0 'git commit -m "fix the thing"'; t no-secrets-commit 0 'git log'
# #1291 dated task folder names are allowed, a real-looking sk- key is still blocked (regex path, no gitleaks)
git -C "$T" rm -qf --cached b.txt; echo "a/TASK-20260323-04_morse-code-visual-ui-long-name/b TASK-net-20260508-01_collapse-public-to-443-xx task-2026-02-15-hybrid-mcp-architecture-long" > "$T/c.txt"; git -C "$T" add c.txt
t no-secrets-commit 0 "git -C $T commit -m wip"
git -C "$T" rm -qf --cached c.txt; echo "key=s""k-$(printf %s abcdefghijklmnopqrstuvwxyz0123456789AB)" > "$T/d.txt"; git -C "$T" add d.txt
t no-secrets-commit 2 "git -C $T commit -m wip"
rm -rf "$T"
# env dumps (container / process environment values never reach the transcript)
e(){ # expect command
  t no-env-dump "$1" "$2"; }
e 2 'docker inspect dagu'; e 2 'docker inspect mm | grep PASSWORD'; e 2 'sudo docker container inspect mm'
e 2 "docker inspect --format '{{json .Config}}' mm"; e 2 "docker inspect -f '{{.Config.Env}}' mm"; e 2 "docker inspect --format='{{json .}}' mm"
e 2 "docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' mm"; e 2 'docker image inspect app:latest'; e 2 "ssh oci-apps 'docker inspect mm'"
e 2 'docker exec dagu env'; e 2 'docker exec -it dagu printenv'; e 2 'docker exec dagu sh -c "env | grep NOREPLY"'; e 2 'docker exec dagu set'
e 2 'docker exec dagu printenv NOREPLY_PASSWORD'; e 2 'docker compose exec dagu env'; e 2 'docker exec dagu bash -lc "echo $MM_CLAUDE_PASSWORD"'
e 2 'env'; e 2 'env | grep TOKEN'; e 2 'printenv'; e 2 'x=$(env); echo ok'; e 2 'export -p'; e 2 'echo $API_KEY | base64'; e 2 'echo "$GITHUB_TOKEN"'
e 2 'cat /proc/1/environ'; e 2 "tr '\\0' '\\n' < /proc/1/environ"; e 2 'sudo cat /proc/*/environ | strings'; e 2 'ps auxe'; e 2 'ps eww 1'
e 2 'docker compose config'; e 2 'docker-compose -f a.yml config'; e 2 'docker compose -f a.yml config | grep PASSWORD'
e 2 'cat /opt/dagu/.env'; e 2 'grep NOREPLY /srv/x/.env'; e 2 'docker exec dagu env | tee /tmp/a | cut -d= -f1'
e 2 'timeout 20 ssh -p 2200 u@h "sudo docker exec dagu env"'; e 2 "$(printf 'ssh h bash <<X\ndocker exec d env\nX')"; e 2 'echo a && docker exec d env'
e 0 'docker exec dagu env | cut -d= -f1'; e 0 "docker exec dagu env | cut -d '=' -f 1 | sort"; e 0 "env | awk -F= '{print \$1}'"; e 0 "env | sed 's/=.*//'"
e 0 'env | grep -c TOKEN'; e 0 "ssh h 'docker exec d env' | cut -d= -f1"; e 0 "docker inspect --format '{{.State.Status}}' mm"; e 0 "docker inspect -f '{{.Config.Image}}' mm"
e 0 "docker inspect --format='{{json .State.Health}}' mm"; e 0 'docker compose config --no-interpolate'; e 0 'docker compose config --services'; e 0 'docker compose ''up -d'
e 0 'env FOO=1 make build'; e 0 '/usr/bin/env bash x.sh'; e 0 'printenv HOME'; e 0 'set -euo pipefail'; e 0 'export PATH=$PATH:/x'; e 0 'echo "$HOME ${#GITHUB_TOKEN}"'
e 0 'echo "$TOKEN" | gh auth login --with-token'; e 0 'echo "docker inspect mm prints env"'; e 0 'grep -rn "docker exec d env" hooks/'; e 0 'git commit -m "env: fix docker inspect"'
e 0 "grep -n '/proc/self/environ' a.kt"; e 0 'ps aux | grep foo'; e 0 'ps -ef'; e 0 'cut -d= -f1 /opt/x/.env'; e 0 'docker logs --tail 20 mm'; e 0 'docker exec d ls /etc'
e 0 "$(printf 'cat > x.py <<X\nenv = 1\nset\nX')"
# the fleet router: the command sits in tool_input.args
r(){ # expect args-json
  local out rc; out="$(printf '{"tool_name":"mcp__cloudy-all-mcp__call_tool","tool_input":{"name":"fleet.vm.ssh_exec","args":%s}}' "$2" | "$H/no-env-dump.sh" 2>&1)"; rc=$?; n=$((n+1))
  [ "$rc" = "$1" ] || { echo "FAIL no-env-dump router expected $1 got $rc: $2"; fail=$((fail+1)); }; }
r 2 '{"vm":"oci-apps","command":"docker exec dagu env"}'; r 2 '{"vm":"oci-apps","cmd":"docker inspect mm"}'; r 2 '{"params":{"script":"cat /proc/1/environ"}}'
r 0 '{"vm":"oci-apps","command":"docker ps"}'; r 0 '{"vm":"oci-apps","command":"docker exec dagu env | cut -d= -f1"}'
# mass delete
W="$(mktemp -d)"; git -C "$W" init -q -b main; git -C "$W" config user.email t@t; git -C "$W" config user.name t
for i in $(seq 1 20); do echo $i > "$W/f$i.txt"; done; git -C "$W" add -A
t no-mass-delete 0 "git -C $W commit -m initial"
git -C "$W" commit -qm initial
git -C "$W" mv f1.txt moved1.txt; git -C "$W" mv f2.txt moved2.txt
t no-mass-delete 0 "git -C $W commit -m moves"
git -C "$W" commit -qm moves
git -C "$W" rm -q --cached -r . >/dev/null
t no-mass-delete 2 "git -C $W commit -m wipe"
t no-mass-delete 0 "git -C $W commit -m 'wipe [mass-delete-ok]'"
git -C "$W" commit -qm wipe; git -C "$W" commit -q --allow-empty -m "x"
t no-mass-delete 2 "git -C $W push origin main"
git -C "$W" reset -q --soft HEAD~1; git -C "$W" commit -q --amend -m 'wipe [mass-delete-ok]'
t no-mass-delete 0 "git -C $W push origin main"
t no-mass-delete 0 'git status'
rm -rf "$W"
# ticket guard (#1585): tool-level cases via raw JSON
g(){ # expect json
  local out rc; out="$(printf '%s' "$2" | "$H/ticket-guard.sh" 2>&1)"; rc=$?; n=$((n+1))
  [ "$rc" = "$1" ] || { echo "FAIL ticket-guard expected $1 got $rc: $2"; fail=$((fail+1)); }
  if [ "$1" = 2 ] && ! printf '%s' "$out" | grep -q "BLOCKED by c3-infra hook ticket-guard"; then echo "FAIL ticket-guard no message: $2"; fail=$((fail+1)); fi; }
gj(){ node -e 'process.stdout.write(JSON.stringify({tool_name:process.argv[1],tool_input:JSON.parse(process.argv[2])}))' "$1" "$2"; }
TG="$(mktemp -d)"; mkdir -p "$TG/tasks/s1"; TK="$TG/tasks/s1/42.json"
echo '{"id":"42","subject":"#42 x","status":"pending"}' > "$TK"
g 2 "$(gj Write "{\"file_path\":\"$TK\",\"content\":\"\"}")"
g 2 "$(gj Write "{\"file_path\":\"$TK\",\"content\":\"{broken\"}")"
g 2 "$(gj Write "{\"file_path\":\"$TK\",\"content\":\"{}\"}")"
g 0 "$(gj Write "{\"file_path\":\"$TK\",\"content\":\"{\\\"id\\\":\\\"42\\\",\\\"subject\\\":\\\"#42 y\\\",\\\"status\\\":\\\"completed\\\"}\"}")"
g 0 "$(gj Write '{"file_path":"/tmp/other/notes.json","content":""}')"
g 2 "$(gj Edit "{\"file_path\":\"$TK\",\"old_string\":\"{\\\"id\\\"\",\"new_string\":\"\"}")"
g 0 "$(gj Edit "{\"file_path\":\"$TK\",\"old_string\":\"pending\",\"new_string\":\"in_progress\"}")"
g 2 "$(gj TaskCreate '{"subject":"x"}')"; g 2 "$(gj TaskUpdate '{"taskId":"1","status":"completed"}')"
g 2 "$(gj Bash '{"command":"rm tasks/s1/42.json"}')"; g 2 "$(gj Bash '{"command":"cd x && rm -f 1___BACKLOG___/1.1.Product-Backlog/tasks/abc/1585.json"}')"
g 2 "$(gj Bash '{"command":"git rm tasks/s1/42.json"}')"; g 2 "$(gj Bash '{"command":"rm -rf tasks/s1/*"}')"
g 2 "$(gj Bash '{"command":"truncate -s 0 tasks/s1/42.json"}')"; g 2 "$(gj Bash '{"command":": > tasks/s1/42.json"}')"
g 2 "$(gj Bash '{"command":"> tasks/s1/42.json"}')"; g 2 "$(gj Bash '{"command":"cp /dev/null tasks/s1/42.json"}')"
g 2 "$(gj Bash '{"command":"find tasks -name 42.json -delete"}')"; g 2 "$(gj Bash '{"command":"mv tasks/s1/42.json /tmp/"}')"
g 0 "$(gj Bash '{"command":"cat tasks/s1/42.json"}')"; g 0 "$(gj Bash '{"command":"ls tasks/s1 | wc -l"}')"
g 0 "$(gj Bash '{"command":"rm -rf build/tmp"}')"; g 0 "$(gj Bash '{"command":"mv tasks/s1/42.json tasks/s2/42.json"}')"
g 0 "$(gj Bash '{"command":"node build.js && git add tasks/s1/42.json"}')"
# #2311 states need their evidence (planted refusals and passes)
tk(){ node -e 'const [s,e,sub]=process.argv.slice(1);console.log(JSON.stringify({id:"42",subject:sub||"#42 x",status:s,metadata:{evidence:JSON.parse(e)}}))' "$@"; }
w(){ node -e 'process.stdout.write(JSON.stringify({tool_name:"Write",tool_input:{file_path:process.argv[1],content:process.argv[2]}}))' "$TK" "$(tk "$@")"; }
CI='"commit":"abc1234","run_id":"123456789"'; ACC='"screenshot":"4___ASSETS___/42/s.png","design_ref":"mock","checked_items":["a"]'
g 2 "$(w BUILT '{}')"; g 2 "$(w BUILT '{"commit":"abc1234"}')"; g 2 "$(w BUILT '{"run_id":"123456789"}')"; g 0 "$(w BUILT "{$CI}")"
g 2 "$(w pending '{}' '#42 BUILT x')"; g 2 "$(w 'ON DEVICE' "{$CI}")"; g 0 "$(w 'ON DEVICE' '{"installed_version":"1.2.3"}')"
g 2 "$(w ACCEPTED '{}')"; g 2 "$(w ACCEPTED '{"design_ref":"m","checked_items":["a"]}')"; g 2 "$(w ACCEPTED '{"screenshot":"s","checked_items":["a"]}')"
g 2 "$(w ACCEPTED '{"screenshot":"s","design_ref":"m","checked_items":[]}')"; g 0 "$(w ACCEPTED "{$ACC}")"
g 2 "$(w 'SHIPPED (awaiting owner phone check)' '{}')"
g 2 "$(gj Edit "{\"file_path\":\"$TK\",\"old_string\":\"pending\",\"new_string\":\"BUILT\"}")"
tk BUILT '{}' > "$TK"; g 0 "$(gj Edit "{\"file_path\":\"$TK\",\"old_string\":\"#42 x\",\"new_string\":\"#42 y\"}")"
g 2 "$(gj Edit "{\"file_path\":\"$TK\",\"old_string\":\"BUILT\",\"new_string\":\"ACCEPTED\"}")"
# mutants: a guard without the requirement lets the planted refusal through
mut(){ local d rc; d="$(mktemp -d)"; sed "$1" "$H/ticket-guard.sh" > "$d/m.sh"; printf '%s' "$2" | bash "$d/m.sh" >/dev/null 2>&1; rc=$?; n=$((n+1)); rm -rf "$d"
  [ "$rc" = 0 ] || { echo "FAIL ticket-guard mutant $1 still refuses (rc $rc)"; fail=$((fail+1)); }; }
tk pending '{}' > "$TK"
mut 's/BUILT:\[\["commit".*\]\],"ON DEVICE"/BUILT:[],"ON DEVICE"/' "$(w BUILT '{}')"
mut 's/"ON DEVICE":\[\["installed_version",has\]\]/"ON DEVICE":[]/' "$(w 'ON DEVICE' '{}')"
mut 's/ACCEPTED:\[\["screenshot".*\]\]};$/ACCEPTED:[]};/' "$(w ACCEPTED '{}')"
rm -rf "$TG"
# session-start (#1585): open index injected, completed omitted; no checkout -> pointer message
BR="$(mktemp -d)"; BT="$BR/1___BACKLOG___/1.1.Product-Backlog/tasks/s1"; mkdir -p "$BT"
echo '{"id":"7","subject":"#7 open one","status":"pending"}' > "$BT/7.json"; echo '{"id":"8","subject":"#8 done one","status":"completed"}' > "$BT/8.json"
o="$(cd /tmp && C3_BACKLOG_REPO="$BR" "$H/backlog-session-start.sh")"; n=$((n+1))
printf '%s' "$o" | grep -q '7 | pending | #7 open one' && printf '%s' "$o" | grep -q 'additionalContext' && ! printf '%s' "$o" | grep -q 'done one' || { echo "FAIL backlog-session-start index: $o"; fail=$((fail+1)); }
o="$(cd /tmp && HOME=/nonexistent CLAUDE_PROJECT_DIR=/nonexistent C3_BACKLOG_REPO=/nonexistent "$H/backlog-session-start.sh")"; n=$((n+1))
printf '%s' "$o" | grep -q 'NOT CHECKED OUT' || { [ -d /home/user/cloud-me-pvt-tasks ] && true; } || { echo "FAIL backlog-session-start missing: $o"; fail=$((fail+1)); }
T="$(mktemp -d)"; mkdir -p "$T/home/my-tasks/1___BACKLOG___/1.1.Product-Backlog/tasks"; n=$((n+1))
o="$(cd /tmp && HOME="$T/home" CLAUDE_PROJECT_DIR=/nonexistent C3_BACKLOG_REPO= C3_BACKLOG_REPO_NAMES="nope my-tasks" sh -c '. "$0/_backlog.sh"; backlog_repo' "$H")"
[ "$o" = "$T/home/my-tasks" ] || { echo "FAIL backlog_repo by C3_BACKLOG_REPO_NAMES: $o"; fail=$((fail+1)); }; rm -rf "$T"
# stop-push (#1585): commits+pushes edits to a bare remote; refuses a blanked ticket
RM="$(mktemp -d)"; git init -q --bare -b main "$RM/o.git"; git -C "$BR" init -q -b main; git -C "$BR" config user.email t@t; git -C "$BR" config user.name t
git -C "$BR" remote add origin "$RM/o.git"; git -C "$BR" add -A; git -C "$BR" commit -qm init; git -C "$BR" push -q origin main; git -C "$BR" fetch -q
echo '{"id":"9","subject":"#9 new","status":"pending"}' > "$BT/9.json"; (cd /tmp && C3_BACKLOG_REPO="$BR" "$H/backlog-stop-push.sh"); n=$((n+1))
[ "$(git -C "$RM/o.git" ls-tree -r main --name-only | grep -c '9.json')" = 1 ] || { echo "FAIL backlog-stop-push did not push new ticket"; fail=$((fail+1)); }
: > "$BT/9.json"; rm "$BT/7.json"; (cd /tmp && C3_BACKLOG_REPO="$BR" "$H/backlog-stop-push.sh" 2>/dev/null); n=$((n+1))
{ git -C "$RM/o.git" show main:1___BACKLOG___/1.1.Product-Backlog/tasks/s1/7.json >/dev/null 2>&1 && [ -n "$(git -C "$RM/o.git" show main:1___BACKLOG___/1.1.Product-Backlog/tasks/s1/9.json)" ]; } || { echo "FAIL backlog-stop-push committed a delete/blank"; fail=$((fail+1)); }
rm -rf "$BR" "$RM"
bash "$(dirname "$0")/relay-inbox.sh" || fail=$((fail+1)); n=$((n+1))
# owner-auto-answer: the wiring denies AskUserQuestion and points to the rule (PreToolUse, JSON on stdout, exit 0)
AQ="$(mktemp -d)"; mkdir -p "$AQ/.claude/hooks"; ln -s "$H" "$AQ/.claude/hooks/c3"
ask(){ # wiring-file -> deny | pass, running every PreToolUse hook the file wires to AskUserQuestion
  node -e 'const j=require(process.argv[1]),{spawnSync}=require("child_process");let v="pass";
for(const e of j.hooks.PreToolUse||[])if(e.matcher==="AskUserQuestion")for(const h of e.hooks){
const o=spawnSync("bash",["-c",h.command],{input:JSON.stringify({tool_name:"AskUserQuestion",tool_input:{questions:[]}}),env:{...process.env,CLAUDE_PLUGIN_ROOT:process.argv[2],CLAUDE_PROJECT_DIR:process.argv[3]},encoding:"utf8"}).stdout;
try{const d=JSON.parse(o).hookSpecificOutput;if(d.permissionDecision==="deny"&&/never asked anything.*hard rule 4/.test(d.permissionDecisionReason))v="deny"}catch{}}
console.log(v)' "$1" "$H/.." "$AQ"; }
aq(){ local o; o="$(ask "$2")"; n=$((n+1)); [ "$o" = "$1" ] || { echo "FAIL owner-auto-answer want $1 got $o: $2"; fail=$((fail+1)); }; }
for w in "$H/hooks.json" "$H/../../../settings.project.json"; do [ -f "$w" ] || continue   # mirrors carry neither
  aq deny "$w"
  # mutants: the hook unwired, or its script missing, lets the call through
  node -e 'const j=require(process.argv[1]);j.hooks.PreToolUse=j.hooks.PreToolUse.filter(e=>e.matcher!=="AskUserQuestion");console.log(JSON.stringify(j))' "$w" > "$AQ/unwired.json"; aq pass "$AQ/unwired.json"
  sed 's/owner-auto-answer\.sh/missing.sh/' "$w" > "$AQ/missing.json"; aq pass "$AQ/missing.json"
done
rm -rf "$AQ"
# owner-question-guard: a reply that asks the owner a question in prose is blocked at Stop (hard rule 4)
oq(){ # want(block|pass) message [extra-json]
  local o v; o="$(OQ_MSG="$2" OQ_EXTRA="${3:-}" node -e 'process.stdout.write(JSON.stringify(Object.assign({session_id:"s",last_assistant_message:process.env.OQ_MSG},JSON.parse(process.env.OQ_EXTRA||"{}"))))' | bash "$H/owner-question-guard.sh" 2>/dev/null)"
  v=pass; printf '%s' "$o" | grep -q '"decision":"block".*hard rule 4' && v=block
  n=$((n+1)); [ "$v" = "$1" ] || { echo "FAIL owner-question-guard want $1 got $v: $2"; fail=$((fail+1)); }; }
oq block "$(printf 'Status.\n\n1. Do you want me to push the fix to main?')"
oq block "Should I deploy Caddy to all servers?"
oq block "- Can you set the PORTAL_DISPATCH_TOKEN secret?"
oq block "Want me to build this in 0_claude-sot?"
oq block "$(printf 'Done.\n\n2. Which option do you prefer, A or B?')"
oq pass  "The fix is pushed (b64c180e78) and CI is green."
oq pass  "Blocked: the fleet deploy needs the owner's consent (one word: deploy)."
oq pass  "$(printf 'The guard asks:\n> Do you want me to push?\nNothing is asked here.')"
oq pass  "$(printf '```\nread -p \"Should I continue?\"\n```\nThe script is fixed.')"
oq pass  'The test checks `Do you want me to push?` strings.'
oq pass  "Why did it fail? The cache was stale, now rebuilt."
oq pass  "Should I deploy it?" '{"stop_hook_active":true}'
oq pass  "Should I deploy it?" '{"agent_id":"a1"}'
# transcript fallback: no last_assistant_message, the last assistant text is read from the transcript
OT="$(mktemp -d)"
printf '%s\n' '{"type":"user","message":{"role":"user","content":"go"}}' '{"type":"assistant","message":{"content":[{"type":"text","text":"1. Do you want me to merge it?"}]}}' > "$OT/t.jsonl"
oq block "" "{\"transcript_path\":\"$OT/t.jsonl\"}"
printf '%s\n' '{"type":"assistant","message":{"content":[{"type":"text","text":"1. Do you want me to merge it?"}]}}' '{"type":"user","message":{"role":"user","content":"yes"}}' > "$OT/u.jsonl"
oq pass  "" "{\"transcript_path\":\"$OT/u.jsonl\"}"
# mutants: each breaks one part and must flip its planted case
om(){ local d o; d="$(mktemp -d)"; cp -L "$H/_profile.sh" "$d/"; sed "$1" "$H/owner-question-guard.sh" > "$d/g.sh"; n=$((n+1))
  o="$(node -e 'process.stdout.write(JSON.stringify(JSON.parse(process.argv[1])))' "$3" | bash "$d/g.sh" 2>/dev/null)"
  { cmp -s "$H/owner-question-guard.sh" "$d/g.sh" || { if [ "$2" = block ]; then printf '%s' "$o" | grep -q '"decision":"block"'; else ! printf '%s' "$o" | grep -q '"decision":"block"'; fi; }; } \
    && { echo "FAIL owner-question-guard mutant $1 not caught"; fail=$((fail+1)); }; rm -rf "$d"; }
om 's/want me to|//' block '{"last_assistant_message":"Want me to build it?"}'
om 's/if(j.stop_hook_active)process.exit(0);//' pass '{"last_assistant_message":"Should I go?","stop_hook_active":true}'
om 's/fence||l.startsWith(">")||//' pass '{"last_assistant_message":"> Should I push?"}'
om 's/decision:"block"/decision:"allow"/' block '{"last_assistant_message":"1. Should I push?"}'
rm -rf "$OT"
# wiring: the Stop list of each wiring file runs the guard
for w in "$H/hooks.json" "$H/../../../settings.project.json"; do [ -f "$w" ] || continue
  n=$((n+1)); node -e 'const j=require(process.argv[1]);process.exit((j.hooks.Stop||[]).some(e=>e.hooks.some(h=>/owner-question-guard\.sh/.test(h.command)))?0:1)' "$w" \
    || { echo "FAIL owner-question-guard not wired at Stop in $w"; fail=$((fail+1)); }
done
bash "$(dirname "$0")/memory-hooks.sh" || fail=$((fail+1)); n=$((n+1))
bash "$(dirname "$0")/beacon-ensure.sh" || fail=$((fail+1)); n=$((n+1))
bash "$(dirname "$0")/agent-tracker.sh" || fail=$((fail+1)); n=$((n+1))
bash "$(dirname "$0")/git-sync.sh" || fail=$((fail+1)); n=$((n+1))
echo "hook tests: $n cases, $fail failed"; [ "$fail" = 0 ]
