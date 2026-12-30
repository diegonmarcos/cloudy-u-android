// #2490 headless walk of an app's built page (Playwright, run by the app's test-*-web.sh): every page of build.json::ui opens through its
// address (#<page>), composes, draws something that differs from the other pages, and logs no error. No server and no network but the app's declared live hosts: requests are
// answered from the dist, a file of this public repo from the checkout, anything else with an empty JSON object. A page whose ui.stacks holds a
// `scene` entry must also render its 3D model: the viewer's own diagnostics (window.__cad in the iframe) say shown and painted.
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_PATH || "playwright");
const root = path.join(path.dirname(fileURLToPath(import.meta.url)), "../..");
const app = path.resolve(process.argv[2]);
const dist = process.env.CLOUD_WEB_DIST;
const shots = path.join(process.env.RUNNER_TEMP || os.tmpdir(), "web-shots");
fs.mkdirSync(shots, { recursive: true });
const { ui, web } = JSON.parse(fs.readFileSync(path.join(app, "build.json"), "utf8"));
// web.walk_scenes: addresses that are not a ui page (one model's page), each of which must paint its 3D model
const scenes = web?.walk_scenes || [];
// web.walk_controls: {"<page>": [top, bottom]}, the band (fractions of the height) where that page draws controls next to a framed page
const controls = web?.walk_controls || {};
// web.walk_extra: screens with an address but no place in the nav (an overlay), walked like a page
// one visit per address: a settings page may share its id with a section, and the address opens the section
const pages = [...new Set(ui.sections.flatMap((s) => (s.pages && s.pages.length ? s.pages : [s]).map((p) => p.id)))].concat(scenes, web?.walk_extra || []).filter((id, i, all) => all.indexOf(id) === i);
const TYPES = { ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".json": "application/json", ".ttf": "font/ttf", ".glb": "model/gltf-binary" };
const BASE = "https://fleet.test/";   // a secure context, as published: crypto.subtle and the clipboard exist only there
const RAW = "/diegonmarcos/cloudy-u-android/main/";
const bad = [];
// <app>/test/walk-live-hosts.json: hosts whose requests go to the network (a map's tiles), so that what they draw is checked
const liveFile = path.join(app, "test", "walk-live-hosts.json");
const live = new Set(fs.existsSync(liveFile) ? JSON.parse(fs.readFileSync(liveFile, "utf8")).hosts : []);

const browser = await chromium.launch({ args: ["--use-gl=swiftshader", "--enable-unsafe-swiftshader"] });
const context = await browser.newContext({ viewport: { width: 412, height: 915 } });
await context.route("**/*", (route) => {
  const url = new URL(route.request().url());
  if (live.has(url.host)) return route.continue();
  const cors = { "access-control-allow-origin": BASE.slice(0, -1), "access-control-allow-credentials": "true", "access-control-allow-headers": "*" };
  if (url.href.startsWith(BASE)) {
    if (url.pathname === "/favicon.ico") return route.fulfill({ status: 204 });
    const file = path.join(dist, decodeURIComponent(url.pathname === "/" ? "/index.html" : url.pathname));
    if (!fs.existsSync(file)) return route.fulfill({ status: 404, body: "not in the dist" });
    return route.fulfill({ status: 200, contentType: TYPES[path.extname(file)] || "application/octet-stream", body: fs.readFileSync(file) });
  }
  // web.walk_fixtures: {"<raw path of another repo>": "<app file>"}, the published data a page reads that this checkout does not hold
  const fixture = url.host === "raw.githubusercontent.com" && web?.walk_fixtures?.[url.pathname];
  if (fixture) return route.fulfill({ status: 200, headers: cors, contentType: "application/json", body: fs.readFileSync(path.join(app, fixture)) });
  const local = url.host === "raw.githubusercontent.com" && url.pathname.startsWith(RAW) ? path.join(root, decodeURIComponent(url.pathname.slice(RAW.length))) : "";
  if (local && fs.existsSync(local)) return route.fulfill({ status: 200, headers: cors, contentType: TYPES[path.extname(local)] || "application/octet-stream", body: fs.readFileSync(local) });
  return route.fulfill({ status: 200, headers: cors, contentType: "application/json", body: "{}" });
});

// the share of the commonest colour in a PNG: 1 is a flat area
async function flatShare(png, top, bottom) {
  const page = await context.newPage();
  const share = await page.evaluate(async ({ data, top, bottom }) => {
    const img = new Image(); img.src = "data:image/png;base64," + data; await img.decode();
    const c = document.createElement("canvas"); c.width = img.width; c.height = img.height;
    const x = c.getContext("2d"); x.drawImage(img, 0, 0);
    const d = x.getImageData(0, Math.round(c.height * top), c.width, Math.round(c.height * (bottom - top))).data, n = new Map();
    for (let i = 0; i < d.length; i += 4) { const k = (d[i] << 16) | (d[i + 1] << 8) | d[i + 2]; n.set(k, (n.get(k) || 0) + 1); }
    let most = 0; for (const v of n.values()) if (v > most) most = v;
    return most / (d.length / 4);
  }, { data: png.toString("base64"), top, bottom });
  await page.close();
  return share;
}

