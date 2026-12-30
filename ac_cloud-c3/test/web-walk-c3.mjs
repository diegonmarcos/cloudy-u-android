// #2490 headless walk of Cloud C3's built page: the pages build.json::web.walk names (the shared web-walk.mjs opens every declared page, and Cloud C3
// declares hundreds) open through their address (#<page>), compose, draw something that differs from the other pages and throw nothing. No server and no
// network: requests are answered from the dist, anything else with an empty JSON object, so a page shows its declarations and says what it could not read.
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
const pages = JSON.parse(fs.readFileSync(path.join(app, "build.json"), "utf8")).web.walk;
const TYPES = { ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".json": "application/json", ".ttf": "font/ttf" };
const BASE = "https://fleet.test/";
const RAW = "/diegonmarcos/cloudy-u-android/main/";
const bad = [];

const browser = await chromium.launch({ args: ["--use-gl=swiftshader", "--enable-unsafe-swiftshader"] });
const context = await browser.newContext({ viewport: { width: 412, height: 915 } });
await context.route("**/*", (route) => {
  const url = new URL(route.request().url());
  const cors = { "access-control-allow-origin": BASE.slice(0, -1), "access-control-allow-credentials": "true", "access-control-allow-headers": "*" };
  if (url.href.startsWith(BASE)) {
    if (url.pathname === "/favicon.ico") return route.fulfill({ status: 204 });
    const file = path.join(dist, decodeURIComponent(url.pathname === "/" ? "/index.html" : url.pathname));
    if (!fs.existsSync(file)) return route.fulfill({ status: 404, body: "not in the dist" });
    return route.fulfill({ status: 200, contentType: TYPES[path.extname(file)] || "application/octet-stream", body: fs.readFileSync(file) });
  }
  // a file of this public repo (the fleet datasets the pages read) comes from the checkout
  const local = url.host === "raw.githubusercontent.com" && url.pathname.startsWith(RAW) ? path.join(app, "..", decodeURIComponent(url.pathname.slice(RAW.length))) : "";
  if (local && fs.existsSync(local)) return route.fulfill({ status: 200, headers: cors, contentType: "application/json", body: fs.readFileSync(local) });
  return route.fulfill({ status: 200, headers: cors, contentType: "application/json", body: "{}" });
});

const seen = new Map();
for (const id of pages) {
  const page = await context.newPage();
  page.on("console", (m) => { if (m.type() === "error") bad.push(`console error at ${id}: ${m.text()}`); });
  page.on("pageerror", (e) => bad.push(`page error at ${id}: ${e.message}`));
  try {
    await page.goto(`${BASE}#${id}`);
    await page.waitForFunction((h) => document.body.dataset.fleetReady === h, id, { timeout: 90000 });
    await page.waitForTimeout(2500);
    const shot = await page.screenshot({ path: path.join(shots, `ac_cloud-c3-${id}.png`) });
    if (shot.length < 6000) bad.push(`${id} drew a blank page (${shot.length} bytes of screenshot)`);
    const sum = crypto.createHash("sha256").update(shot).digest("hex");
    if (seen.has(sum)) bad.push(`${id} draws exactly what ${seen.get(sum)} draws`);
    seen.set(sum, id);
  } catch (e) { bad.push(`${id} did not open: ${e.message.split("\n")[0]}`); }
  await page.close();
}

await browser.close();
for (const b of bad) console.log("FAIL " + b);
console.log(`web walk of Cloud C3: ${pages.length} page(s), ${seen.size} distinct, ${bad.length} failure(s); shots in ${shots}`);
process.exitCode = bad.length || !pages.length ? 1 : 0;   // not process.exit(): it cuts the lines still being written to the CI log
