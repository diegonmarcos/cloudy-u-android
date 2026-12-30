// #2490 headless walk of the built page (Playwright, run by test-camera-web.sh): every mode, the gallery and every settings page opens through
// its address, each draws its own picture, the viewfinder plays Chromium's fake camera, no page error appears, and each page is screenshotted.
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
const bj = JSON.parse(fs.readFileSync(path.join(app, "build.json"), "utf8"));
const xml = fs.readFileSync(path.join(app, "app/src/main/res/xml/camera_options.xml"), "utf8");
const categories = [...xml.matchAll(/<category\s+id="([^"]+)"/g)].map((m) => m[1]);
const modes = bj.ui.sections.flatMap((s) => (s.pages.length ? s.pages.map((p) => p.id) : [s.id]));
const routes = [...modes, "gallery", ...categories.map((c) => `settings/${c}`), "settings/general", "settings/about"];
const TYPES = { ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".json": "application/json" };
const BASE = "https://camera.test/"; // https: getUserMedia and the private file system need a secure context
const bad = [];

const browser = await chromium.launch({ args: ["--use-gl=swiftshader", "--enable-unsafe-swiftshader", "--use-fake-device-for-media-stream", "--use-fake-ui-for-media-stream"] });
const context = await browser.newContext({ viewport: { width: 412, height: 915 }, permissions: ["camera", "microphone"] });
await context.route("**/*", (route) => {
  const url = new URL(route.request().url());
  if (!url.href.startsWith(BASE)) return route.abort();
  if (url.pathname === "/favicon.ico") return route.fulfill({ status: 204 });
  const file = path.join(dist, decodeURIComponent(url.pathname === "/" ? "/index.html" : url.pathname));
  if (!fs.existsSync(file)) return route.fulfill({ status: 404, body: "not in the dist" });
  return route.fulfill({ status: 200, contentType: TYPES[path.extname(file)] || "application/octet-stream", body: fs.readFileSync(file) });
});
await serveFleetFont(context);
const page = await context.newPage();
let at = "load";
page.on("pageerror", (e) => bad.push(`page error at ${at}: ${e.message}`));

await page.goto(BASE + "#camera");
await page.waitForFunction(() => document.body.dataset.cameraPage, null, { timeout: 90000 });
at = "viewfinder";
try {
  await page.waitForFunction(() => window.__cam && window.__cam.video && window.__cam.video.videoWidth > 0 && window.__cam.video.isConnected, null, { timeout: 20000 });
} catch (e) { bad.push("the viewfinder never showed the camera"); }
let opened = 0;
const seen = new Map();
for (const r of routes) {
  at = r;
  try {
    await page.evaluate((h) => { location.hash = h; }, r);
    await page.waitForFunction((h) => document.body.dataset.cameraPage === h, r, { timeout: 20000 });
    await page.waitForTimeout(900);
    const hash = crypto.createHash("sha256").update(await page.screenshot({ path: path.join(shots, `${r.replace("/", "-")}.png`) })).digest("hex");
    if (seen.has(hash)) bad.push(`${r} draws the same picture as ${seen.get(hash)}`);
    seen.set(hash, r);
    opened++;
  } catch (e) { bad.push(`${r} did not open`); }
}

// capture for real: the shutter takes a picture, then records and stops a video, and both reach the private file system
const captured = () => page.evaluate(async () => {
  const names = [];
  const walk = async (dir) => { for await (const [name, handle] of dir.entries()) { if (handle.kind === "directory") await walk(handle); else names.push(name); } };
  await walk(await navigator.storage.getDirectory());
  return names;
});
const SHUTTER = { x: 221, y: 802 }; // the middle chip of the row above the island, at this viewport
for (const [route, prefix, clicks] of [["camera", "IMG_", 1], ["video", "VID_", 2]]) {
  at = `capture ${route}`;
  await page.evaluate((h) => { location.hash = h; }, route);
  await page.waitForFunction(() => window.__cam && window.__cam.stream && window.__cam.video.videoWidth > 0, null, { timeout: 20000 }).catch(() => {});
  await page.waitForTimeout(1500);
  for (let i = 0; i < clicks; i++) { await page.mouse.click(SHUTTER.x, SHUTTER.y); await page.waitForTimeout(2500); }
  if (!(await captured()).some((n) => n.includes(prefix))) bad.push(`${route}: the shutter saved no ${prefix} file`);
  await page.screenshot({ path: path.join(shots, `captured-${route}.png`) });
}

// a capture opens by its address, and so do its File Details
at = "file details";
const picture = (await captured()).find((n) => n.startsWith("IMG_"));
if (picture) {
  const drawn = [];
  for (const r of [`view/${picture}`, `view/${picture}/info`]) {
    await page.evaluate((h) => { location.hash = h; }, r);
    await page.waitForFunction((h) => document.body.dataset.cameraPage === h, r, { timeout: 20000 }).catch(() => bad.push(`${r} did not open`));
    await page.waitForTimeout(1500);
    drawn.push(crypto.createHash("sha256").update(await page.screenshot({ path: path.join(shots, `file-${drawn.length}.png`) })).digest("hex"));
  }
  if (drawn[0] === drawn[1]) bad.push("File Details draws the same picture as the capture");
}

await browser.close();
for (const b of bad) console.log("FAIL " + b);
console.log(`web pages: ${opened}/${routes.length} page(s) opened, ${bad.length} failure(s); shots in ${shots}`);
process.exit(bad.length ? 1 : 0);
