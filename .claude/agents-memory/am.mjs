#!/usr/bin/env node
// am.mjs: the Agents Memory CLI and library (#2098). ONE implementation for every writer and reader:
// the local `am` CLI, the hooks, and infra-ai_am-api (which vendors a byte copy of this file and of
// memory.schema.json; a test fails when the copy drifts). Stdlib only, Node 22.
//
// Data lives in cloud-me-pvt-my-ai 4___ASSETS___/4.3.Memory (never in this repo). Nothing is ever
// deleted or blanked: superseded, expired, rejected and archived entries stay on disk with a status.
// Every write updates `updated`, appends a ledger line and regenerates the index in the same commit.
//
// usage: am <command> [args]   (am help)
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { execFileSync, spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));

// ── schema and store location ────────────────────────────────────────────────
export function loadSchema(p) {
  const f = p || process.env.AM_SCHEMA || path.join(HERE, 'memory.schema.json');
  return JSON.parse(fs.readFileSync(f, 'utf8'));
}

/** The memory repo checkout: --root, AM_ROOT, else the usual clone places. Returns null when none is present. */
export function findRepo(schema, explicit) {
  const names = schema.store.repo_dir_names;
  const cands = [explicit, process.env.AM_ROOT];
  const bases = [process.env.CLAUDE_PROJECT_DIR && path.join(process.env.CLAUDE_PROJECT_DIR, '..'),
    process.env.AGENT_GIT_TREE, process.env.HOME && path.join(process.env.HOME, 'git'), process.env.HOME, '/home/user', '/home/appuser/git'];
  for (const b of bases) if (b) for (const n of names) cands.push(path.join(b, n));
  for (const c of cands) if (c && fs.existsSync(path.join(c, schema.store.root))) return path.resolve(c);
  return null;
}

export const storeRoot = (schema, repo) => path.join(repo, schema.store.root);

// ── front matter ─────────────────────────────────────────────────────────────
// A small YAML subset that covers every entry written so far: top-level `key: value`, one nested
// block (metadata:) of indented `key: value`, flow lists `[a, b]`. Raw lines are kept so a rewrite
// touches only the keys it changes; unknown keys survive byte for byte.
const KEY = /^([A-Za-z_][\w-]*):(.*)$/;

export function parseScalar(v) {
  v = v.trim();
  if (v === '' || v === 'null' || v === '~') return null;
  if (v === 'true') return true;
  if (v === 'false') return false;
  if (/^-?\d+$/.test(v)) return Number(v);
  if (v.startsWith('[') && v.endsWith(']')) {
    const inner = v.slice(1, -1).trim();
    if (!inner) return [];
    return splitFlow(inner).map(parseScalar);
  }
  if (v.startsWith('"') && v.endsWith('"') && v.length >= 2) { try { return JSON.parse(v); } catch { return v.slice(1, -1); } }
  if (v.startsWith("'") && v.endsWith("'") && v.length >= 2) return v.slice(1, -1).replace(/''/g, "'");
  return v;
}

function splitFlow(s) {
  const out = []; let cur = ''; let q = null;
  for (const ch of s) {
    if (q) { cur += ch; if (ch === q) q = null; continue; }
    if (ch === '"' || ch === "'") { q = ch; cur += ch; continue; }
    if (ch === ',') { out.push(cur); cur = ''; continue; }
    cur += ch;
  }
  out.push(cur);
  return out.map((x) => x.trim()).filter((x) => x !== '');
}

