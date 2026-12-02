#!/usr/bin/env bash
# Tester (#2041): Cloud Me > Proj > Repos (the bundled data/web/repos-explorer.html, a copy of _git-repos-master A0_repos-tree/dist made by
# data/regen-repos-explorer.py) ends with "Commit activity, all repos": the README.html 7 x 52-week heatmap (the page's inlined copy of
# _git-repos-master 0_registry/commit-days.js) fed with every registry repo summed per day.
#  S  the section sits at the bottom (after the list/table/canvas and the icon legend) with All / area / project chips
#  D  the consolidated total equals the sum of the per-repo histories it carries; every explorer row is listed, included or excluded WITH a reason;
#     a private repo carries no counts
#  R  the page's own renderer: 7 weekday rows, 364 day squares in 52-53 week columns, legend, totals, squares sum == last 52 weeks; chip subsets sum
#     right; the coverage note names every missing repo and its reason
#  X  drift: the bundled copy equals _git-repos-master's dist when that clone sits beside this one (ME_SOT_DIR); CI without the clone skips X
# Each check is proven red by a mutation of a copy of the page.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
cat > "$T/chk.js" <<'JS'
const fs = require('fs'), H = fs.readFileSync(process.argv[2], 'utf8'), P = [], E = (c, m) => P.push(c + '\t' + m);
const sum = o => Object.values(o).reduce((x, y) => x + y, 0), esc = s => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
const seg = a => { const m = new RegExp('/\\*' + a + '\\*/([\\s\\S]*?)/\\*/' + a + '\\*/').exec(H); return m && m[1]; };
const iA = H.indexOf('<section id="act"'), iL = H.indexOf('id="lg"'), iM = H.indexOf('<main>');
if (iA < 0 || !H.includes('Commit activity, all repos')) E('S1', 'no "Commit activity, all repos" section');
else if (iA < iL || iA < iM || H.indexOf('<script>') < iA) E('S1', 'the section is not at the bottom of the page');
for (const k of ['id="fa"', 'id="fp"', 'actChips("fa","a"', 'actChips("fp","p"', '>All<']) if (!H.includes(k)) E('S2', 'area/project chips lack ' + k);
const caS = seg('ACT'), cdS = seg('CDJS'), acS = seg('ACTJS'), jm = /var J=(\{.*?\}),R=J\.rows/s.exec(H);
if (!caS || !cdS || !acS || !jm) { E('D0', 'the page lacks the ACT/CDJS/ACTJS segments or the rows'); }
else {
  const CA = JSON.parse(caS), J = JSON.parse(jm[1].replace(/\\u003c/g, '<')), CD = eval(cdS), F = new Function('esc', acS + ';return{actSum:actSum,actCov:actCov}')(esc);
  let wt = 0; for (const r of CA.repos) if (r.included) { if (sum(r.days) !== r.total) E('D1', `${r.name}: days sum ${sum(r.days)} != total ${r.total}`); wt += r.total; }
  const pd = {}; for (const r of CA.repos) if (r.included) for (const [d, n] of Object.entries(r.days)) pd[d] = (pd[d] || 0) + n;
  if (CA.total !== wt || sum(CA.days) !== wt || JSON.stringify(Object.entries(pd).sort()) !== JSON.stringify(Object.entries(CA.days).sort())) E('D1', `consolidated total ${CA.total} (days ${sum(CA.days)}) != sum of the per-repo histories ${wt}`);
  const names = new Set(CA.repos.map(r => r.name)); for (const r of J.rows) if (!names.has(r.name)) E('D2', r.name + ' is not listed (silent partial)');
  for (const r of CA.repos) { if (!r.included && !r.reason) E('D2', r.name + ' excluded without a reason'); if (r.visibility === 'private' && (r.included || r.days)) E('D3', 'private ' + r.name + ' carries counts'); }
  if (CA.repos_included < 40 || CA.repos_included + CA.repos_excluded !== CA.repos.length) E('D4', `included ${CA.repos_included}, excluded ${CA.repos_excluded}, listed ${CA.repos.length}`);
  const x = F.actSum(CA, '', ''); if (x.total !== CA.total) E('R1', `the page sums ${x.total}, the data says ${CA.total}`);
  const svg = CD.heatmap(CD.summarize(x.days), 'n'), cells = [...svg.matchAll(/<rect x="(\d+)"[^>]*data-n="(\d+)"/g)], cols = new Set(cells.map(m => m[1])).size;
  const rows = (svg.match(/<text [^>]*>(Sun|Mon|Tue|Wed|Thu|Fri|Sat)</g) || []).length, tot = +((/last 52 weeks <b>(\d+)</.exec(svg) || [])[1]);
  if (rows !== 7) E('R2', rows + ' weekday rows');
  if (cells.length !== 364 || cols < 52 || cols > 53) E('R2', `${cells.length} day squares in ${cols} columns`);
  if (cells.reduce((a, m) => a + +m[2], 0) !== tot) E('R2', 'squares do not sum to the last 52 weeks');
  for (const t of ['in history <b>', 'first <b>', 'latest <b>', 'busiest day', 'busiest week', 'active days', '>less<', '>more<', 'commits per day']) if (!svg.includes(t)) E('R2', 'heatmap lacks ' + t);
  for (const a of [...new Set(CA.repos.map(r => r.area_code))]) { let w = 0; for (const r of CA.repos) if (r.included && r.area_code === a) w += r.total; if (F.actSum(CA, a, '').total !== w) E('R3', `area ${a} sums wrong`); }
  const cov = F.actCov(x, CA); for (const r of CA.repos) if (!r.included && (!cov.includes(esc(r.name)) || !cov.includes(esc(r.reason)))) E('R4', 'the coverage note omits ' + r.name + ' or its reason');
}
if (P.length) { console.log(P.slice(0, 10).join('\n')); process.exit(1); }
JS
check() { node "$T/chk.js" "$1" 2>&1; }
H="$APP/data/web/repos-explorer.html"
o=$(check "$H"); if [ $? -eq 0 ]; then ok "S/D/R: bottom section, consolidated total == sum of the per-repo histories, every repo listed, private no counts, 7x52 renderer, chips, coverage"; else bad "$o"; fi
SOT="${ME_SOT_DIR:-$(cd "$APP/../.." && pwd)}"
if [ -d "$SOT/git-repos-master/A0_repos-tree/dist" ]; then
  python3 -I "$APP/data/regen-repos-explorer.py" --check --sot "$SOT" >/dev/null 2>&1 && ok "X: the bundled explorer equals _git-repos-master dist" || bad "X: data/web/repos-explorer.* drift from _git-repos-master (run data/regen-repos-explorer.py)"
