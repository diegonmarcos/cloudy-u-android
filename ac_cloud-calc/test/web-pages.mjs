// #2463 headless walk of the built page (Playwright, run by test-calc-web.sh): every page and mode of build.json opens through its
// address (#<page>/<mode>), the bottom bar reaches every section by clicking, no console error appears, and each page is screenshotted.
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import { serveFleetFont } from "../../ab_cloud-libs-shared/web-host/walk-fonts.mjs";

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_PATH || "playwright");
const app = path.join(path.dirname(fileURLToPath(import.meta.url)), "..");
const dist = process.env.CLOUD_WEB_DIST;
const shots = path.join(process.env.RUNNER_TEMP || os.tmpdir(), "web-shots");
fs.mkdirSync(shots, { recursive: true });
const ui = JSON.parse(fs.readFileSync(path.join(app, "build.json"), "utf8")).ui;
// the ported modes, by kind: the controls each must draw (LocalControlProbe), in place of the listing of the APK screen's texts
const CONTROLS = {
  sheet: ["sheet_root", "sheet_grid", "sheet_name_box", "sheet_edit_bar", "sheet_commit", "sheet_tabs", "sheet_add_tab", "sheet_undo", "sheet_redo", "sheet_extend",
    ...["file", "cut", "copy", "paste", "clear", "insrow", "delrow", "inscol", "delcol", "format", "tabmenu"].map((a) => `sheet_action_${a}`)],
  exchange: ["ex_source_card", "ex_source_code", "ex_amount", "ex_add", "ex_refresh", "ex_updated", "ex_clear", "ex_mid_market", "ex_info", "ex_target_USD", "ex_target_EUR", "ex_target_GBP", "ex_target_BRL"],
  expression: ["calc_pad", "calc_input"],
  converter: ["calc_input", "calc_convert_swap"],
  catalog: ["calc_catalog"],
  base_converter: ["calc_base"],
  history: ["calc_history_list"],
  home: ["calc_home"],
  calc_rounding: ["calc_round_page"],
  plot: ["calc_input"],
  form: ["calc_forms"],
  data_converter: ["calc_input"],
  nutrition: ["calc_input"],
  meter: ["calc_result"],
  sound_events: ["sound_listen"],
  sound_history: ["sound_run"],
  sound_generator: ["sound_play"],
  // #2490 the shared World clock page (libs:clock-tools) with its map and globe
  worldclock: ["calc_world_clock"],
  recorder: ["recorder_record", "recorder_elapsed"],
  tracker_link: ["tracker_missing"],
  ruler: ["ruler_canvas"],
  protractor: ["protractor_canvas", "protractor_angle"],
  lfrfid: ["lfrfid_page"],
  ...Object.fromEntries(["sensor_group", "sensor_all", "sensor_compass", "sensor_seismo", "sensor_metal"].map((k) => [k, ["sensor_page"]])),
  // the fleet's shared Configs pages
  fleet_general: ["calc_fleet_general"],
  fleet_about: ["calc_fleet_about"],
  // nothing a browser can do: the one "needs the phone" drawing, never the listing
  ...Object.fromEntries(["bluetooth", "nfc", "wifi", "tools_sensors", "fleet_perms", "fleet_notifications", "fleet_logcat", "fleet_xray", "fleet_remote"].map((k) => [k, ["platform_unavailable"]])),
};
const kindOf = Object.fromEntries(ui.modes.map((m) => [m.id, m.kind]));
const pages = ui.sections.flatMap((s) => s.pages.map((p) => ({ tab: p.id, section: s.id, modes: ui.modes.filter((m) => m.tab === p.id).map((m) => m.id) })));
const TYPES = { ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".ttf": "font/ttf", ".json": "application/json" };
const BASE = "http://calc.test/";
const bad = [];
const requested = [];

const browser = await chromium.launch({ args: ["--use-gl=swiftshader", "--enable-unsafe-swiftshader"] });
const context = await browser.newContext({ viewport: { width: 412, height: 915 } });
await context.route("**/*", (route) => {
  const url = new URL(route.request().url());
  // Exchange's declared web feed, answered here: the walk reads no network
  if (url.host === "api.frankfurter.dev") return route.fulfill({ status: 200, contentType: "application/json", headers: { "access-control-allow-origin": "*" }, body: JSON.stringify({ base: "EUR", rates: { USD: 1.1, GBP: 0.85, BRL: 6.2, INR: 92 } }) });
  // the holiday rules Date & Time reads at run time: the served file of this repository
  if (url.host === "raw.githubusercontent.com") return route.fulfill({ status: 200, contentType: "application/json", headers: { "access-control-allow-origin": "*" }, body: fs.readFileSync(path.join(app, "..", url.pathname.split("/main/")[1]), "utf8") });
  // Configs > About's release notes: GitHub's public commit list
  if (url.host === "api.github.com" && url.pathname.endsWith("/commits")) return route.fulfill({ status: 200, contentType: "application/json", headers: { "access-control-allow-origin": "*" }, body: JSON.stringify([{ sha: "0".repeat(40), commit: { message: "walk", committer: { date: "2026-01-01T00:00:00Z" } } }]) });
  if (!url.href.startsWith(BASE)) return route.abort();
  if (url.pathname === "/favicon.ico") return route.fulfill({ status: 204 });
  const file = path.join(dist, decodeURIComponent(url.pathname === "/" ? "/index.html" : url.pathname));
  requested.push(url.pathname);
  if (!fs.existsSync(file)) return route.fulfill({ status: 404, body: "not in the dist" });
  return route.fulfill({ status: 200, contentType: TYPES[path.extname(file)] || "application/octet-stream", body: fs.readFileSync(file) });
});
await serveFleetFont(context);
const page = await context.newPage();
let at = "load";
// printed the moment they happen as well as counted: a page that died can end this walk before the list at the foot is reached
const failed = (line) => { bad.push(line); console.log("ERR " + line); };
page.on("console", (m) => { if (m.type() === "error") failed(`console error at ${at}: ${m.text()}`); });
page.on("pageerror", (e) => failed(`page error at ${at}: ${e.message}\n${e.stack || ""}`));

