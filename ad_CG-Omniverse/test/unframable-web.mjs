// A framable world stays framed; an unframable one takes the same tab there and Back returns to Galaxy. The mutant plants a
// refusal on the framable world's headers, which must flip it to navigating. No network: every request is answered here.
import fs from "node:fs";
import path from "node:path";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";

const { chromium } = createRequire(import.meta.url)(process.env.PLAYWRIGHT_PATH || "playwright");
const app = path.join(path.dirname(fileURLToPath(import.meta.url)), "..");
const dist = process.env.CLOUD_WEB_DIST;
const BASE = "https://fleet.test/";
const FRAMABLE = "https://orion.adrianred.com/", UNFRAMABLE = "https://floor796.com/";
const TYPES = { ".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".json": "application/json" };
const cors = { "access-control-allow-origin": "*" };
const browser = await chromium.launch({ args: ["--use-gl=swiftshader", "--enable-unsafe-swiftshader"] });
const bad = [];

async function open(world, planted) {
  const context = await browser.newContext({ viewport: { width: 412, height: 915 } });
  await context.route("**/*", (route) => {
    const url = new URL(route.request().url());
    if (url.href.startsWith(BASE)) {
      const file = path.join(dist, url.pathname === "/" ? "index.html" : decodeURIComponent(url.pathname));
      if (!fs.existsSync(file)) return route.fulfill({ status: 404 });
      return route.fulfill({ status: 200, contentType: TYPES[path.extname(file)] || "application/octet-stream", body: fs.readFileSync(file) });
    }
    if (url.pathname === "/diegonmarcos/CG-galaxy/main/worlds.json")
      return route.fulfill({ status: 200, headers: cors, contentType: "application/json", body: fs.readFileSync(path.join(app, "test/fixtures/worlds.json")) });
    const headers = planted && url.href === FRAMABLE ? { ...cors, "x-frame-options": "DENY", "access-control-expose-headers": "x-frame-options" } : cors;
    return route.fulfill({ status: 200, headers, contentType: "text/html", body: "<title>world</title>" });
  });
  // the saved tabs (Tabs.encode), as a user who has [world] open and selected
  await context.addInitScript((w) => { if (location.host === "fleet.test") localStorage.setItem("worlds/galaxy.tabs", `${w}|${w}`); }, world);
  const page = await context.newPage();
  await page.goto(`${BASE}#galaxy`);
  return { context, page };
}

const at = (page, url) => page.waitForURL(url, { timeout: 90000 });
const framed = (page, url) => page.locator(`iframe[src^="${url.replace(/\/$/, "")}"]`).waitFor({ state: "attached", timeout: 90000 });

async function check(name, world, planted, run) {
  const { context, page } = await open(world, planted);
  try {
    await run(page);
    if (context.pages().length !== 1) throw new Error("a second window was opened");
  } catch (e) { bad.push(`${name}: ${e.message.split("\n")[0]}`); }
  await context.close();
}

await check("framable stays framed", "cyber-city-orion", false, async (page) => {
  await framed(page, FRAMABLE);
  await page.waitForTimeout(5000);
  if (!page.url().startsWith(BASE)) throw new Error(`left for ${page.url()}`);
});

await check("unframable navigates, Back returns", "floor796", false, async (page) => {
  await at(page, UNFRAMABLE);
  await page.goBack();
  await page.waitForFunction(() => document.body.dataset.fleetReady === "galaxy", null, { timeout: 90000 });
  await page.waitForTimeout(5000);
  if (page.url() !== `${BASE}#galaxy`) throw new Error(`Back did not stay in Galaxy: ${page.url()}`);
  if (await page.locator(`iframe[src*="floor796"]`).count()) throw new Error("the refused site was framed");
});

await check("mutant: a refusing header flips the framable world", "cyber-city-orion", true, (page) => at(page, FRAMABLE));

await browser.close();
for (const b of bad) console.log("FAIL " + b);
console.log(`unframable walk: ${bad.length} failure(s)`);
process.exit(bad.length ? 1 : 0);
