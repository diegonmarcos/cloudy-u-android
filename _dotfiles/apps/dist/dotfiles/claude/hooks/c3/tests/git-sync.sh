#!/bin/bash
# The Stop hooks on a SHARED clone (_git-sync.sh), against bare remotes: generated conflicts are rebuilt and pushed, any
# other conflict is aborted, an open rebase is left alone, a busy lock writes nothing, and nothing is ever left stuck.
# C3_HOOKS_UNDER_TEST points the suite at another copy of the hooks (the mutant below).
H="$(cd "$(dirname "$0")/.." && pwd)"; U="${C3_HOOKS_UNDER_TEST:-$H}"; . "$H/_memory.sh"
D="$(AM_DIR= am_dir)" || { echo "FAIL git-sync: am tool not found from $H"; exit 1; }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT; fails=0; n=0; k=0
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@t GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@t
ok() { n=$((n+1)); if eval "$2" >/dev/null 2>&1; then :; else echo "FAIL git-sync: $1"; fails=$((fails+1)); fi; }
stuck() { [ -e "$1/.git/rebase-merge" ] || [ -e "$1/.git/rebase-apply" ] || [ -e "$1/.git/MERGE_HEAD" ]; }
head_of() { git -C "$1" rev-parse main; }
P=1___BACKLOG___/1.1.Product-Backlog
ticket() { echo "{\"id\":\"$2\",\"subject\":\"$3\",\"status\":\"pending\"}" > "$1/$P/tasks/s1/$2.json"; }
build() { (cd "$1/$P" && node build.js); }
save() { git -C "$1" add -A && git -C "$1" commit -qm "$2" && git -C "$1" push -q origin main; }
# fresh pair: $A is the hook's clone, $B another writer
pair() {
  k=$((k+1)); O="$T/$k/o.git"; A="$T/$k/a"; B="$T/$k/b"
  git init -q --bare -b main "$O"; git init -q -b main "$A"; git -C "$A" remote add origin "$O"
  mkdir -p "$A/$P/tasks/s1" "$A/$P/dist" "$A/$P/test"
  cat > "$A/$P/build.js" <<'JS'
const fs = require('fs'); const d = 'tasks/s1/';
const l = fs.readdirSync(d).sort().map((f) => JSON.parse(fs.readFileSync(d + f)).subject);
fs.writeFileSync('dist/list.md', l.join('\n') + '\n'); fs.writeFileSync('dist/count.md', l.length + '\n');
JS
  cat > "$A/$P/test/assert-metadata.js" <<'JS'
const fs = require('fs'); process.chdir(process.argv[2]);
if (fs.existsSync('test/fail') || +fs.readFileSync('dist/count.md') !== fs.readdirSync('tasks/s1').length) process.exit(1);
JS
  ticket "$A" 1 one; build "$A"; save "$A" seed; git clone -q "$O" "$B"
}
hook() { (cd /tmp && C3_BACKLOG_REPO="$A" bash "$U/backlog-stop-push.sh" 2>&1); }
dist_conflict() { pair; ticket "$B" 2 theirs; build "$B"; save "$B" theirs; ticket "$A" 3 ours; build "$A"; }

# 1. conflicting dist: rebuilt, committed, pushed
dist_conflict; o="$(hook)"
ok "dist conflict: pushed" '[ "$(head_of "$A")" = "$(head_of "$O")" ]'
ok "dist conflict: list rebuilt from both sides" '[ "$(git -C "$O" show main:$P/dist/list.md | tr "\n" " ")" = "one theirs ours " ]'
ok "dist conflict: merge commit has the trailer" 'git -C "$O" log -1 --format=%B main | grep -q "^Co-Authored-By:"'
ok "dist conflict: nothing stuck" '! stuck "$A"'
# 2. conflicting ticket: aborted, local commit kept
pair; ticket "$B" 1 theirs; save "$B" theirs; ticket "$A" 1 ours; t="$(head_of "$O")"; o="$(hook)"; rc=$?
ok "ticket conflict: exit 0 with a warning" '[ $rc = 0 ] && printf "%s" "$o" | grep -q "merge aborted"'
ok "ticket conflict: local commit kept" 'git -C "$A" show main:$P/tasks/s1/1.json | grep -q ours && [ "$(head_of "$O")" = "$t" ]'
ok "ticket conflict: nothing stuck, tree clean" '! stuck "$A" && [ -z "$(git -C "$A" status --porcelain)" ]'
# 3. the check fails after the rebuild: aborted, nothing rebuilt left behind
dist_conflict; : > "$A/$P/test/fail"; t="$(head_of "$O")"; o="$(hook)"
ok "failed check: warned, not pushed" 'printf "%s" "$o" | grep -q "merge aborted" && [ "$(head_of "$O")" = "$t" ]'
ok "failed check: nothing stuck, tree clean" '! stuck "$A" && [ -z "$(git -C "$A" status --porcelain)" ]'
# 4. an open rebase is not touched
pair; mkdir "$A/.git/rebase-merge"; ticket "$A" 3 ours; t="$(head_of "$A")"; o="$(hook)"; rc=$?
ok "open rebase: exit 0 with a warning" '[ $rc = 0 ] && printf "%s" "$o" | grep -q "rebase-merge exists"'
ok "open rebase: untouched" '[ -d "$A/.git/rebase-merge" ] && [ -z "$(ls -A "$A/.git/rebase-merge")" ] && [ "$(head_of "$A")" = "$t" ] && git -C "$A" diff --cached --quiet'
# 5. busy lock: nothing written
pair; ticket "$A" 3 ours; t="$(head_of "$A")"
exec 8>>"$A/.git/agents.lock"; flock 8; o="$(C3_GIT_LOCK_WAIT=1 hook 8>&-)"; rc=$?; exec 8>&-
ok "busy lock: exit 0 with a note" '[ $rc = 0 ] && printf "%s" "$o" | grep -q "lock not acquired"'
ok "busy lock: nothing written" '[ "$(head_of "$A")" = "$t" ] && git -C "$A" diff --cached --quiet'
# 6. staged work of another agent outside the backlog is not swept into the auto-save commit
pair; echo x > "$A/other.txt"; git -C "$A" add other.txt; ticket "$A" 3 ours; o="$(hook)"
ok "foreign staged file stays staged, ticket pushed" '[ "$(git -C "$A" diff --cached --name-only)" = other.txt ] && git -C "$O" cat-file -e main:$P/tasks/s1/3.json'

