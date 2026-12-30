// #2490 headless walk of the built page (Playwright, run by test-wiki-web.sh): every page of build.json opens through its address (#<page>),
// the topic pages draw the fixture dataset and differ from each other, no console error appears, and each page is screenshotted.
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_PATH || "playwright");
const app = path.join(path.dirname(fileURLToPath(import.meta.url)), "..");
const dist = process.env.CLOUD_WEB_DIST;
const shots = path.join(process.env.RUNNER_TEMP || os.tmpdir(), "web-shots");
fs.mkdirSync(shots, { recursive: true });
const bj = JSON.parse(fs.readFileSync(path.join(app, "build.json"), "utf8"));
const wiki = bj.ui.sections.find((s) => s.id === "wiki");
// a hub and its topics; the Chronos pages are tabs of one topic, so only the topic itself has an address
const pages = wiki.pages.flatMap((p) => [p.id, ...(p.id === "chronos" ? [] : (p.pages || []).map((c) => c.id))]);
const fixture = { schema: 2, topics: pages.map((id) => ({ id, label: `Topic ${id}`, intro: `Intro of ${id}`, pages: [{ id: `${id}-one`, title: `First page of ${id}`, tags: [id], md: `# ${id}`, path: id, updated: "" }] })) };
const TYPES = { ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".json": "application/json" };
const BASE = "http://wiki.test/";
// the fleet's fetched emoji font (EmojiFallback reads it from this public repo): answered from the checkout
const RAW = "https://raw.githubusercontent.com/diegonmarcos/cloudy-u-android/main/";
const bad = [];
let datasets = 0;

const browser = await chromium.launch({ args: ["--use-gl=swiftshader", "--enable-unsafe-swiftshader"] });
const context = await browser.newContext({ viewport: { width: 412, height: 915 } });
await context.route("**/*", (route) => {
  const url = new URL(route.request().url());
  if (url.href === bj.web.dataset_url) { datasets++; return route.fulfill({ status: 200, contentType: "application/json", headers: { "access-control-allow-origin": "*" }, body: JSON.stringify(fixture) }); }
  const local = url.href.startsWith(RAW) ? path.join(app, "..", url.pathname.slice(new URL(RAW).pathname.length)) : "";
  if (local && fs.existsSync(local)) return route.fulfill({ status: 200, contentType: "font/ttf", headers: { "access-control-allow-origin": "*" }, body: fs.readFileSync(local) });
  if (!url.href.startsWith(BASE)) return route.abort();
  if (url.pathname === "/favicon.ico") return route.fulfill({ status: 204 });
  const file = path.join(dist, decodeURIComponent(url.pathname === "/" ? "/index.html" : url.pathname));
  if (!fs.existsSync(file)) return route.fulfill({ status: 404, body: "not in the dist" });
  return route.fulfill({ status: 200, contentType: TYPES[path.extname(file)] || "application/octet-stream", body: fs.readFileSync(file) });
});
const page = await context.newPage();
let at = "load";
page.on("console", (m) => { if (m.type() === "error") bad.push(`console error at ${at}: ${m.text()}`); });
page.on("pageerror", (e) => bad.push(`page error at ${at}: ${e.message}`));

await page.goto(BASE + `#${pages[0]}`);
await page.waitForFunction(() => document.body.dataset.wikiPage, null, { timeout: 90000 });
let opened = 0;
const seen = new Map();
for (const p of pages) {
  at = p;
  try {
    await page.evaluate((h) => { location.hash = h; }, p);
    await page.waitForFunction((h) => document.body.dataset.wikiPage === h, p, { timeout: 20000 });
    await page.waitForTimeout(500);
    const hash = crypto.createHash("sha256").update(await page.screenshot({ path: path.join(shots, `${p}.png`) })).digest("hex");
    if (seen.has(hash)) bad.push(`${p} draws the same picture as ${seen.get(hash)}`);
    seen.set(hash, p);
    opened++;
  } catch (e) { bad.push(`${p} did not open`); }
}
if (!datasets) bad.push("the dataset was never read");

await browser.close();
for (const b of bad) console.log("FAIL " + b);
console.log(`web pages: ${opened}/${pages.length} page(s) opened, ${bad.length} failure(s); shots in ${shots}`);
process.exit(bad.length ? 1 : 0);
