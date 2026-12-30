// #2490 headless walk of the built page (Playwright, run by test-tools-web.sh): every section and page of build.json opens through its
// address (#<section>/<page>), the pages the APK draws differ from each other, the bottom bar reaches every section by clicking, no console
// error appears, and each page is screenshotted.
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import { serveFleetFont } from "../../ab_cloud-libs-shared/web-host/walk-fonts.mjs";

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_PATH || "playwright");
const app = path.join(path.dirname(fileURLToPath(import.meta.url)), "..");
const dist = process.env.CLOUD_WEB_DIST;
const shots = path.join(process.env.RUNNER_TEMP || os.tmpdir(), "web-shots");
fs.mkdirSync(shots, { recursive: true });
const ui = JSON.parse(fs.readFileSync(path.join(app, "build.json"), "utf8")).ui;
const pages = ui.sections.flatMap((s) => (s.pages.length ? s.pages.map((p) => `${s.id}/${p.id}`) : [`${s.id}/`]));
const DRAWN = ["models", "mls", "apps"];
// the AI page calls the fleet gateway for real (build.json::web.ai): that one host is not cut off, and the edge turning away a
// browser with no bearer is what it answers here
const service = JSON.parse(fs.readFileSync(path.join(app, "build.json"), "utf8")).web.ai.gateway_service;
const gateway = JSON.parse(fs.readFileSync(path.join(app, "..", "aa_cloud-superapp", "data", "fleet-endpoints.json"), "utf8")).fleet_endpoints.services.find((s) => s.id === service).browser_url;
const fleet = new URL(gateway).hostname.split(".").slice(-2).join(".");
const calls = [];
const TYPES = { ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".json": "application/json" };
const BASE = "http://tools.test/";
const bad = [];

const browser = await chromium.launch({ args: ["--use-gl=swiftshader", "--enable-unsafe-swiftshader"] });
const context = await browser.newContext({ viewport: { width: 412, height: 915 } });
await context.route("**/*", (route) => {
  const url = new URL(route.request().url());
  if (url.href.startsWith(gateway + "/")) return route.continue();
  if (!url.href.startsWith(BASE)) return route.abort();
  if (url.pathname === "/favicon.ico") return route.fulfill({ status: 204 });
  const file = path.join(dist, decodeURIComponent(url.pathname === "/" ? "/index.html" : url.pathname));
  if (!fs.existsSync(file)) return route.fulfill({ status: 404, body: "not in the dist" });
  return route.fulfill({ status: 200, contentType: TYPES[path.extname(file)] || "application/octet-stream", body: fs.readFileSync(file) });
});
await serveFleetFont(context);
const page = await context.newPage();
let at = "load";
page.on("console", (m) => { if (m.type() === "error" && !`${m.text()} ${m.location().url}`.includes(fleet)) bad.push(`console error at ${at}: ${m.text()}`); });
page.on("request", (r) => { if (r.url().startsWith(gateway + "/")) calls.push({ request: r, line: `${r.method()} ${r.url()}` }); });
page.on("pageerror", (e) => bad.push(`page error at ${at}: ${e.message}`));

const shown = () => page.evaluate(() => document.body.dataset.toolsPage || "");
const open = async (to) => {
  at = to;
  // through the empty address: a click moves the app without moving the address, so the same hash must fire again
  await page.evaluate((h) => { location.hash = ""; location.hash = h; }, to);
  await page.waitForFunction((h) => document.body.dataset.toolsPage === h, to, { timeout: 20000 });
};

await page.goto(BASE);
await page.waitForFunction(() => document.body.dataset.toolsPage, null, { timeout: 90000 });
let opened = 0;
const seen = new Map();
for (const p of pages) {
  try {
    await open(p);
    await page.waitForTimeout(700);
    const shot = await page.screenshot({ path: path.join(shots, `${p.replace("/", "-")}.png`) });
    opened++;
    if (DRAWN.includes(p.split("/")[0])) {
      const hash = crypto.createHash("sha256").update(shot).digest("hex");
      if (seen.has(hash)) bad.push(`${p} draws the same picture as ${seen.get(hash)}`);
      seen.set(hash, p);
    }
  } catch (e) { bad.push(`${p} did not open (shows ${await shown()})`); }
}

// the bottom bar: from the first page, click along the foot of the window until every section of ui.bottom_nav has been reached
const start = pages.find((p) => p.startsWith(`${ui.bottom_nav[0]}/`));
const reached = new Set([ui.bottom_nav[0]]);
try {
  for (const up of [36, 24, 48, 60]) {
    for (let x = 16; x < 412 && reached.size < ui.bottom_nav.length; x += 20) {
      await open(start);
      await page.mouse.click(x, 915 - up);
      await page.waitForTimeout(250);
      const section = (await shown()).split("/")[0];
      if (ui.bottom_nav.includes(section)) reached.add(section);
    }
  }
} catch (e) { bad.push(`the bottom bar walk stopped at ${at} (shows ${await shown()})`); }
for (const s of ui.bottom_nav) if (!reached.has(s)) bad.push(`the bottom bar never opened section ${s}`);

// the AI section: the chat asks the gateway for its models as it opens
try {
  await open("ai/");
  await page.waitForTimeout(8000);
  await page.screenshot({ path: path.join(shots, "ai.png") });
} catch (e) { bad.push(`ai did not open (shows ${await shown()})`); }
if (!calls.length) bad.push("the AI page made no call to the fleet gateway");
for (const c of calls) {
  const answer = await c.request.response().catch(() => null);
  console.log(`gateway call: ${c.line} -> ${answer ? "HTTP " + answer.status() : c.request.failure()?.errorText || "no answer yet"}`);
}
await browser.close();
for (const b of bad) console.log("FAIL " + b);
console.log(`web pages: ${opened}/${pages.length} page(s) opened, ${reached.size}/${ui.bottom_nav.length} sections by the bar, ${bad.length} failure(s); shots in ${shots}`);
process.exit(bad.length ? 1 : 0);