# 6b. a caller that already holds the lock hands it down: no self-deadlock
pair; ticket "$A" 3 ours
exec 8>>"$A/.git/agents.lock"; flock 8; o="$(C3_GIT_LOCK_WAIT=1 hook)"; exec 8>&-
ok "inherited lock: committed and pushed" '[ "$(head_of "$A")" = "$(head_of "$O")" ] && git -C "$O" cat-file -e main:$P/tasks/s1/3.json'
# 6c. a hung network gives up in time, the commit stays local, nothing is stuck
printf '#!/bin/sh\nexec sleep 30\n' > "$T/hang"; chmod +x "$T/hang"
pair; ticket "$A" 3 ours; t="$(head_of "$O")"; git -C "$A" remote set-url origin ssh://hang.invalid/o.git
SECONDS=0; o="$(GIT_SSH_COMMAND="$T/hang" C3_GIT_NET_TIMEOUT=1 hook)"; rc=$?
ok "hung fetch: exit 0, gave up in time" '[ $rc = 0 ] && [ $SECONDS -lt 10 ] && printf "%s" "$o" | grep -q "fetch failed"'
ok "hung fetch: commit kept local, nothing stuck" '[ "$(head_of "$A")" != "$t" ] && [ "$(head_of "$O")" = "$t" ] && ! stuck "$A"'
pair; ticket "$A" 3 ours; t="$(head_of "$O")"; git -C "$A" remote set-url --push origin ssh://hang.invalid/o.git
SECONDS=0; o="$(GIT_SSH_COMMAND="$T/hang" C3_GIT_NET_TIMEOUT=1 hook)"; rc=$?
ok "hung push: exit 0, commit kept local" '[ $rc = 0 ] && [ $SECONDS -lt 10 ] && printf "%s" "$o" | grep -q "push failed" && [ "$(head_of "$A")" != "$t" ] && [ "$(head_of "$O")" = "$t" ]'
# 6d. the defaults fit inside the Stop hooks' timeout with at least 15 s to spare, wherever that timeout is declared
budget=$(( $(sed -n 's/.*C3_GIT_LOCK_WAIT:-\([0-9]*\).*/\1/p' "$H/_git-sync.sh") + 2 * $(sed -n 's/.*C3_GIT_NET_TIMEOUT:-\([0-9]*\).*/\1/p' "$H/_git-sync.sh") ))
for f in "$H/hooks.json" "$H/../../../settings.project.json" "$H/../../settings.json"; do
  [ -f "$f" ] || continue
  least=$(node -e 'const h=JSON.parse(require("fs").readFileSync(process.argv[1],"utf8")).hooks.Stop.flatMap((s)=>s.hooks).filter((x)=>/(backlog|memory)-stop-push/.test(x.command));console.log(Math.min(...h.map((x)=>x.timeout)))' "$f")
  ok "time budget $budget s fits the $least s hook timeout of ${f##*/}" '[ $((budget + 15)) -le "$least" ]'
done