else echo "  SKIP: X drift check (no _git-repos-master clone at $SOT)"; fi
mut() { cp "$H" "$T/m.html"; python3 -I -c 'import sys;p=sys.argv[1];s=open(p,encoding="utf-8").read();a,b=sys.argv[2],sys.argv[3];assert a in s,a;open(p,"w",encoding="utf-8").write(s.replace(a,b,1))' "$T/m.html" "$2" "$3" || { bad "mutation does not apply: $1"; return; }
  if check "$T/m.html" >/dev/null; then bad "mutation stayed green: $1"; else ok "mutation red: $1"; fi; }
mut "the section is dropped" 'Commit activity, all repos<span' 'Activity<span'
mut "the section moves above the list" '<header>' '<section id="act"></section><header>'
mut "a private repo is counted" '"visibility":"private","included":false' '"visibility":"private","included":true,"total":1,"days":{"2026-01-01":1}'
mut "an excluded repo loses its reason" '"included":false,"reason":"' '"included":false,"reasonx":"'
mut "the consolidated sum is inflated" '"total":' '"total":1'
mut "the renderer draws 6 rows" 'for (let r = 0; r < 7; r++) { const t' 'for (let r = 0; r < 6; r++) { const t'
mut "the legend is dropped" '>more</text>' '></text>'
mut "the coverage note omits the missing repos" 'Object.keys(by).sort().forEach(function(k){h+=' '[].forEach(function(k){h+='
mut "an area chip sums every repo" 'return(!a||r.area_code===a)' 'return(true||r.area_code===a)'
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
