// #2489 the fleet's emoji font is fetched, not in any dist: EmojiFallback reads it from this public repo. An app's own walk (test/web-pages.mjs)
// answers it from the checkout, as web-walk.mjs does; call this after the walk's own context.route, so that this route is asked first.
import fs from "node:fs";

const FONT_URL = "https://raw.githubusercontent.com/diegonmarcos/cloudy-u-android/main/ab_cloud-libs-shared/web-host/fonts/NotoEmoji.ttf";

export const serveFleetFont = (context) => context.route(FONT_URL, (route) => route.fulfill({
  status: 200, contentType: "font/ttf", headers: { "access-control-allow-origin": "*" }, body: fs.readFileSync(new URL("fonts/NotoEmoji.ttf", import.meta.url)),
}));
