#!/usr/bin/env bash
# Mutation proof for tests/test-am.sh (#2098): each mutant breaks one rule of am.mjs (a design
# requirement); the suite must go RED on every one. A mutant whose search text is not found is a
# failure too (the proof would otherwise silently test nothing). Exit 0 = every mutant killed.
set -uo pipefail
D="$(cd "$(dirname "$0")/.." && pwd)"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
killed=0; survived=0; missing=0; i=0
mutant() { # <label> <search> <replace>
  i=$((i+1)); local f="$T/m$i.mjs"
  if ! node -e 'const fs=require("fs");const [src,dst,a,b]=process.argv.slice(1);const s=fs.readFileSync(src,"utf8");if(!s.includes(a))process.exit(3);fs.writeFileSync(dst,s.replace(a,b))' "$D/am.mjs" "$f" "$2" "$3"; then
    echo "MISSING mutant $i ($1): search text not in am.mjs"; missing=$((missing+1)); return; fi
  if AM_IMPL="$f" bash "$D/tests/test-am.sh" >/dev/null 2>&1; then echo "SURVIVED mutant $i: $1"; survived=$((survived+1)); else killed=$((killed+1)); fi
}
mutant "containers may write active" "const status = w.status === 'proposed' ? 'proposed' : (a.status || 'active');" "const status = a.status || 'active';"
mutant "no ledger line" "fs.appendFileSync(f, JSON.stringify(line) + '\n');" "void f;"
mutant "secrets in bodies pass lint" "if (!sealed && sp.test(e.body)) errors.push(" "if (false && sp.test(e.body)) errors.push("
mutant "secrets in descriptions pass lint" "if (sp.test(fmText)) errors.push(" "if (false) errors.push("
mutant "writes do not regenerate the index" "  const lf = ledgerAppend(schema, repo, led);
  const r = writeIndexes(schema, repo, opts);" "  const lf = ledgerAppend(schema, repo, led);
  const r = { changed: [] };"
mutant "expiry never fires" "new Date(e.data.review_after) <= now) actions.push({ id: e.id, to: 'stale'" "new Date(e.data.review_after) > now) actions.push({ id: e.id, to: 'stale'"
mutant "stale never archives" "to: 'archived', reason: \`stale for" "to: 'stale', reason: \`stale for"
mutant "agents supersede owner-confirmed entries" "if (oe.owner_confirmed && !ne.owner_confirmed) throw" "if (false) throw"
mutant "owner-confirmed loses contradictions" "if (owner.length) {" "if (false) {"
mutant "contradictions stay active" "actions.push({ id: e.id, to: 'disputed'" "actions.push({ id: e.id, to: 'active'"
mutant "parity ignores body changes" "if (n.body_sha256 !== o.body_sha256) fails.push" "if (false) fails.push"
mutant "parity ignores removed entries" "if (!n) { fails.push(\`a: entry" "if (!n) { continue; fails.push(\`a: entry"
mutant "parity ignores OWNER-RULES rewrites" "if (!or.startsWith(" "if (false && !or.startsWith("
mutant "migrate drops status" "if (d.status === undefined) f.status = 'active';" ""
mutant "migrate drops unknown keys" "    } else fm.push(line);" "    } else { fm = fm.filter((x) => !/^custom_key:/.test(x)); fm.push(line); }"
mutant "no review clock on writes" "review_after: typeDays ? addDays(ts, typeDays) : null," "review_after: null,"
mutant "every status indexed" "const indexed = (schema, e) => !!(schema.statuses[e.status] || {}).indexed && !!(schema.scopes[e.scope] || {}).indexed;" "const indexed = () => true;"
mutant "phone may write" "if (w.read_only) throw" "if (false) throw"
mutant "S3 written to the store" "if (scope === 'S3') throw" "if (false) throw"
mutant "path traversal allowed" "if (!SEG.test(repoDir || '') ||" "if (false ||"
mutant "no duplicate merge" "jaccard(e.description, a.description) >= schema.lifecycle.duplicate_jaccard) || null;" "false) || null;"
mutant "recall returns archived" "const statuses = new Set(opts.statuses || ['active', 'stale']);" "const statuses = new Set(['active', 'stale', 'archived', 'superseded', 'rejected', 'disputed', 'proposed']);"
mutant "ledger-check blind" "if (!now.startsWith(before)) bad.push(f);" "if (false) bad.push(f);"
mutant "sealed bodies stay plaintext" "text = sealText(schema, text);" "void 0;"
mutant "session tag not truncated" "session: a.session ? String(a.session).slice(0, 6) : (oldE?.data.session ?? null)," "session: a.session ?? null,"
mutant "proposals overwrite active entries" "if (oldE && oldE.status === 'active' && status === 'proposed') throw" "if (false) throw"
mutant "promote from any status" "if (a.from && !a.from.includes(oe.status)) throw" "if (false) throw"
mutant "lean view leaks S1" "const pool = entries.filter((e) => indexed(schema, e) && b.scopes.includes(e.scope))" "const pool = entries.filter((e) => indexed(schema, e))"
mutant "rollback keeps the bad body" "replace(/\n---\n[\s\S]*\$/, '\n---\n' + bodyOf(prev));" "replace(/\n---\n[\s\S]*\$/, '\n---\n' + bodyOf(cur));"
mutant "secret allowlist too wide" "const sp = { test: (t) => re0.test(al ? String(t).replace(new RegExp(al.pattern, 'g'), al.replace) : String(t)) };" "const sp = { test: () => false };"
echo "am mutants: $i, killed $killed, survived $survived, missing $missing"
[ $survived = 0 ] && [ $missing = 0 ]
