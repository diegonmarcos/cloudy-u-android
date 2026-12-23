#!/usr/bin/env bash
# Tester (#1980): the media walk accepts an inline-placeholder swap ONLY for an image whose source the page data declares dead
# (thumb_status "dead-*" next to its thumbnail, e.g. the YouTube entry whose i.ytimg.com thumbnail answers 404 in every size), and still counts every
# other swap as a failure. The count expression of webview-eval-1980.js is run against a stub DOM; each rule has a mutant.
# Also the walk's scroll: a feed that appends its next batch LATE after its end came into view is still scrolled to its real end (stub clock).
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
node - "$APP/test/webview-eval-1980.js" <<'JS'
const fs = require("fs");
const src = fs.readFileSync(process.argv[2], "utf8");
const m = /const COUNT = `([\s\S]*?)`;\n/.exec(src);
let pass = 0, fail = 0;
const ok = (c, msg) => { (c ? pass++ : fail++); console.log((c ? "  PASS: " : "  FAIL: ") + msg); };
if (!m) { ok(false, "COUNT expression found in webview-eval-1980.js"); process.exit(1); }
const img = (o) => ({ complete: true, naturalWidth: 1, currentSrc: o.src || "", alt: "", loading: "lazy", parentElement: null,
  getAttribute: (k) => (o.attrs || {})[k] ?? (k === "src" ? o.src || null : null), checkVisibility: () => true,
  getBoundingClientRect: () => ({ width: 10, height: 10, left: 0, top: 0 }), ...o });
const run = (expr, imgs, data) => {
  const doc = { images: imgs, body: { scrollHeight: 100 }, documentElement: { scrollHeight: 100 } };
  const win = { PORTAL_DATA: data, scrollY: 0, innerHeight: 100 };
  return JSON.parse(new Function("document", "window", "location", "getComputedStyle", "return " + expr)(doc, win, { href: "x" }, () => ({})));
};
const swapped = (orig) => img({ src: "data:image/svg+xml,x", attrs: { "data-fb": "done", "data-fb-src": orig } });
const DEAD_URL = "https://i.ytimg.com/vi/dead/hqdefault.jpg", LIVE_URL = "https://i.ytimg.com/vi/live/hqdefault.jpg";
const declared = { youtube: { videos: [{ title: "a", thumbnail: DEAD_URL, thumb_status: "dead-404", thumb_checked: "2026-12-22" }] } };
let r = run(m[1], [swapped(DEAD_URL)], declared);
ok(r.placeholders === 0 && r.placeholdersDeclaredDead === 1, "a swap of a declared-dead thumbnail is accepted (0 placeholders, 1 declared dead)");
r = run(m[1], [swapped(LIVE_URL)], declared);
ok(r.placeholders === 1, "a swap of an UNDECLARED source still fails the walk");
r = run(m[1], [swapped(DEAD_URL)], { youtube: { videos: [{ title: "a", thumbnail: DEAD_URL }] } });
ok(r.placeholders === 1, "mutant: the same swap with no thumb_status declared fails");
r = run(m[1], [swapped(DEAD_URL)], { youtube: { videos: [{ title: "a", thumbnail: DEAD_URL, thumb_status: "alive" }] } });
ok(r.placeholders === 1, "mutant: a thumb_status that is not dead-* does not excuse the swap");
r = run(m[1], [swapped(DEAD_URL)], undefined);
ok(r.placeholders === 1, "mutant: a page with no data at all excuses nothing");
r = run(m[1].replace(/&& !DEAD\.has\(i\.getAttribute\('data-fb-src'\)\)\)\.length,\n  placeholdersDeclaredDead/, ").length,\n  placeholdersDeclaredDead"), [swapped(LIVE_URL)], declared);
ok(r.placeholders === 1, "meta: the walk without the declared-dead exemption counts the same undeclared swap (the exemption is the only difference)");
const sm = /const SCROLL = `([\s\S]*?)`;\n/.exec(src);
// a 3-batch feed in a 100 px viewport: 1000 px more arrive [late] ms after the end of the current height was scrolled into view
const scrolled = async (expr, late) => {
  let clock = 0, height = 1000, due = null, maxY = 0;
  const tick = (ms) => { clock += ms; if (due !== null && clock >= due) { height += 1000; due = null; } };
  const doc = { images: [], body: { get scrollHeight() { return height; } }, documentElement: { get scrollHeight() { return height; } }, querySelectorAll: () => [] };
  const win = { innerHeight: 100, scrollTo: (x, y) => { maxY = Math.max(maxY, y); if (y + 100 >= height && height < 3000 && due === null) due = clock + late; } };
  await new Function("document", "window", "setTimeout", "Date", "getComputedStyle", "return " + expr)(doc, win, (r, ms) => { tick(ms); queueMicrotask(r); }, { now: () => clock }, () => ({}));
  return maxY + 100;
};
(async () => {
  ok(!!sm, "SCROLL expression found in webview-eval-1980.js");
  ok(await scrolled(sm[1], 3000) >= 3000, "batches appended 3 s after the end came into view are scrolled to the real end");
  const early = sm[1].replace("t < 5000", "t < 0");
  ok(early !== sm[1] && await scrolled(early, 3000) < 3000, "mutant: without the wait at the end the scroll stops short of the appended batches");
  console.log(`test-media-dead-1980: ${pass} passed, ${fail} failed`);
  process.exit(fail ? 1 : 0);
})();
JS