const shown = () => page.evaluate(() => document.body.dataset.calcPage || "");
const open = async (to) => {
  at = to;
  // through the empty address: a click moves the app without moving the address, so the same hash must fire again
  await page.evaluate((h) => { location.hash = ""; location.hash = h; }, to);
  await page.waitForFunction((h) => document.body.dataset.calcPage === h, to, { timeout: 20000 });
};

await page.goto(BASE);
await page.waitForFunction(() => document.body.dataset.calcPage, null, { timeout: 90000 });
let opened = 0;
const checked = new Set();
for (const p of pages) {
  if (!p.modes.length) { bad.push(`page ${p.tab} declares no mode`); continue; }
  for (const mode of p.modes) {
    try {
      await open(`${p.tab}/${mode}`);
      await page.waitForTimeout(150);
      if (mode === p.modes[0]) { await page.waitForTimeout(600); await page.screenshot({ path: path.join(shots, `${p.section}-${p.tab}.png`) }); }
      opened++;
      const want = CONTROLS[kindOf[mode]];
      if (want) {
        await page.waitForFunction((w) => { const have = (document.body.dataset.calcControls || "").split(" "); return w.every((t) => have.includes(t)) && !have.includes("web_text_dump"); }, want, { timeout: 10000 })
          .catch(async () => bad.push(`${p.tab}/${mode} lacks its controls; drawn: ${await page.evaluate(() => document.body.dataset.calcControls)}`));
        checked.add(kindOf[mode]);
      }
    } catch (e) {
      failed(`${p.tab}/${mode} did not open (shows ${await shown()})`);
      await page.screenshot({ path: path.join(shots, `failed-${p.tab}-${mode}.png`) }).catch(() => {});
    }
  }
}

// the bottom bar: from a calculator page, click along the foot of the window until every section of ui.bottom_nav has been reached
const home = pages.find((p) => p.section === ui.bottom_nav[0]);
const start = `${home.tab}/${home.modes[0]}`;
const reached = new Set([home.section]);
try { for (const up of [36, 24, 48, 60]) {
  for (let x = 16; x < 412 && reached.size < ui.bottom_nav.length; x += 20) {
    await open(start);
    await page.mouse.click(x, 915 - up);
    await page.waitForTimeout(250);
    const tab = (await shown()).split("/")[0];
    const section = pages.find((p) => p.tab === tab)?.section;
    if (ui.bottom_nav.includes(section)) reached.add(section);
  }
} } catch (e) { failed(`the bottom-bar walk stopped: ${e.message}`); }
// the World clock's Earth is the last item of its lazy list: composed, and so loaded, only once scrolled to. Done after the bar walk,
// because scrolling down collapses the bars it clicks
const clock = ui.modes.find((m) => m.kind === "worldclock");
try {
  await open(`${clock.tab}/${clock.id}`);
  await page.mouse.move(206, 600);
  for (let i = 0; i < 20 && !requested.some((r) => r.endsWith("earth-night.jpg")); i++) { await page.mouse.wheel(0, 800); await page.waitForTimeout(250); }
} catch (e) { failed(`${clock.tab}/${clock.id} could not be scrolled: ${e.message}`); }
for (const s of ui.bottom_nav) if (!reached.has(s)) bad.push(`the bottom bar never opened section ${s}`);
for (const kind of Object.keys(CONTROLS)) if (!checked.has(kind)) bad.push(`no mode of the ported kind ${kind} was checked`);
if (!requested.some((r) => r.endsWith(".ttf"))) bad.push("the bundled math font was never loaded");
for (const asset of ["earth-day.jpg", "earth-night.jpg", "zone-coords.tsv"]) if (!requested.some((r) => r.endsWith(asset))) bad.push(`the World clock never loaded ${asset}`);

await browser.close();
for (const b of bad) console.log("FAIL " + b);
console.log(`web pages: ${pages.length} page(s), ${opened} mode(s) opened, ${reached.size}/${ui.bottom_nav.length} sections by the bar, ${bad.length} failure(s); shots in ${shots}`);
process.exit(bad.length ? 1 : 0);