# memory hook: M is the store; entries written without a ledger line conflict in the generated index only
M=4___ASSETS___/4.3.Memory
mpair() {
  k=$((k+1)); O="$T/$k/o.git"; A="$T/$k/a"; B="$T/$k/b"
  git init -q --bare -b main "$O"; git init -q -b main "$A"; git -C "$A" remote add origin "$O"
  mkdir -p "$A/$M/home-diego/memory" "$A/$M/home-diego/memory-entries" "$A/$M/cloud-x/_repo" "$A/4___ASSETS___/4.2.Config"
  ln -s ../../cloud-x "$A/$M/home-diego/memory-entries/cloud-x"
  printf '%s\n' '{"memory":{"homes":["home-diego"],"files":[],"repos":{"cloud-x":["_repo"]},"framework_dirs":["_index","_ledger"]}}' > "$A/4___ASSETS___/4.2.Config/layout.json"
  entry "$A" seed; node "$D/am.mjs" migrate --write --root "$A" >/dev/null; save "$A" seed; git clone -q "$O" "$B"
}
entry() { printf '%s\n' '---' "name: Fact $2" "description: fixture fact $2" 'type: reference' '---' '' 'Body.' > "$1/$M/cloud-x/_repo/reference_$2.md"; }
indexed() { entry "$1" "$2"; node "$D/am.mjs" migrate --write --root "$1" >/dev/null; node "$D/am.mjs" index --root "$1" >/dev/null; rm -rf "$1/$M/_ledger"; git -C "$1" checkout -q -- "$M/_ledger" 2>/dev/null; }
mhook() { AM_DIR="$D" AM_ROOT="$A" bash "$U/memory-stop-push.sh" 2>&1; }
mpair; indexed "$B" theirs; save "$B" theirs; indexed "$A" ours; o="$(mhook)"
ok "memory index conflict: pushed" '[ "$(head_of "$A")" = "$(head_of "$O")" ]'
ok "memory index conflict: index lists both, nothing stuck" 'git -C "$O" show main:$M/home-diego/memory/MEMORY.md | grep -c "reference_\(ours\|theirs\).md" | grep -qx 2 && ! stuck "$A"'
# a real am add on both sides also appends to the same ledger file: not generated, so aborted
mpair; echo x > "$T/body"; add() { node "$D/am.mjs" add --root "$1" --scope S1 --repo cloud-x --type project --slug "$2" --description "$2" --body-file "$T/body" >/dev/null; }
add "$B" theirs; save "$B" theirs; add "$A" ours; t="$(head_of "$O")"; o="$(mhook)"
ok "memory ledger conflict: aborted, commit kept" 'printf "%s" "$o" | grep -q "merge aborted" && [ "$(head_of "$O")" = "$t" ] && git -C "$A" cat-file -e main:$M/cloud-x/_repo/project_ours.md'
ok "memory ledger conflict: nothing stuck, tree clean" '! stuck "$A" && [ -z "$(git -C "$A" status --porcelain)" ]'
# with merge=union on the ledger (cloud-me-pvt-my-ai .gitattributes) the same two appends merge and keep both lines
mpair; echo "$M/_ledger/*.jsonl merge=union" > "$B/.gitattributes"; save "$B" attr; git -C "$A" pull -q origin main
add "$B" theirs; save "$B" theirs; add "$A" ours; theirs="$(head_of "$O")"; o="$(mhook)"
ok "ledger union: merged and pushed, nothing stuck" '[ "$(head_of "$A")" = "$(head_of "$O")" ] && [ "$(head_of "$O")" != "$theirs" ] && ! stuck "$A"'
ledger() { git -C "$O" ls-tree -r --name-only main -- "$M/_ledger" | grep '\.jsonl$' | while read -r f; do git -C "$O" show "main:$f"; done; }
ok "ledger union: both lines kept" 'ledger | grep -q project_ours && ledger | grep -q project_theirs'
ok "ledger union: every line is one JSON object" 'ledger | node -e "require(\"fs\").readFileSync(0,\"utf8\").split(\"\\n\").filter(Boolean).forEach((l)=>{if(typeof JSON.parse(l)!==\"object\")process.exit(1)})"'
ok "ledger union: ledger-check HEAD~1 (the CI base) accepts the merge" 'node "$D/am.mjs" ledger-check HEAD~1 --root "$A"'

# 7. mutant: with the old pull --rebase the dist conflict case must fail
if [ -z "${C3_HOOKS_UNDER_TEST:-}" ]; then
  cp -rL "$H" "$T/mutant"
  printf '%s\n' 'gs_sync() { timeout 40 git pull -q --rebase origin main >/dev/null 2>&1; timeout 40 git push -q origin main >/dev/null 2>&1; }' >> "$T/mutant/_git-sync.sh"
  m="$(C3_HOOKS_UNDER_TEST="$T/mutant" AM_DIR="$D" bash "$H/tests/git-sync.sh" 2>&1)"
  ok "mutant pull --rebase is caught" 'printf "%s" "$m" | grep -q "FAIL git-sync: dist conflict: pushed" && printf "%s" "$m" | grep -q "FAIL git-sync: dist conflict: nothing stuck"'
fi
echo "git-sync hooks: $n checks, $fails failure(s)"
[ $fails = 0 ]
