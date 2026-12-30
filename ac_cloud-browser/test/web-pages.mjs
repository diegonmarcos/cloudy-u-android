// #2490 headless walk of the built page (Playwright, run by test-browser-web.sh): every section and sub-page of build.json opens through its
// address (#<section>/<page>), each draws its own picture, no page error appears, and each is screenshotted. Framed sites are not fetched:
// every request outside the dist is answered with a stub, so the walk judges the app, not the internet.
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
const routes = ["address", ...bj.ui.sections.flatMap((s) => (s.pages.length ? s.pages.map((p) => `${s.id}/${p.id}`) : [s.id]))];
const TYPES = { ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".json": "application/json" };
const BASE = "http://browser.test/";
const bad = [];
const linksUrl = bj.ui.cloudy.webapps.links_url;
let linksRead = 0;

const browser = await chromium.launch({ args: ["--use-gl=swiftshader", "--enable-unsafe-swiftshader"] });
const context = await browser.newContext({ viewport: { width: 412, height: 915 } });
await context.route("**/*", (route) => {
  const url = new URL(route.request().url());
  if (url.href === linksUrl) { linksRead++; return route.fulfill({ status: 200, contentType: "application/json", headers: { "access-control-allow-origin": "*" }, body: JSON.stringify({ links: [{ id: "browser", href: "https://browser.example.test/" }] }) }); }
  if (!url.href.startsWith(BASE)) return route.fulfill({ status: 200, contentType: "text/html", body: `<body style="background:#fff">${url.host}</body>` });
  if (url.pathname === "/favicon.ico") return route.fulfill({ status: 204 });
  const file = path.join(dist, decodeURIComponent(url.pathname === "/" ? "/index.html" : url.pathname));
  if (!fs.existsSync(file)) return route.fulfill({ status: 404, body: "not in the dist" });
  return route.fulfill({ status: 200, contentType: TYPES[path.extname(file)] || "application/octet-stream", body: fs.readFileSync(file) });
});
const page = await context.newPage();
let at = "load";
page.on("pageerror", (e) => bad.push(`page error at ${at}: ${e.message}`));

await page.goto(BASE + "#browser");
await page.waitForFunction(() => document.body.dataset.browserPage, null, { timeout: 90000 });
let opened = 0;
const seen = new Map();
for (const r of routes) {
  at = r;
  try {
    await page.evaluate((h) => { location.hash = h; }, r);
    await page.waitForFunction((h) => document.body.dataset.browserPage === h, r, { timeout: 20000 });
    await page.waitForTimeout(700);
    const hash = crypto.createHash("sha256").update(await page.screenshot({ path: path.join(shots, `${r.replace("/", "-")}.png`) })).digest("hex");
    if (seen.has(hash)) bad.push(`${r} draws the same picture as ${seen.get(hash)}`);
    seen.set(hash, r);
    opened++;
  } catch (e) { bad.push(`${r} did not open`); }
}

if (!linksRead) bad.push("cloudy/webapps never read the web apps addresses");

await browser.close();
for (const b of bad) console.log("FAIL " + b);
console.log(`web pages: ${opened}/${routes.length} page(s) opened, ${bad.length} failure(s); shots in ${shots}`);
process.exit(bad.length ? 1 : 0);