export function renderScalar(v) {
  if (v === null || v === undefined) return '';
  if (typeof v === 'boolean' || typeof v === 'number') return String(v);
  if (Array.isArray(v)) return '[' + v.map((x) => renderScalar(x)).join(', ') + ']';
  const s = String(v);
  if (s === '' || /^[\s\-?:,[\]{}#&*!|>'"%@`]/.test(s) || /:\s|\s#|[\n\r]|^(true|false|null|~|-?\d+)$/.test(s) || s !== s.trim()) return JSON.stringify(s);
  return s;
}

/** Split an entry file into {hasFm, fmLines, body, data}. data merges nested metadata.* under top-level keys (top-level wins). */
export function parseEntry(text) {
  const lines = text.split('\n');
  if (lines[0] !== '---') return { hasFm: false, fmLines: [], body: text, data: {}, top: {} };
  let end = -1;
  for (let i = 1; i < lines.length; i++) if (lines[i] === '---') { end = i; break; }
  if (end < 0) return { hasFm: false, fmLines: [], body: text, data: {}, top: {} };
  const fmLines = lines.slice(1, end);
  const body = lines.slice(end + 1).join('\n');
  const top = {}; const nested = {};
  let cur = null;
  for (const l of fmLines) {
    const m = l.match(KEY);
    if (m) { cur = m[1]; top[cur] = parseScalar(m[2]); continue; }
    const n = l.match(/^\s+([A-Za-z_][\w-]*):(.*)$/);
    if (n && cur) { nested[cur] = nested[cur] || {}; nested[cur][n[1]] = parseScalar(n[2]); if (top[cur] === null) top[cur] = nested[cur]; }
  }
  const data = {};
  for (const [k, v] of Object.entries(nested)) if (v && typeof v === 'object') for (const [kk, vv] of Object.entries(v)) data[kk] = vv;
  for (const [k, v] of Object.entries(top)) if (!(v && typeof v === 'object' && !Array.isArray(v))) data[k] = v;
  return { hasFm: true, fmLines, body, data, top };
}

/** Set top-level keys, keeping every other line as is. A key already at top level is rewritten in place. */
export function setFields(text, fields) {
  const p = parseEntry(text);
  let fm = p.hasFm ? p.fmLines.slice() : [];
  for (const [k, v] of Object.entries(fields)) {
    if (v === undefined) continue;
    const line = `${k}: ${renderScalar(v)}`.replace(/\s+$/, '');
    const i = fm.findIndex((l) => { const m = l.match(KEY); return m && m[1] === k; });
    if (i >= 0) {
      // drop continuation lines of a block value being replaced by a scalar
      let j = i + 1; while (j < fm.length && /^\s+\S/.test(fm[j]) && !KEY.test(fm[j])) j++;
      fm.splice(i, j - i, line);
    } else fm.push(line);
  }
  return '---\n' + fm.join('\n') + '\n---\n' + (p.hasFm ? p.body : p.body);
}

export const bodyOf = (text) => parseEntry(text).body;
export const sha256 = (s) => crypto.createHash('sha256').update(s).digest('hex');

// ── store scan ───────────────────────────────────────────────────────────────
function readLayout(schema, repo) {
  try { return JSON.parse(fs.readFileSync(path.join(repo, schema.store.layout), 'utf8')).memory || {}; } catch { return {}; }
}

export function scopeOfDir(d) {
  if (d === '_owner') return 'S0';
  if (d === '_shared') return 'S4';
  if (d === '_roles') return 'S2';
  return 'S1';
}

/** Every entry file under the store: {id, rel, repoDir, child, file, type, slug, text, data, body}. */
export function scan(schema, repo) {
  const root = storeRoot(schema, repo);
  const skip = new Set([...schema.store.homes, ...schema.store.framework_dirs]);
  const out = [];
  for (const d of fs.readdirSync(root).sort()) {
    if (skip.has(d)) continue;
    const dp = path.join(root, d);
    if (!fs.statSync(dp).isDirectory()) continue;
    for (const c of fs.readdirSync(dp).sort()) {
      const cp = path.join(dp, c);
      if (!fs.statSync(cp).isDirectory()) continue;
      for (const f of fs.readdirSync(cp).sort()) {
        if (!f.endsWith('.md')) continue;
        const fp = path.join(cp, f);
        if (fs.lstatSync(fp).isSymbolicLink()) continue;
        out.push(entryFrom(schema, d, c, f, fs.readFileSync(fp, 'utf8')));
      }
    }
  }
  return out;
}

export function entryFrom(schema, repoDir, child, file, text) {
  const p = parseEntry(text);
  const m = file.match(/^([a-z]+)_(.+)\.md$/);
  const prefType = m && schema.types[m[1]] ? m[1] : null;
  const d = p.data;
  const type = d.type || prefType || 'reference';
  const slug = m && prefType ? m[2] : file.replace(/\.md$/, '');
  const scope = d.scope || scopeOfDir(repoDir);
  const status = d.status || schema.frontmatter.defaults.status;
  const e = {
    id: `${repoDir}/${child}/${file.replace(/\.md$/, '')}`, rel: `${repoDir}/${child}/${file}`, repoDir, child, file,
    type, slug, scope, status, text, data: d, body: p.body, hasFm: p.hasFm,
    name: d.name ?? slug, description: d.description ?? '',
    sensitivity: d.sensitivity || 'normal', owner_confirmed: d.owner_confirmed === true,
    pointer: `../${schema.store.entries_view}/${repoDir}/${child}/${file}`,
  };
  e.role = scope === 'S2' ? child : (d.role ?? null);
  return e;
}

export function readHomeProfile(schema, repo, home) {
  const f = path.join(storeRoot(schema, repo), home, schema.store.home_profile_file);
  try { return JSON.parse(fs.readFileSync(f, 'utf8')); } catch { return null; }
}

// ── index generation ─────────────────────────────────────────────────────────
export const tokens = (schema, s) => Math.ceil(s.length / schema.budgets.chars_per_token);
const marker = (schema, e) => (schema.statuses[e.status] || {}).marker || '';
const indexed = (schema, e) => !!(schema.statuses[e.status] || {}).indexed && !!(schema.scopes[e.scope] || {}).indexed;

export function indexLine(schema, e) {
  const d = e.data;
  const title = d.index_title ?? e.name;
  const hook = d.index_hook !== undefined && d.index_hook !== null ? d.index_hook
    : (e.description ? ' — ' + trunc(e.description, 160) : '');
  const sealed = e.sensitivity === 'sealed' ? ' [sealed]' : '';
  return `- ${marker(schema, e)}${d.index_prefix ?? ''}[${title}](${e.pointer})${hook}${sealed}`;
}

function trunc(s, n) { s = String(s).replace(/\s+/g, ' ').trim(); return s.length > n ? s.slice(0, n - 1) + '…' : s; }

/**
 * The interactive index of one home. profile.json declares the curated sections (notes and pinned entry ids,
 * the declarative form of the hand-kept MEMORY.md); then Owner, Shared, Roles and Recent sections; then one
 * count line per repo/child for the entries not listed. Capped at the profile budget: Recent lines go first.
 */
export function buildIndex(schema, entries, home, prof, opts = {}) {
  const budget = schema.budgets.profiles[opts.profile || 'interactive'];
  // Recent is anchored to the newest `updated` in the data, not the wall clock: the generated index is a pure
  // function of the files, so `am index --check` can never drift while nothing was written.
  const newest = entries.reduce((m, e) => (e.data.updated && String(e.data.updated) > m ? String(e.data.updated) : m), '1970-01-01T00:00:00Z');
  const now = opts.now ? new Date(opts.now) : new Date(newest);
  const byId = new Map(entries.map((e) => [e.id, e]));
  const listed = new Set();
  const head = [];
  const title = (prof && prof.title) || '# Claude Auto Memory';
  head.push(title, '');
  head.push(`<!-- GENERATED by am index (0_claude-sot/agents-memory, #2098) from ${schema.store.root} and ${home}/${schema.store.home_profile_file}. Do not edit: write with \`am add\` / am-api, then \`am index\`. -->`);
  const sec = [];
  const inView = (e) => budget.scopes.includes(e.scope) && (e.scope !== 'S2' || !opts.role || e.role === opts.role);
  for (const s of (prof && prof.sections) || []) {
    const lines = [];
    for (const it of s.lines || []) {
      if (typeof it.note === 'string') { lines.push(it.note); continue; }
      const e = byId.get(it.entry);
      if (!e) { lines.push(`- [missing entry ${it.entry}]`); continue; }
      if (!indexed(schema, e) || !inView(e)) continue;
      listed.add(e.id); lines.push(indexLine(schema, e));
    }
    sec.push({ title: s.title, lines, fixed: true });
  }
  const auto = (t, pred) => {
    const ls = entries.filter((e) => !listed.has(e.id) && indexed(schema, e) && inView(e) && pred(e))
      .sort((a, b) => a.id.localeCompare(b.id));
    ls.forEach((e) => listed.add(e.id));
    if (ls.length) sec.push({ title: t, lines: ls.map((e) => indexLine(schema, e)), fixed: true });
  };
  auto('## Owner (S0)', (e) => e.scope === 'S0');
  auto('## Shared (S4)', (e) => e.scope === 'S4');
  auto('## Roles (S2)', (e) => e.scope === 'S2');
  const days = budget.recent_days || 0;
  const recent = entries.filter((e) => !listed.has(e.id) && indexed(schema, e) && inView(e) && days
    && e.data.updated && (now - new Date(e.data.updated)) / 864e5 <= days)
    .sort((a, b) => String(b.data.updated).localeCompare(String(a.data.updated)) || a.id.localeCompare(b.id))
    .slice(0, budget.recent_max || 0);
  const recentSec = { title: `## Recent (updated in the last ${days} days)`, lines: [], fixed: false };
  if (recent.length) sec.push(recentSec);
  // browse lines: one per repo/child with entries not listed above
  const rest = new Map();
  for (const e of entries) {
    if (listed.has(e.id) || recent.includes(e) || !indexed(schema, e) || !inView(e)) continue;
    const k = `${e.repoDir}/${e.child}`; rest.set(k, (rest.get(k) || 0) + 1);
  }
  const browse = { title: '## Browse (not listed above; `am recall <words>` or ls the folder)', lines: [...rest.entries()].sort().map(([k, n]) => `- \`../${schema.store.entries_view}/${k}/\` ${n}`), fixed: true };
  if (browse.lines.length) sec.push(browse);
  const render = () => {
    const out = head.slice();
    for (const s of sec) { if (!s.lines.length) continue; out.push('', s.title, ...s.lines); }
    return out.join('\n') + '\n';
  };
  // budget: add recent lines one by one while under the cap
  for (const e of recent) {
    recentSec.lines.push(indexLine(schema, e)); listed.add(e.id);
    if (tokens(schema, render()) > budget.index_tokens) { recentSec.lines.pop(); listed.delete(e.id); break; }
  }
  // entries that did not fit in Recent go back into the browse counts
  const notFit = recent.filter((e) => !listed.has(e.id));
  for (const e of notFit) {
    const k = `${e.repoDir}/${e.child}`; rest.set(k, (rest.get(k) || 0) + 1);
  }
  browse.lines = [...rest.entries()].sort().map(([k, n]) => `- \`../${schema.store.entries_view}/${k}/\` ${n}`);
  if (browse.lines.length && !sec.includes(browse)) sec.push(browse);
  return render();
}

/** A compact view (lean, ops, container) under its own cap: owner and shared lines first, then roles. */
export function buildView(schema, entries, profile, opts = {}) {
  const b = schema.budgets.profiles[profile];
  if (b.view === 'index') return null;
  if (profile === 'container') return buildIndex(schema, entries, 'container', null, { ...opts, profile });
  const out = [`# Memory view: ${profile} (cap ${b.index_tokens} tokens, up to ${b.entry_reads} entry reads)`,
    `<!-- GENERATED by am index from memory.schema.json budgets.profiles.${profile}. Do not edit. -->`,
    `Pointers are relative to ${schema.store.root}/<home>/memory/. Ask \`am recall <words>\` for anything else.`];
  const pool = entries.filter((e) => indexed(schema, e) && b.scopes.includes(e.scope))
    .sort((a, b2) => (a.scope === b2.scope ? 0 : a.scope === 'S0' ? -1 : 1) || (b2.owner_confirmed - a.owner_confirmed) || a.id.localeCompare(b2.id));
  for (const e of pool) {
    const l = `- [${e.name}](${e.pointer})${e.description ? ' — ' + trunc(e.description, 100) : ''}`;
    if (tokens(schema, out.concat(l).join('\n') + '\n') > b.index_tokens) break;
    out.push(l);
  }
  return out.join('\n') + '\n';
}

/** _index/entries.json: the lookup every reader uses (front matter, pointer, tokens), never loaded into context. */
export function buildLookup(schema, entries) {
  return entries.map((e) => ({
    id: e.id, pointer: e.pointer, scope: e.scope, repo: e.repoDir, child: e.child, role: e.role, type: e.type,
    slug: e.slug, name: e.name, description: e.description, status: e.status, sensitivity: e.sensitivity,
    owner_confirmed: e.owner_confirmed, tags: arr(e.data.tags), key: e.data.key ?? null, claim: e.data.claim ?? null,
    created: e.data.created ?? null, updated: e.data.updated ?? null, review_after: e.data.review_after ?? null,
    expires: e.data.expires ?? null, author: e.data.author ?? null, session: e.data.session ?? null,
    source: e.data.source ?? null, ticket: e.data.ticket ?? null, supersedes: arr(e.data.supersedes),
    superseded_by: e.data.superseded_by ?? null, tokens: tokens(schema, e.text), body_sha256: sha256(e.body),
  }));
}
const arr = (v) => (Array.isArray(v) ? v : v == null || v === '' ? [] : [v]);

/** Regenerate every home index, every view and _index/entries.json. Returns {changed:[paths], sizes}. */
export function writeIndexes(schema, repo, opts = {}) {
  const root = storeRoot(schema, repo);
  const entries = scan(schema, repo);
  const changed = []; const sizes = {};
  const put = (rel, content) => {
    const f = path.join(root, rel);
    const old = fs.existsSync(f) ? fs.readFileSync(f, 'utf8') : null;
    if (old !== content) { if (!opts.check) { fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, content); } changed.push(rel); }
  };
  for (const h of schema.store.homes) {
    const prof = readHomeProfile(schema, repo, h);
    const txt = buildIndex(schema, entries, h, prof, opts);
    sizes[`${h}:interactive`] = tokens(schema, txt);
    put(path.join(h, schema.store.index), txt);
  }
  for (const [p, b] of Object.entries(schema.budgets.profiles)) {
    if (!b.view || b.view === 'index') continue;
    const txt = buildView(schema, entries, p, opts);
    sizes[p] = tokens(schema, txt);
    put(path.join(schema.store.index_dir, b.view), txt);
  }
  put(path.join(schema.store.index_dir, 'entries.json'), JSON.stringify(buildLookup(schema, entries), null, 1) + '\n');
  return { changed, sizes, entries };
}

// ── recall ───────────────────────────────────────────────────────────────────
const words = (s) => String(s || '').toLowerCase().normalize('NFKD').replace(/[^\p{L}\p{N}#]+/gu, ' ').split(' ').filter((w) => w.length > 1);

/** Lexical recall over the lookup: pointers and hooks, never bodies. */
export function recall(schema, lookup, q, opts = {}) {
  const qs = [...new Set(words(q))];
  if (!qs.length) return [];
  const statuses = new Set(opts.statuses || ['active', 'stale']);
  const res = [];
  for (const e of lookup) {
    if (!statuses.has(e.status)) continue;
    if (opts.scope && e.scope !== opts.scope) continue;
    if (opts.repo && e.repo !== opts.repo) continue;
    const hay = { name: words(e.name), desc: words(e.description), tags: words(arr(e.tags).join(' ')), path: words(`${e.repo} ${e.child} ${e.slug}`) };
    let score = 0;
    for (const w of qs) {
      if (hay.name.includes(w)) score += 3;
      if (hay.tags.includes(w)) score += 3;
      if (hay.desc.includes(w)) score += 2;
      if (hay.path.includes(w)) score += 2;
      if (!hay.desc.includes(w) && hay.desc.some((x) => x.startsWith(w) && w.length >= 4)) score += 1;
    }
    if (score > 0) res.push({ id: e.id, pointer: e.pointer, name: e.name, description: e.description, status: e.status, score });
  }
  res.sort((a, b) => b.score - a.score || a.id.localeCompare(b.id));
  return res.slice(0, opts.limit || 10);
}

// ── semantic recall (our own embeddings service, opt-in) ─────────────────────
export function semanticText(schema, e) {
  if (e.sensitivity === 'sealed') return null;
  return `${e.name}\n${e.description}\n` + String(e.body || '').split('\n').slice(0, schema.semantic.body_lines).join('\n');
}
export function cosine(a, b) {
  let d = 0, na = 0, nb = 0;
  for (let i = 0; i < a.length; i++) { d += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]; }
  return na && nb ? d / Math.sqrt(na * nb) : 0;
}
/** Rank entries by cosine similarity to the query vector. vectors: {id: {sha, v}}. */
export function semanticRank(lookup, vectors, qv, limit = 10) {
  const out = [];
  for (const e of lookup) { const x = vectors[e.id]; if (x && x.v) out.push({ id: e.id, pointer: e.pointer, name: e.name, description: e.description, status: e.status, score: cosine(qv, x.v) }); }
  out.sort((a, b) => b.score - a.score || a.id.localeCompare(b.id));
  return out.slice(0, limit);
}

// ── lint ─────────────────────────────────────────────────────────────────────
export function lintText(schema, e) {
  const errors = []; const flags = [];
  const re0 = new RegExp(schema.lint.secret_pattern, 'i');
  const al = schema.lint.secret_allow;
  const sp = { test: (t) => re0.test(al ? String(t).replace(new RegExp(al.pattern, 'g'), al.replace) : String(t)) };
  const sealed = e.sensitivity === 'sealed';
  const fmText = `${e.name}\n${e.description}`;
  if (sp.test(fmText)) errors.push('secret pattern in name or description (front matter is never encrypted)');
  if (!sealed && sp.test(e.body)) errors.push('secret pattern in the body: move it to the sealed tier (am seal) or drop it');
  if (sealed) {
    const s = schema.sensitivity.sealed;
    const b = e.body.trim();
    if (!(b.startsWith(s.begin) && b.endsWith(s.end))) errors.push('sealed entry body is not an armored age block');
  }
  for (const q of schema.lint.quote_patterns) if (!sealed && new RegExp(q, 'iu').test(e.body + '\n' + fmText)) { flags.push('possible verbatim owner quote (paraphrase in neutral third person)'); break; }
  if (e.hasFm) for (const k of schema.frontmatter.required) if (e.data[k] === undefined || e.data[k] === null || e.data[k] === '') { if (!(k === 'type' && e.type)) errors.push(`front matter lacks ${k}`); }
  if (!e.hasFm) errors.push('no front matter (run am migrate)');
  if (!schema.types[e.type]) errors.push(`unknown type ${e.type}`);
  if (!schema.statuses[e.status]) errors.push(`unknown status ${e.status}`);
  if (!schema.sensitivity.tiers.includes(e.sensitivity)) errors.push(`unknown sensitivity ${e.sensitivity}`);
  if (String(e.description).length > schema.lint.max_description_chars) flags.push(`description over ${schema.lint.max_description_chars} chars`);
  const pref = e.file.match(/^([a-z]+)_/);
  if (pref && schema.types[pref[1]] && pref[1] !== e.type) flags.push(`file prefix ${pref[1]} differs from type ${e.type}`);
  return { errors, flags };
}

// ── ledger ───────────────────────────────────────────────────────────────────
export function ledgerFile(schema, repo, ts) {
  return path.join(storeRoot(schema, repo), schema.store.ledger_dir, ts.slice(0, 7) + '.jsonl');
}
export function ledgerAppend(schema, repo, line) {
  const f = ledgerFile(schema, repo, line.ts);
  fs.mkdirSync(path.dirname(f), { recursive: true });
  fs.appendFileSync(f, JSON.stringify(line) + '\n');
  return path.relative(storeRoot(schema, repo), f);
}
export function readLedger(schema, repo) {
  const d = path.join(storeRoot(schema, repo), schema.store.ledger_dir);
  if (!fs.existsSync(d)) return [];
  const out = [];
  for (const f of fs.readdirSync(d).filter((x) => x.endsWith('.jsonl')).sort()) {
    for (const l of fs.readFileSync(path.join(d, f), 'utf8').split('\n')) if (l.trim()) { try { out.push(JSON.parse(l)); } catch { out.push({ op: 'unreadable', raw: l }); } }
  }
  return out;
}
/** Append-only proof: every line of each ledger file at `oldRev` is still the prefix of the file now. */
export function ledgerAppendOnly(schema, repo, oldRev) {
  const rel = path.join(schema.store.root, schema.store.ledger_dir);
  let files = [];
  try { files = execFileSync('git', ['-C', repo, 'ls-tree', '--name-only', `${oldRev}:${rel}`], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).split('\n').filter(Boolean); } catch { return []; }
  const bad = [];
  for (const f of files) {
    const before = execFileSync('git', ['-C', repo, 'show', `${oldRev}:${rel}/${f}`], { encoding: 'utf8' });
    const nowF = path.join(repo, rel, f);
    const now = fs.existsSync(nowF) ? fs.readFileSync(nowF, 'utf8') : '';
    if (!now.startsWith(before)) bad.push(f);
  }
  return bad;
}

// ── writes ───────────────────────────────────────────────────────────────────
const nowIso = (opts) => (opts && opts.now ? new Date(opts.now) : new Date()).toISOString().replace(/\.\d{3}Z$/, 'Z');
const addDays = (iso, n) => new Date(new Date(iso).getTime() + n * 864e5).toISOString().replace(/\.\d{3}Z$/, 'Z');
const SLUG = /^[a-z0-9][a-z0-9._-]{0,80}$/;
const SEG = /^[A-Za-z0-9_][A-Za-z0-9._-]{0,100}$/;

export function pathFor(schema, a) {
  const scope = a.scope || 'S1';
  if (!schema.scopes[scope]) throw err(400, `unknown scope ${scope}`);
  if (scope === 'S3') throw err(400, 'S3 is session scratch, never written to the store (write a___SESSIONS___/<instance>/scratch/<tag>/ or hand back MEMORY-PROPOSALS)');
  if (!schema.types[a.type]) throw err(400, `unknown type ${a.type}`);
  if (!schema.scopes[scope].types.includes(a.type)) throw err(400, `type ${a.type} is not allowed in scope ${scope} (${schema.scopes[scope].types.join(', ')})`);
  if (!SLUG.test(a.slug || '')) throw err(400, 'slug must match ' + SLUG);
  let repoDir, child;
  if (scope === 'S0') [repoDir, child] = ['_owner', '_repo'];
  else if (scope === 'S4') [repoDir, child] = ['_shared', '_repo'];
  else if (scope === 'S2') { repoDir = '_roles'; child = a.role; }
  else { repoDir = a.repo; child = a.child || '_repo'; }
  if (!SEG.test(repoDir || '') || !SEG.test(child || '') || (scope === 'S1' && repoDir.startsWith('_'))) throw err(400, 'repo / child / role names must be plain path segments (S1 repos never start with _)');
  return { repoDir, child, file: `${a.type}_${a.slug}.md` };
}

function err(status, message) { const e = new Error(message); e.status = status; return e; }

/** Declare a new repo/child (or role) in layout.json and create the view symlinks, so the layout guard stays green. */
export function ensureDeclared(schema, repo, repoDir, child) {
  const lf = path.join(repo, schema.store.layout);
  const lay = JSON.parse(fs.readFileSync(lf, 'utf8'));
  const mem = lay.memory; let changed = false;
  if (!mem.repos[repoDir]) { mem.repos[repoDir] = []; changed = true; }
  if (!mem.repos[repoDir].includes(child)) { mem.repos[repoDir].push(child); mem.repos[repoDir].sort(); changed = true; }
  if (changed) {
    mem.repos = Object.fromEntries(Object.entries(mem.repos).sort(([a], [b]) => a.localeCompare(b)));
    fs.writeFileSync(lf, JSON.stringify(lay, null, 2) + '\n');
  }
  const root = storeRoot(schema, repo);
  fs.mkdirSync(path.join(root, repoDir, child), { recursive: true });
  for (const h of schema.store.homes) {
    const l = path.join(root, h, schema.store.entries_view, repoDir);
    if (!fs.existsSync(l) && !isLink(l)) fs.symlinkSync(`../../${repoDir}`, l);
  }
  return changed;
}
const isLink = (p) => { try { return fs.lstatSync(p).isSymbolicLink(); } catch { return false; } };

function jaccard(a, b) {
  const A = new Set(words(a)), B = new Set(words(b));
  if (!A.size || !B.size) return 0;
  let i = 0; for (const x of A) if (B.has(x)) i++;
  return i / (A.size + B.size - i);
}

/**
 * Add or update one entry. a: {scope, repo, child, role, type, slug, name, description, body, author, session,
 * source, ticket, owner_confirmed, tags, key, claim, status, sensitivity, supersedes, writer}. Returns
 * {op, id, rel, files:[relative to repo]} after writing the entry, the ledger and the indexes.
 */
export function writeEntry(schema, repo, a, opts = {}) {
  const w = schema.writers[a.writer || 'main-session'];
  if (!w) throw err(400, `unknown writer ${a.writer}`);
  if (w.read_only) throw err(403, `writer ${a.writer} is read-only`);
  const scope = a.scope || 'S1';
  if (scope === 'S3') pathFor(schema, { ...a, scope });
  if (!w.scopes.includes(scope)) throw err(403, `writer ${a.writer} may not write scope ${scope}`);
  const status = w.status === 'proposed' ? 'proposed' : (a.status || 'active');
  if (!schema.statuses[status]) throw err(400, `unknown status ${status}`);
  const loc = pathFor(schema, { ...a, scope });
  const root = storeRoot(schema, repo);
  const ts = nowIso(opts);
  let rel = `${loc.repoDir}/${loc.child}/${loc.file}`;
  let fp = path.join(root, rel);
  const entries = scan(schema, repo);
  // duplicate: same directory, same type and a near-identical description turns the add into an update
  let dupOf = null;
  if (!fs.existsSync(fp) && a.description) {
    dupOf = entries.find((e) => e.repoDir === loc.repoDir && e.child === loc.child && e.type === a.type
      && !['superseded', 'archived', 'rejected'].includes(e.status) && jaccard(e.description, a.description) >= schema.lifecycle.duplicate_jaccard) || null;
    if (dupOf) { rel = dupOf.rel; fp = path.join(root, rel); }
  }
  const exists = fs.existsSync(fp);
  const old = exists ? fs.readFileSync(fp, 'utf8') : null;
  const oldE = exists ? entryFrom(schema, ...rel.split('/'), old) : null;
  if (oldE && oldE.owner_confirmed && !a.owner_confirmed && w.status !== 'active') throw err(409, `${oldE.id} is owner-confirmed; an agent proposal cannot overwrite it`);
  if (oldE && oldE.owner_confirmed && !a.owner_confirmed && a.writer !== 'main-session' && a.writer !== 'cloud-session') throw err(409, `${oldE.id} is owner-confirmed; only an owner correction may change it`);
  if (oldE && oldE.status === 'active' && status === 'proposed') throw err(409, `${oldE.id} is active; propose under a new slug and supersede it instead`);
  let body = a.body !== undefined ? String(a.body) : (oldE ? oldE.body : '');
  if (dupOf && a.body !== undefined && !oldE.body.includes(String(a.body).trim())) body = oldE.body.replace(/\s*$/, '\n\n') + String(a.body).replace(/^\s*/, '');
  if (body && !body.startsWith('\n')) body = '\n' + body;
  if (body && !body.endsWith('\n')) body += '\n';
  const typeDays = schema.types[a.type].review_after_days;
  const fields = {
    name: a.name ?? oldE?.name ?? a.slug, description: a.description ?? oldE?.description ?? '', type: a.type,
    scope, repo: scope === 'S1' ? loc.repoDir : undefined, child: scope === 'S1' ? loc.child : undefined,
    role: scope === 'S2' ? loc.child : undefined,
    created: oldE?.data.created ?? ts, updated: ts,
    review_after: typeDays ? addDays(ts, typeDays) : null,
    expires: a.expires ?? oldE?.data.expires ?? null,
    status, supersedes: a.supersedes ?? oldE?.data.supersedes ?? [],
    author: a.author || 'unknown', session: a.session ? String(a.session).slice(0, 6) : (oldE?.data.session ?? null),
    source: a.source ?? oldE?.data.source ?? null, ticket: a.ticket ?? oldE?.data.ticket ?? null,
    owner_confirmed: a.owner_confirmed === true || (oldE?.owner_confirmed && a.owner_confirmed !== false) || false,
    tags: a.tags ?? oldE?.data.tags ?? [], sensitivity: a.sensitivity ?? oldE?.sensitivity ?? 'normal',
    key: a.key ?? oldE?.data.key ?? undefined, claim: a.claim ?? oldE?.data.claim ?? undefined,
  };
  const base = old !== null ? old : '---\n---\n';
  let text = setFields(base, fields);
  text = text.slice(0, text.indexOf('\n---\n') + 5) + body.replace(/^\n/, '\n');
  if (fields.sensitivity === 'sealed' && a.body !== undefined && !isArmored(schema, body)) text = sealText(schema, text);
  const cand = entryFrom(schema, ...rel.split('/'), text);
  const l = lintText(schema, cand);
  if (l.errors.length) throw err(422, 'lint: ' + l.errors.join('; '));
  if (!opts.dryRun) {
    ensureDeclared(schema, repo, dupOf?.repoDir ?? loc.repoDir, dupOf?.child ?? loc.child);
    fs.writeFileSync(fp, text);
  }
  const op = !exists ? 'add' : dupOf ? 'merge' : 'update';
  const led = { ts, op, id: cand.id, scope, type: a.type, status, author: fields.author, session: fields.session, ticket: fields.ticket, source: fields.source,
    hash_before: old !== null ? sha256(old) : null, hash_after: sha256(text), flags: l.flags };
  const files = opts.dryRun ? [] : finish(schema, repo, led, opts);
  return { op, id: cand.id, rel, status, flags: l.flags, files: [path.join(schema.store.root, rel), ...files] };
}

function finish(schema, repo, led, opts) {
  const lf = ledgerAppend(schema, repo, led);
  const r = writeIndexes(schema, repo, opts);
  return [path.join(schema.store.root, lf), schema.store.layout, ...r.changed.map((c) => path.join(schema.store.root, c))];
}

/** Change the status of one entry (promote, reject, dispute, archive) with a ledger line. */
export function setStatus(schema, repo, id, status, a = {}, opts = {}) {
  const root = storeRoot(schema, repo);
  const fp = path.join(root, id + '.md');
  if (!fs.existsSync(fp)) throw err(404, `no entry ${id}`);
  if (!schema.statuses[status]) throw err(400, `unknown status ${status}`);
  const old = fs.readFileSync(fp, 'utf8');
  const oe = entryFrom(schema, ...(id + '.md').split('/'), old);
  if (a.from && !a.from.includes(oe.status)) throw err(409, `${id} is ${oe.status}, expected ${a.from.join(' or ')}`);
  const ts = nowIso(opts);
  const f = { status, updated: ts, ...(a.fields || {}) };
  if (status === 'active' && oe.status !== 'active') { const d = schema.types[oe.type].review_after_days; f.review_after = d ? addDays(ts, d) : null; }
  const text = setFields(old, f);
  if (!opts.dryRun) fs.writeFileSync(fp, text);
  const led = { ts, op: a.op || status, id, status, from: oe.status, author: a.author || 'unknown', session: a.session ? String(a.session).slice(0, 6) : null,
    reason: a.reason ?? null, ticket: a.ticket ?? null, hash_before: sha256(old), hash_after: sha256(text) };
  const files = opts.dryRun || opts.noFinish ? [] : finish(schema, repo, led, opts);
  if (opts.noFinish && !opts.dryRun) ledgerAppend(schema, repo, led);
  return { id, from: oe.status, status, files: [path.join(schema.store.root, id + '.md'), ...files] };
}

export function supersede(schema, repo, oldId, newId, a = {}, opts = {}) {
  const root = storeRoot(schema, repo);
  for (const i of [oldId, newId]) if (!fs.existsSync(path.join(root, i + '.md'))) throw err(404, `no entry ${i}`);
  const oe = entryFrom(schema, ...(oldId + '.md').split('/'), fs.readFileSync(path.join(root, oldId + '.md'), 'utf8'));
  const ne = entryFrom(schema, ...(newId + '.md').split('/'), fs.readFileSync(path.join(root, newId + '.md'), 'utf8'));
  if (oe.owner_confirmed && !ne.owner_confirmed) throw err(409, `${oldId} is owner-confirmed; only an owner-confirmed entry supersedes it`);
  const nf = path.join(root, newId + '.md');
  const sup = arr(ne.data.supersedes); if (!sup.includes(oldId)) sup.push(oldId);
  fs.writeFileSync(nf, setFields(fs.readFileSync(nf, 'utf8'), { supersedes: sup }));
  return setStatus(schema, repo, oldId, 'superseded', { ...a, op: 'supersede', fields: { superseded_by: newId } }, opts);
}

/** Rollback = a superseding write that restores the body of `rev` (git keeps both). */
export function rollback(schema, repo, id, rev, a = {}, opts = {}) {
  const rel = path.join(schema.store.root, id + '.md');
  let prev;
  try { prev = execFileSync('git', ['-C', repo, 'show', `${rev}:${rel}`], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }); } catch { throw err(404, `${id} does not exist at ${rev}`); }
  const fp = path.join(repo, rel);
  const cur = fs.readFileSync(fp, 'utf8');
  const ts = nowIso(opts);
  const text = setFields(cur, { updated: ts }).replace(/\n---\n[\s\S]*$/, '\n---\n' + bodyOf(prev));
  fs.writeFileSync(fp, text);
  const led = { ts, op: 'rollback', id, rev, author: a.author || 'unknown', session: a.session ? String(a.session).slice(0, 6) : null, reason: a.reason ?? null, hash_before: sha256(cur), hash_after: sha256(text) };
  return { id, files: [rel, ...finish(schema, repo, led, opts)] };
}

// ── sealed tier (age) ────────────────────────────────────────────────────────
const isArmored = (schema, body) => { const s = schema.sensitivity.sealed; const b = String(body).trim(); return b.startsWith(s.begin) && b.endsWith(s.end); };
export function sealText(schema, text) {
  const p = parseEntry(text);
  if (isArmored(schema, p.body)) return text;
  const args = ['--encrypt', '--armor'];
  for (const r of schema.sensitivity.sealed.recipients) args.push('-r', r);
  const r = spawnSync(process.env.AM_AGE || 'age', args, { input: p.body, encoding: 'utf8' });
  if (r.status !== 0) throw err(500, 'age encryption failed (is `age` installed?)');
  return text.slice(0, text.indexOf('\n---\n') + 5) + '\n' + r.stdout;
}
export function unsealBody(schema, text, identity) {
  const r = spawnSync(process.env.AM_AGE || 'age', ['--decrypt', '-i', identity], { input: parseEntry(text).body.trim() + '\n', encoding: 'utf8' });
  if (r.status !== 0) throw err(500, 'age decryption failed (wrong identity?)');
  return r.stdout;
}

// ── lifecycle sweep ──────────────────────────────────────────────────────────
/** Expiry -> stale -> archived; contradictions -> disputed (or superseded by an owner-confirmed one); duplicates reported. */
export function sweep(schema, repo, opts = {}) {
  const now = opts.now ? new Date(opts.now) : new Date();
  const entries = scan(schema, repo);
  const actions = [];
  for (const e of entries) {
    if (e.data.expires && new Date(e.data.expires) <= now && !['archived', 'superseded', 'rejected'].includes(e.status)) { actions.push({ id: e.id, to: 'archived', reason: `expires ${e.data.expires} passed` }); continue; }
    if (e.status === 'active' && e.data.review_after && new Date(e.data.review_after) <= now) actions.push({ id: e.id, to: 'stale', reason: `review_after ${e.data.review_after} passed` });
    else if (e.status === 'stale' && e.data.review_after && (now - new Date(e.data.review_after)) / 864e5 >= schema.expiry.archive_after_stale_days) actions.push({ id: e.id, to: 'archived', reason: `stale for ${schema.expiry.archive_after_stale_days} days without a refresh` });
  }
  const byKey = new Map();
  for (const e of entries) if (e.data.key && e.status === 'active' && e.data.claim !== undefined && e.data.claim !== null) {
    const k = `${e.scope}|${e.data.key}`; byKey.set(k, [...(byKey.get(k) || []), e]);
  }
  for (const group of byKey.values()) {
    const claims = new Set(group.map((e) => String(e.data.claim)));
    if (claims.size < 2) continue;
    const owner = group.filter((e) => e.owner_confirmed).sort((a, b) => String(b.data.updated).localeCompare(String(a.data.updated)));
    if (owner.length) {
      const win = owner[0];
      for (const e of group) if (e.id !== win.id && String(e.data.claim) !== String(win.data.claim)) actions.push({ id: e.id, to: 'superseded', by: win.id, reason: `contradicts owner-confirmed ${win.id}` });
    } else for (const e of group) actions.push({ id: e.id, to: 'disputed', reason: `contradiction on key ${e.data.key}: ${[...claims].join(' vs ')}` });
  }
  const dups = [];
  const act = entries.filter((e) => e.status === 'active');
  for (let i = 0; i < act.length; i++) for (let j = i + 1; j < act.length; j++) {
    const a = act[i], b = act[j];
    if (a.repoDir === b.repoDir && a.child === b.child && a.type === b.type && jaccard(a.description, b.description) >= schema.lifecycle.duplicate_jaccard) dups.push([a.id, b.id]);
  }
  const seen = new Set(); const applied = [];
  if (opts.write) {
    for (const x of actions) {
      if (seen.has(x.id)) continue; seen.add(x.id);
      const extra = x.by ? { superseded_by: x.by } : {};
      applied.push(setStatus(schema, repo, x.id, x.to, { author: 'lifecycle/am-sweep', reason: x.reason, op: 'sweep-' + x.to, fields: extra }, { ...opts, noFinish: true }));
    }
    const r = writeIndexes(schema, repo, opts);
    return { actions, duplicates: dups, applied: applied.length, files: [...new Set([...applied.flatMap((a) => a.files), ...r.changed.map((c) => path.join(schema.store.root, c)), path.join(schema.store.root, schema.store.ledger_dir)])] };
  }
  return { actions, duplicates: dups, applied: 0, files: [] };
}

// ── health (the audit page's Health tab) ────────────────────────────────────
export function health(schema, repo) {
  const root = storeRoot(schema, repo);
  const entries = scan(schema, repo);
  const ids = new Set(entries.map((e) => e.rel));
  const sizes = {}; const orphans = [];
  for (const h of schema.store.homes) {
    const f = path.join(root, h, schema.store.index);
    const t = fs.existsSync(f) ? fs.readFileSync(f, 'utf8') : '';
    sizes[h] = { tokens: tokens(schema, t), cap: schema.budgets.profiles.interactive.index_tokens };
    for (const m of t.matchAll(/\]\((\.\.\/[^)\s]+)\)/g)) {
      const rel = m[1].replace(`../${schema.store.entries_view}/`, '');
      if (!ids.has(rel)) orphans.push(`${h}: ${m[1]}`);
    }
  }
  for (const [p, b] of Object.entries(schema.budgets.profiles)) {
    if (!b.view || b.view === 'index') continue;
    const f = path.join(root, schema.store.index_dir, b.view);
    sizes[p] = { tokens: fs.existsSync(f) ? tokens(schema, fs.readFileSync(f, 'utf8')) : 0, cap: b.index_tokens };
  }
  const lint = entries.map((e) => ({ id: e.id, ...lintText(schema, e) })).filter((x) => x.errors.length || x.flags.length);
  const lookupF = path.join(root, schema.store.index_dir, 'entries.json');
  let missing = [];
  try { const lk = new Set(JSON.parse(fs.readFileSync(lookupF, 'utf8')).map((x) => x.id)); missing = entries.filter((e) => !lk.has(e.id)).map((e) => e.id); } catch { missing = ['_index/entries.json unreadable']; }
  const emptyDesc = entries.filter((e) => !String(e.description).trim()).map((e) => e.id);
  const counts = {};
  for (const e of entries) counts[e.status] = (counts[e.status] || 0) + 1;
  let last = null;
  try { last = execFileSync('git', ['-C', repo, 'log', '-1', '--format=%H %cI', '--', schema.store.root], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim(); } catch { /* not a git checkout */ }
  const dups = sweep(schema, repo, {}).duplicates;
  return { entries: entries.length, counts, sizes, orphans, missing_from_lookup: missing, empty_descriptions: emptyDesc, duplicates: dups, lint, last_commit: last };
}