// A framed page can erase what is drawn around it once it has settled: wait for its canvas, then the declared band must not be flat
async function controlsDrawn(page, [top, bottom]) {
  for (const until = Date.now() + 60000; Date.now() < until; await page.waitForTimeout(1000)) {
    const painted = await Promise.all(page.frames().slice(1).map((f) => f.evaluate(() => !!document.querySelector("canvas")).catch(() => false)));
    if (painted.includes(true)) break;
  }
  await page.waitForTimeout(8000);
  // the whole page is captured and the band cut from the picture: a clipped capture makes the page draw again
  const share = await flatShare(await page.screenshot(), top, bottom);
  return share < 0.99 ? null : `${Math.round(share * 100)}% of the band ${top}-${bottom} is one colour`;
}

// null once a viewer frame shows a painted model, else what the viewer last reported
async function scene(page) {
  let last = "no viewer frame";
  for (const until = Date.now() + 120000; Date.now() < until; await page.waitForTimeout(1000)) {
    for (const frame of page.frames()) {
      const s = await frame.evaluate(() => window.__cad && { stage: window.__cad.stage, error: window.__cad.lastError, shown: window.__cad.shownMs,
        painted: window.__cad.shownMs >= 0 && window.cadPaint ? window.cadPaint().pct : -1 }).catch(() => null);
      if (!s) continue;
      if (s.shown >= 0 && s.painted >= 0.1) return null;
      last = JSON.stringify(s);
    }
  }
  return last;
}

// a page with `type` ([[command, line it must print], ...]) is a terminal: each command is typed on the keyboard and its output read back
const typed = new Map(ui.sections.flatMap((s) => (s.pages && s.pages.length ? s.pages : [s])).filter((p) => p.type).map((p) => [p.id, p.type]));

const seen = new Map();
for (const id of pages) {
  const page = await context.newPage();
  page.on("console", (m) => { if (m.type() === "error") bad.push(`console error at ${id}: ${m.text()}`); });
  page.on("pageerror", (e) => bad.push(`page error at ${id}: ${e.message}`));
  try {
    await page.goto(`${BASE}#${id}`);
    await page.waitForFunction((h) => document.body.dataset.fleetReady === h, id, { timeout: 90000 });
    if (scenes.includes(id) || (ui.stacks?.[id] || []).some((e) => e.kind === "scene")) {
      const why = await scene(page);
      if (why) bad.push(`${id} never rendered its 3D scene: ${why}`);
    }
    for (const [command, line] of typed.get(id) || []) {
      await page.locator("#term-input").focus();
      await page.keyboard.type(command);
      await page.keyboard.press("Enter");
      const shows = (want) => (document.body.dataset.terminal || "").split("\n").some((l) => l.trim() === want);
      await page.waitForFunction(shows, line, { timeout: 30000 }).catch(async () => {
        const last = (await page.evaluate(() => document.body.dataset.terminal || "")).split("\n").slice(-6).join(" | ");
        bad.push(`${id}: \`${command}\` did not print "${line}" (screen ends: ${last})`);
      });
    }
    await page.waitForTimeout(2500);
    const shot = await page.screenshot({ path: path.join(shots, `${path.basename(app)}-${id.replace(":", "-")}.png`) });
    if (shot.length < 6000) bad.push(`${id} drew a blank page (${shot.length} bytes of screenshot)`);
    const sum = crypto.createHash("sha256").update(shot).digest("hex");
    if (seen.has(sum)) bad.push(`${id} draws exactly what ${seen.get(sum)} draws`);
    seen.set(sum, id);
    if (controls[id]) {
      const why = await controlsDrawn(page, controls[id]);
      if (why) bad.push(`${id} drew no controls: ${why}`);
    }
  } catch (e) { bad.push(`${id} did not open: ${e.message.split("\n")[0]}`); }
  await page.close();
}

// the fleet's emoji font is fetched, not in the dist: EmojiFallback's two probe addresses draw an emoji and a code point no font has, and
// the two must differ (equal = the emoji is the missing-glyph box)
try {
  const glyph = {};
  for (const id of ["__emoji", "__box"]) {
    const page = await context.newPage();
    await page.goto(`${BASE}#${id}`);
    await page.waitForFunction((h) => document.body.dataset.fleetReady === h, id, { timeout: 90000 });
    await page.waitForTimeout(2500);
    glyph[id] = await page.screenshot({ path: path.join(shots, `${path.basename(app)}-${id}.png`) });
    await page.close();
  }
  if (glyph.__emoji.equals(glyph.__box)) bad.push("an emoji draws as a missing-glyph box: the fleet's emoji font did not load");
} catch (e) { bad.push(`the emoji probe did not open: ${e.message.split("\n")[0]}`); }

await browser.close();
for (const b of bad) console.log("FAIL " + b);
for (const id of Object.keys(controls)) if (!pages.includes(id)) bad.push(`web.walk_controls names ${id}, which is no page`);
console.log(`web walk of ${path.basename(app)}: ${pages.length} page(s), ${seen.size} distinct, ${bad.length} failure(s); shots in ${shots}`);
process.exit(bad.length || !pages.length ? 1 : 0);