// ── migration and parity ─────────────────────────────────────────────────────
/** Parse an old hand-kept MEMORY.md into sections of notes and pointer lines. */
export function parseOldIndex(text) {
  const lines = text.split('\n');
  const out = { title: null, sections: [] };
  let cur = null;
  const LINK = /^- (.*?)\[([^\]]*)\]\((\.\.\/[^)\s]+)\)(.*)$/;
  for (const l of lines) {
    if (/^# /.test(l) && !out.title) { out.title = l; continue; }
    if (/^## /.test(l)) { cur = { title: l, lines: [] }; out.sections.push(cur); continue; }
    if (!l.trim() || /^<!--/.test(l)) continue;
    if (!cur) { cur = { title: '', lines: [] }; out.sections.push(cur); }
    const m = l.match(LINK);
    if (m) cur.lines.push({ pointer: m[3], title: m[2], prefix: m[1], hook: m[4], raw: l });
    else cur.lines.push({ note: l });
  }
  return out;
}

export function snapshot(schema, repo) {
  const root = storeRoot(schema, repo);
  const entries = scan(schema, repo);
  const homes = {};
  for (const h of schema.store.homes) {
    const f = path.join(root, h, schema.store.index);
    homes[h] = fs.existsSync(f) ? parseOldIndex(fs.readFileSync(f, 'utf8')).sections.flatMap((s) => s.lines.filter((x) => x.pointer).map((x) => ({ pointer: x.pointer, title: x.title }))) : [];
  }
  const orf = path.join(root, schema.store.owner_rules);
  return {
    taken: new Date().toISOString(),
    entries: entries.map((e) => ({ rel: e.rel, body_sha256: sha256(e.body), frontmatter: e.hasFm ? Object.fromEntries(Object.entries(parseEntry(e.text).top).map(([k, v]) => [k, v])) : {}, nested: e.data })),
    index_lines: homes,
    owner_rules: fs.existsSync(orf) ? fs.readFileSync(orf, 'utf8').split('\n') : [],
    index_tokens: Object.fromEntries(schema.store.homes.map((h) => { const f = path.join(root, h, schema.store.index); return [h, fs.existsSync(f) ? tokens(schema, fs.readFileSync(f, 'utf8')) : 0]; })),
  };
}

/** The parity test (design section 15 step 6, a-h). Returns failures; empty = green. */
export function parity(schema, repo, before) {
  const fails = [];
  const now = snapshot(schema, repo);
  const byRel = new Map(now.entries.map((e) => [e.rel, e]));
  // A change after the snapshot is allowed only when the ledger attributes it (an am write on that entry).
  const led = new Set(readLedger(schema, repo).filter((l) => l.ts > before.taken && l.op !== 'migrate' && l.id).map((l) => l.id + '.md'));
  for (const o of before.entries) {
    const n = byRel.get(o.rel);
    if (!n) { fails.push(`a: entry ${o.rel} is gone`); continue; }
    if (led.has(o.rel)) continue;
    if (n.body_sha256 !== o.body_sha256) fails.push(`b: body of ${o.rel} changed`);
    for (const [k, v] of Object.entries(o.frontmatter)) if (JSON.stringify(n.frontmatter[k]) !== JSON.stringify(v)) fails.push(`c: ${o.rel} front matter ${k} changed or lost`);
    for (const [k, v] of Object.entries(o.nested || {})) if (JSON.stringify(n.nested[k]) !== JSON.stringify(v) && !(k === 'type' && n.nested.type === v)) fails.push(`c: ${o.rel} field ${k} changed or lost`);
  }
  for (const [h, lines] of Object.entries(before.index_lines)) {
    const f = path.join(storeRoot(schema, repo), h, schema.store.index);
    const t = fs.existsSync(f) ? fs.readFileSync(f, 'utf8') : '';
    for (const l of lines) if (!led.has(l.pointer.replace(`../${schema.store.entries_view}/`, '')) && !t.includes(`[${l.title}](${l.pointer})`)) fails.push(`d: ${h} index line [${l.title.slice(0, 50)}](${l.pointer}) has no counterpart`);
  }
  const or = now.owner_rules.join('\n');
  if (!or.startsWith(before.owner_rules.join('\n').replace(/\n+$/, ''))) fails.push('e: OWNER-RULES.md changed (only appending is allowed)');
  if (now.entries.length < before.entries.length) fails.push(`f: entry count fell ${before.entries.length} -> ${now.entries.length}`);
  for (const [h, t] of Object.entries(now.index_tokens)) if (t > schema.budgets.profiles.interactive.index_tokens) fails.push(`g: ${h} index ${t} tokens over the cap ${schema.budgets.profiles.interactive.index_tokens}`);
  return fails;
}

/** Additive front-matter migration and the home profile from the old hand-kept index. */
export function migrate(schema, repo, opts = {}) {
  const root = storeRoot(schema, repo);
  const ts = nowIso(opts);
  const dates = gitDates(repo, schema.store.root);
  const entries = scan(schema, repo);
  const byPointer = new Map(entries.map((e) => [e.pointer, e]));
  const changed = [];
  const fromIndex = new Map();
  for (const h of schema.store.homes) {
    const pf = path.join(root, h, schema.store.home_profile_file);
    const idxF = path.join(root, h, schema.store.index);
    if (fs.existsSync(pf) || !fs.existsSync(idxF)) continue;
    const old = parseOldIndex(fs.readFileSync(idxF, 'utf8'));
    const prof = { _doc: `Consumer profile of home ${h} (#2098): the curated sections of the generated index, in order. A line is a note (kept verbatim) or a pinned entry id. Generated first from the hand-kept MEMORY.md by am migrate; edit here, then am index.`, profile: 'interactive', title: old.title || '# Claude Auto Memory', sections: [] };
    for (const s of old.sections) {
      const ps = { title: s.title, lines: [] };
      for (const l of s.lines) {
        if (l.note !== undefined) { ps.lines.push({ note: l.note }); continue; }
        const e = byPointer.get(l.pointer);
        if (!e) { ps.lines.push({ note: l.raw }); continue; }
        ps.lines.push({ entry: e.id });
        fromIndex.set(e.id, l);
      }
      prof.sections.push(ps);
    }
    if (!opts.dryRun) fs.writeFileSync(pf, JSON.stringify(prof, null, 2) + '\n');
    changed.push(path.join(schema.store.root, h, schema.store.home_profile_file));
  }
  for (const e of entries) {
    const d = e.data; const f = {};
    const il = fromIndex.get(e.id);
    if (!e.hasFm || d.name === undefined || d.name === null) f.name = e.slug;
    if (!e.hasFm || d.description === undefined || d.description === null || d.description === '') f.description = il ? il.title : firstLine(e.body);
    if (parseEntry(e.text).top.type === undefined) f.type = e.type;
    if (d.scope === undefined) f.scope = e.scope;
    if (e.scope === 'S1') { if (d.repo === undefined) f.repo = e.repoDir; if (d.child === undefined) f.child = e.child; }
    if (e.scope === 'S2' && d.role === undefined) f.role = e.child;
    const g = dates.get(e.rel) || {};
    if (d.created === undefined) f.created = g.first || ts;
    if (d.updated === undefined) f.updated = g.last || ts;
    const days = schema.types[e.type]?.review_after_days;
    if (d.review_after === undefined) f.review_after = days ? addDays(ts, days) : null;
    if (d.expires === undefined) f.expires = null;
    if (d.status === undefined) f.status = 'active';
    if (d.supersedes === undefined) f.supersedes = [];
    if (d.author === undefined) f.author = 'legacy/claude-code';
    if (d.session === undefined) f.session = d.originSessionId ? String(d.originSessionId).slice(0, 6) : null;
    if (d.source === undefined) f.source = 'pre-2098-store';
    if (d.owner_confirmed === undefined) f.owner_confirmed = e.type === 'feedback' || e.type === 'user';
    if (d.tags === undefined) f.tags = [];
    if (d.sensitivity === undefined) f.sensitivity = 'normal';
    if (il) {
      if (d.index_title === undefined && il.title !== (f.name ?? e.name)) f.index_title = il.title;
      if (d.index_prefix === undefined && il.prefix) f.index_prefix = il.prefix;
      if (d.index_hook === undefined) f.index_hook = il.hook;
    }
    if (!Object.keys(f).length) continue;
    const text = e.hasFm ? setFields(e.text, f) : setFields('---\n---\n', f).replace(/\n---\n$/, '\n---\n') + e.body;
    if (bodyOf(text) !== e.body) throw new Error(`migration would change the body of ${e.rel}`);
    if (!opts.dryRun) fs.writeFileSync(path.join(root, e.rel), text);
    changed.push(path.join(schema.store.root, e.rel));
  }
  if (!opts.dryRun) ledgerAppend(schema, repo, { ts, op: 'migrate', id: '*', author: opts.author || 'migration/am', session: opts.session ?? null, ticket: '#2098', entries: changed.length });
  return changed;
}
function firstLine(body) {
  const l = String(body).split('\n').map((x) => x.replace(/^#+\s*/, '').trim()).find((x) => x);
  return trunc(l || 'entry', 200);
}
function gitDates(repo, rel) {
  const m = new Map();
  let out = '';
  try { out = execFileSync('git', ['-C', repo, 'log', '--format=C %cI', '--name-only', '--', rel], { encoding: 'utf8', maxBuffer: 64 << 20, stdio: ['ignore', 'pipe', 'ignore'] }); } catch { return m; }
  let d = null;
  for (const l of out.split('\n')) {
    if (l.startsWith('C ')) { d = new Date(l.slice(2)).toISOString().replace(/\.\d{3}Z$/, 'Z'); continue; }
    if (!l.trim() || !d) continue;
    const r = l.startsWith(rel + '/') ? l.slice(rel.length + 1) : null;
    if (!r) continue;
    const x = m.get(r) || {};
    if (!x.last) x.last = d;
    x.first = d;
    m.set(r, x);
  }
  return m;
}

// ── plugin fragment and container briefing, rendered from the schema ───────
export function fragment(schema) {
  const s = schema.store, pr = schema.budgets.profiles;
  const types = Object.entries(schema.types).map(([t, v]) => `| ${t} | ${v.doc} | ${v.review_after_days ? v.review_after_days + ' days, then stale; archived ' + schema.expiry.archive_after_stale_days + ' days later' : 'none'} |`).join('\n');
  const scopes = Object.entries(schema.scopes).map(([k, v]) => `| ${k} ${v.label} | \`${v.dir}\` | ${v.types.join(', ')} | ${v.indexed ? 'yes' : 'never'} |`).join('\n');
  const writers = Object.entries(schema.writers).filter(([k]) => !k.startsWith('_')).map(([k, v]) => `| ${k} | ${v.scopes.join(', ') || 'none'} | ${v.status ?? 'none (read only)'} | ${v.via.join(', ') || 'none'} |`).join('\n');
  return `<!-- GENERATED by \`am fragment\` from 0_claude-sot/agents-memory/memory.schema.json (#2098). Do not edit; edit the schema. -->
# Memory System: the Agents Memory framework

One memory for every agent. Data: \`${s.repo}\` \`${s.root}/\`. Rules and tooling: \`0_claude-sot/agents-memory/\` (\`am\` CLI, \`memory.schema.json\`), mirrored to \`.claude/agents-memory/\` in every repo. Writes from containers, cloud sessions and every remote client go through ONE writer, am-api (${schema.api.mesh_url}, fallback ${schema.api.public_url}).

## Layout (one folder per repo; measured, do not "improve")

\`\`\`
${s.root}/
  <home>/memory/MEMORY.md                  GENERATED index, the ONLY file in memory/ (auto-loaded)
  <home>/memory-entries/<repo> -> ../../<repo>  the view devices symlink at
  <home>/${s.home_profile_file}                     curated sections and pinned entries of that home's index
  <repo>/<child>/<type>_<slug>.md          S1 entries; '_repo' = the whole repo
  _owner/_repo/  _shared/_repo/  _roles/<role>/   S0, S4, S2 entries
  ${s.ledger_dir}/YYYY-MM.jsonl                    append-only ledger
  ${s.index_dir}/entries.json, ${s.index_dir}/views/<profile>.md   GENERATED lookup and compact views
\`\`\`

\`MEMORY.md\` is an **index** for deciding what to read, NOT a preload bundle. Entry files are never auto-loaded: reading one is a per-task decision, via the Read tool.

Measured 2026-07-30: Claude Code auto-loads \`MEMORY.md\` **plus any \`.md\` under subdirectories of the memory dir**; loose \`.md\` files beside \`MEMORY.md\` are not auto-loaded, but subdirectories ARE walked. A reorg into \`memory/{feedback,project,reference,user}/\` turned 129 entry files into auto-loaded imports: session preload jumped **~4.5k to ~87k tokens** (350,661 chars). An earlier version of this fragment recommended a \`memory/entries/\` subfolder; that advice was **backwards** and caused the blowup. A later version taught one folder per type under \`memory-entries/\` (by type), which #546 replaced with the by-repo layout above.

So \`memory/\` holds **only** \`MEMORY.md\`: no loose file, no subdirectory, ever; entries never move into it; \`<type>\` is a file-name PREFIX plus a front-matter field, never a directory (a real by-type directory under the view fails the layout guard M6). \`MEMORY.md\` is paid for on every single session, which is why it is generated and capped.

## Scopes

| Scope | Store | Types | Indexed |
|---|---|---|---|
${scopes}

## Types and expiry

| Type | Holds | Review / expiry |
|---|---|---|
${types}

## Writing (never by hand)

- Write with \`am add --scope S1 --repo <repo> --child <child> --type <type> --slug <slug> --description "<one-line hook>" --body-file <f> --author <runtime>/<role> --session <tag> --ticket '#N'\` (local), or \`POST /entry\` on am-api (containers, cloud sessions). The tool sets the front matter, appends the ledger and regenerates the index in the same commit. Hand-editing MEMORY.md is banned: it is generated (\`am index\`).
- Who writes what:

| Writer | Scopes | Status written | Via |
|---|---|---|---|
${writers}

- A subagent never writes S0, S1, S2 or S4: it ends its report with a fenced \`${schema.hooks.proposals_fence}\` block (scope, repo/child, type, slug, hook line, body, source); the orchestrator dedupes, lints and writes them with \`am add\`.
- Never in an entry: a secret value, a token, a verbatim owner quote (paraphrase in neutral third person), personal data beyond the user profile, ticket state (reference ticket ids instead), transcripts. Secrets and secret-bearing profile facts go to the sealed tier (\`--sealed\`: body encrypted with age to the fleet recipient). \`am lint\` rejects secret patterns and flags quotes.
- Same fact again: update the entry (same slug) or supersede it (\`am supersede <old-id> <new-id>\`). Nothing is ever deleted; superseded, rejected and archived entries stay on disk.

## Reading

- The index is already in context (local) or injected by the SessionStart hook (cloud sessions read it from am-api). Scan it, then Read ONE entry only when it matters: up to ${pr.interactive.entry_reads} reads per task (lean subagents ${pr.lean.entry_reads}, only the pointers named in their brief).
- Not in the index? \`am recall <words>\` (or \`GET /recall?q=\` on am-api) returns pointers and hooks, never bodies; \`&mode=semantic\` uses the fleet's own embeddings service.
- A \`[stale]\` line passed its review date: verify before acting. An entry naming a file, flag or container may be out of date: check it exists.
- Index caps: interactive ${pr.interactive.index_tokens} tokens, lean and ops views ${pr.lean.index_tokens}, container ${pr.container.index_tokens}.
`;
}

/**
 * The container briefing (claude-api, goose, hermes, openclaw). homeDir is the absolute HOME dir of the store
 * (AGENT_MEMORY_DIR). cloudy-u-containers _shared/agent-memory.nix renders the SAME text from the same schema in pure
 * Nix; its tester compares the two byte for byte, so there is one text, not two. Types are sorted (Nix attrNames order).
 */
export function briefing(schema, homeDir) {
  const s = schema.store;
  const types = Object.keys(schema.types).sort();
  return [
    '## MEMORY', '',
    'You have persistent memory across sessions (Agents Memory framework, #2098): an INDEX plus entries.',
    `  ${homeDir}/${s.index}`,
    '      the index, one pointer line per entry. READ THIS FIRST, every session.',
    `  ${homeDir}/${s.entries_view}/<repo>/<child>/<type>_<slug>.md`,
    `      <type> is one of: ${types.join(' ')}; a file-name PREFIX, never a directory.`,
    `      Pointers are relative to the index's directory: ${s.pointer}`,
    '      Read one ONLY when relevant. Search: GET $AM_API_URL/recall?q=<words> (pointers only).', '',
    'NEVER bulk-read the entries: the index exists so that you do not have to.',
    'NEVER put anything else in memory/, above all no subdirectory: Claude Code auto-loads every .md under one',
    '(measured: session preload ~4.5k -> ~87k tokens).', '',
    'To record something worth keeping you PROPOSE it; never edit the memory files or the index yourself:',
    '  POST $AM_API_URL/entry, Authorization: Bearer $AM_PROPOSE_TOKEN, JSON {"scope":"S1","repo":"<repo>",',
    `  "child":"<child or _repo>","type":"<${types.join('|')}>","slug":"<kebab>","description":"<one-line hook>",`,
    '  "body":"<markdown>","author":"<runtime>/<role>","session":"<tag>","ticket":"#N"}',
    '  It lands as "proposed" in the review queue. Same fact again: same slug, never a copy.',
    '  NEVER a secret, a token or a verbatim owner quote in an entry (the writer rejects secret patterns).', '',
    'An entry may be stale ([stale] in the index): VERIFY it still exists before acting on a named file, flag or container.',
    'If the index cannot be read, SAY SO: you are running WITHOUT recall, which is not the same as having nothing to remember.',
  ].join('\n');
}

/** process.env minus the `url.*.insteadOf` rules carried by GIT_CONFIG_COUNT/KEY/VALUE (pushInsteadOf stays), re-indexed. */
export function upstreamGitEnv(env = process.env) {
  const n = parseInt(env.GIT_CONFIG_COUNT || '0', 10) || 0;
  const out = { ...env };
  for (let i = 0; i < n; i++) { delete out[`GIT_CONFIG_KEY_${i}`]; delete out[`GIT_CONFIG_VALUE_${i}`]; }
  let k = 0;
  for (let i = 0; i < n; i++) {
    const key = env[`GIT_CONFIG_KEY_${i}`];
    if (key === undefined || /^url\..*\.insteadof$/i.test(key)) continue;
    out[`GIT_CONFIG_KEY_${k}`] = key; out[`GIT_CONFIG_VALUE_${k}`] = env[`GIT_CONFIG_VALUE_${i}`]; k++;
  }
  out.GIT_CONFIG_COUNT = String(k);
  return out;
}

// ── git commit for local writers (rebase-retry, main only, never force) ─────
export function commitPush(repo, files, msg, opts = {}) {
  const g = (...a) => spawnSync('git', ['-C', repo, ...a], { encoding: 'utf8' });
  const br = g('branch', '--show-current').stdout.trim();
  if (br && br !== 'main') throw err(409, `${repo} is on ${br}, not main`);
  const uniq = [...new Set(files)].filter(Boolean);
  if (!uniq.length) return { committed: false };
  let r = g('add', '-A', '--', ...uniq);
  if (r.status !== 0) throw err(500, 'git add failed: ' + r.stderr.trim());
  if (g('diff', '--cached', '--quiet', '--', ...uniq).status === 0) return { committed: false };
  r = g('-c', `user.name=${opts.name || process.env.GIT_AUTHOR_NAME || 'am'}`, '-c', `user.email=${opts.email || process.env.GIT_AUTHOR_EMAIL || 'noreply@anthropic.com'}`, 'commit', '-q', '-m', msg, '--', ...uniq);
  if (r.status !== 0) throw err(500, 'git commit failed: ' + r.stderr.trim());
  const sha = g('rev-parse', 'HEAD').stdout.trim();
  if (opts.push === false) return { committed: true, sha, pushed: false };
  // #2134: origin is the Gitea pull-mirror (hourly resync, 10m for this repo) and the push goes to GitHub, so a rejected
  // push means the mirror is behind: re-base on the PUSH url (the upstream), fetched without the insteadOf rules that
  // would route that fetch back to the stale mirror. Falls back to origin when the push url cannot be fetched.
  const up = g('remote', 'get-url', '--push', 'origin').stdout.trim();
  // Push the BRANCH, not HEAD: when the re-base below stops (no committer identity, a conflict) HEAD sits detached at the
  // upstream tip while the branch still holds the write, so HEAD:main pushes the upstream commit (a no-op) and reports success.
  // The re-base needs a committer identity of its own: -c on the commit above does not reach `git pull --rebase` (the runner
  // has no global identity, the container none either), so it is passed here too. A stopped re-base is aborted, never left.
  const ref = br === 'main' ? 'main' : 'HEAD';
  const ident = ['-c', `user.name=${opts.name || process.env.GIT_AUTHOR_NAME || 'am'}`, '-c', `user.email=${opts.email || process.env.GIT_AUTHOR_EMAIL || 'noreply@anthropic.com'}`];
  for (let i = 0; i < (opts.retries || 4); i++) {
    if (g('push', '-q', 'origin', `${ref}:main`).status === 0) return { committed: true, sha: g('rev-parse', ref).stdout.trim(), pushed: true };
    const viaUp = up && spawnSync('git', ['-C', repo, ...ident, 'pull', '-q', '--rebase', up, 'main'], { encoding: 'utf8', env: upstreamGitEnv() }).status === 0;
    if (!viaUp) { g('rebase', '--abort'); if (g(...ident, 'pull', '-q', '--rebase', 'origin', 'main').status !== 0) g('rebase', '--abort'); }
  }
  return { committed: true, sha, pushed: false };
}

// ── CLI ──────────────────────────────────────────────────────────────────────
const HELP = `am: Agents Memory CLI (#2098). Global: --root <memory repo> (or AM_ROOT), --json, --now <ISO>.
  am index [--check]                      regenerate every home index, view and _index/entries.json (--check: exit 1 on drift)
  am add --scope S0|S1|S2|S4 [--repo R --child C | --role X] --type T --slug S --description D
         [--body-file F | --body B] [--name N] [--author A] [--session TAG] [--source S] [--ticket #N]
         [--tags a,b] [--key K --claim C] [--owner-confirmed] [--sealed] [--writer W] [--commit]
  am promote|reject|dispute|archive <id> [--reason R] [--commit]
  am supersede <old-id> <new-id> [--commit]
  am rollback <id> <git-rev> [--commit]
  am recall <words...> [--limit N] [--scope S] [--repo R]
  am lint [--all]                         secret patterns (error), owner-quote patterns (flag), schema validity
  am sweep [--write] [--commit]           lifecycle: expiry, archive, contradictions, duplicates
  am migrate [--write]                    additive front matter + home profile from the old hand-kept index
  am parity snapshot <out.json> | am parity check <before.json>
  am ledger-check <git-rev>               the ledger is append-only since <git-rev>
  am health | am measure                  audit numbers | token sizes per profile against the caps
  am seal <id> | am unseal <id> --identity <age key file>
  am fragment [--write F] | am briefing <dir>
  am propose-parse <report-file>          MEMORY-PROPOSALS block of a subagent report -> JSON`;

function parseArgs(argv) {
  const a = { _: [] };
  for (let i = 0; i < argv.length; i++) {
    const x = argv[i];
    if (x.startsWith('--')) {
      const k = x.slice(2); const nx = argv[i + 1];
      if (nx === undefined || nx.startsWith('--')) a[k] = true; else { a[k] = nx; i++; }
    } else a._.push(x);
  }
  return a;
}

/** Parse the fenced MEMORY-PROPOSALS block of a subagent report (one JSON object per proposal, as a JSON array or JSONL). */
export function parseProposals(schema, text) {
  const fence = schema.hooks.proposals_fence;
  const m = String(text).match(new RegExp('```\\s*' + fence + '\\s*\\n([\\s\\S]*?)```'));
  if (!m) return [];
  const raw = m[1].trim();
  if (!raw) return [];
  if (raw.startsWith('[')) return JSON.parse(raw);
  return raw.split('\n').filter((l) => l.trim()).map((l) => JSON.parse(l));
}

export async function main(argv) {
  const a = parseArgs(argv);
  const cmd = a._.shift();
  const schema = loadSchema(a.schema);
  const out = (x) => process.stdout.write((typeof x === 'string' ? x : JSON.stringify(x, null, 2)) + (typeof x === 'string' && x.endsWith('\n') ? '' : '\n'));
  if (!cmd || cmd === 'help' || a.help) return out(HELP);
  if (cmd === 'fragment') { const t = fragment(schema); if (a.write) fs.writeFileSync(a.write, t); else out(t); return; }
  if (cmd === 'briefing') return out(briefing(schema, a._[0] || '<dir>'));
  if (cmd === 'propose-parse') return out(parseProposals(schema, fs.readFileSync(a._[0], 'utf8')));
  const repo = findRepo(schema, a.root);
  if (!repo) { process.stderr.write(`am: memory repo not found (looked for ${schema.store.repo_dir_names.join(', ')} with ${schema.store.root}); pass --root or set AM_ROOT\n`); process.exitCode = 3; return; }
  const opts = { now: a.now };
  const msgTail = '\n\nam (0_claude-sot/agents-memory, #2098)';
  const maybeCommit = (files, subject) => (a.commit ? commitPush(repo, files, subject + msgTail) : null);
  switch (cmd) {
    case 'index': {
      const r = writeIndexes(schema, repo, { ...opts, check: !!a.check });
      if (a.check && r.changed.length) { process.stderr.write('am index --check: generated files differ: ' + r.changed.join(', ') + '\n'); process.exitCode = 1; }
      return out(a.json ? r.sizes : `index ${a.check ? 'checked' : 'written'}: ${r.entries.length} entries; tokens ${JSON.stringify(r.sizes)}; changed ${r.changed.length}`);
    }
    case 'add': {
      let body;
      if (a['body-file']) body = fs.readFileSync(a['body-file'], 'utf8'); else if (typeof a.body === 'string') body = a.body;
      const r = writeEntry(schema, repo, {
        scope: a.scope, repo: a.repo, child: a.child, role: a.role, type: a.type, slug: a.slug, name: a.name,
        description: a.description, body, author: a.author, session: a.session, source: a.source, ticket: a.ticket,
        tags: typeof a.tags === 'string' ? a.tags.split(',').map((x) => x.trim()).filter(Boolean) : undefined,
        key: a.key, claim: a.claim, owner_confirmed: a['owner-confirmed'] === true ? true : undefined,
        sensitivity: a.sealed ? 'sealed' : undefined, status: a.status, writer: a.writer, expires: a.expires,
      }, opts);
      r.commit = maybeCommit(r.files, `memory: ${r.op} ${r.id}`);
      return out(r);
    }
    case 'promote': case 'reject': case 'dispute': case 'archive': {
      const to = { promote: 'active', reject: 'rejected', dispute: 'disputed', archive: 'archived' }[cmd];
      const from = cmd === 'promote' || cmd === 'reject' ? ['proposed', 'disputed'] : undefined;
      const r = setStatus(schema, repo, a._[0], to, { from, reason: a.reason, author: a.author, session: a.session, op: cmd }, opts);
      r.commit = maybeCommit(r.files, `memory: ${cmd} ${r.id}`);
      return out(r);
    }
    case 'supersede': {
      const r = supersede(schema, repo, a._[0], a._[1], { author: a.author, session: a.session, reason: a.reason }, opts);
      r.commit = maybeCommit([...r.files, path.join(schema.store.root, a._[1] + '.md')], `memory: supersede ${a._[0]} by ${a._[1]}`);
      return out(r);
    }
    case 'rollback': {
      const r = rollback(schema, repo, a._[0], a._[1], { author: a.author, session: a.session, reason: a.reason }, opts);
      r.commit = maybeCommit(r.files, `memory: rollback ${a._[0]} to ${a._[1]}`);
      return out(r);
    }
    case 'recall': {
      const lk = buildLookup(schema, scan(schema, repo));
      const r = recall(schema, lk, a._.join(' '), { limit: Number(a.limit) || 10, scope: a.scope, repo: a.repo });
      return out(a.json ? r : r.map((x) => `${x.score}\t${x.status === 'stale' ? '[stale] ' : ''}${x.name} — ${trunc(x.description, 120)}\n\t${x.pointer}`).join('\n') || 'no match');
    }
    case 'lint': {
      const res = scan(schema, repo).map((e) => ({ id: e.id, ...lintText(schema, e) }));
      const errs = res.filter((x) => x.errors.length), flags = res.filter((x) => x.flags.length);
      for (const x of errs) process.stderr.write(`ERROR ${x.id}: ${x.errors.join('; ')}\n`);
      for (const x of flags) process.stderr.write(`FLAG  ${x.id}: ${x.flags.join('; ')}\n`);
      if (errs.length) process.exitCode = 1;
      return out(`lint: ${res.length} entries, ${errs.length} with errors, ${flags.length} flagged for review`);
    }
    case 'sweep': {
      const r = sweep(schema, repo, { ...opts, write: !!a.write });
      if (a.write) r.commit = maybeCommit(r.files, `memory: lifecycle sweep (${r.applied} changes)`);
      return out(r);
    }
    case 'migrate': {
      const ch = migrate(schema, repo, { ...opts, dryRun: !a.write, author: a.author, session: a.session });
      if (a.write) writeIndexes(schema, repo, opts);
      return out(`migrate ${a.write ? 'written' : 'dry run'}: ${ch.length} files`);
    }
    case 'parity': {
      if (a._[0] === 'snapshot') { fs.writeFileSync(a._[1], JSON.stringify(snapshot(schema, repo), null, 1) + '\n'); return out(`snapshot written: ${a._[1]}`); }
      const f = parity(schema, repo, JSON.parse(fs.readFileSync(a._[1], 'utf8')));
      for (const x of f) process.stderr.write('PARITY FAIL ' + x + '\n');
      if (f.length) process.exitCode = 1;
      return out(`parity: ${f.length ? f.length + ' failures' : 'green'}`);
    }
    case 'ledger-check': {
      const bad = ledgerAppendOnly(schema, repo, a._[0]);
      if (bad.length) { process.stderr.write('ledger lines removed or rewritten in: ' + bad.join(', ') + '\n'); process.exitCode = 1; }
      return out(`ledger append-only since ${a._[0]}: ${bad.length ? 'NO' : 'yes'}`);
    }
    case 'health': return out(health(schema, repo));
    case 'measure': {
      const r = writeIndexes(schema, repo, { ...opts, check: true });
      const rows = Object.entries(r.sizes).map(([k, v]) => { const p = schema.budgets.profiles[k.includes(':') ? 'interactive' : k]; return { view: k, tokens: v, cap: p.index_tokens, ok: v <= p.index_tokens }; });
      if (rows.some((x) => !x.ok)) process.exitCode = 1;
      return out(a.json ? rows : rows.map((x) => `${x.ok ? 'ok  ' : 'OVER'} ${x.view}: ${x.tokens} / ${x.cap} tokens (estimated, chars/${schema.budgets.chars_per_token})`).join('\n'));
    }
    case 'seal': {
      const fp = path.join(storeRoot(schema, repo), a._[0] + '.md');
      const t = setFields(fs.readFileSync(fp, 'utf8'), { sensitivity: 'sealed' });
      fs.writeFileSync(fp, sealText(schema, t));
      const led = { ts: nowIso(opts), op: 'seal', id: a._[0], author: a.author || 'unknown', hash_after: sha256(fs.readFileSync(fp, 'utf8')) };
      const files = [path.join(schema.store.root, a._[0] + '.md'), ...finish(schema, repo, led, opts)];
      return out({ id: a._[0], sealed: true, commit: maybeCommit(files, `memory: seal ${a._[0]}`) });
    }
    case 'unseal': {
      if (!a.identity) throw err(400, '--identity <age key file> required');
      return out(unsealBody(schema, fs.readFileSync(path.join(storeRoot(schema, repo), a._[0] + '.md'), 'utf8'), a.identity));
    }
    default: process.stderr.write(`am: unknown command ${cmd}\n${HELP}\n`); process.exitCode = 2;
  }
}

const evalMode = process.execArgv.some((x) => x === '-e' || x === '--eval' || x === '-p' || x === '--print');
if (!evalMode && process.argv[1] && fs.existsSync(process.argv[1]) && fs.realpathSync(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main(process.argv.slice(2)).catch((e) => { process.stderr.write(`am: ${e.message}\n`); process.exitCode = e.status && e.status < 500 ? 2 : 1; });
}
