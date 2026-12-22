#!/usr/bin/env bash
# #1980 monthly re-probe of the thumbnails the mySocials page data declares dead (thumb_status "dead-*"). The LIVE data files of the page are read
# (every data-*.json.js the portfolio and the Facebook page load); each declared-dead thumbnail is requested: one that answers 200 is ALIVE AGAIN and the
# declaration must be removed from the data (exit 1, naming file, title and url); one that still fails stays declared. A probe that cannot reach the
# host at all is reported as inconclusive (exit 2), never as dead or alive.
set -u
BASE="${MYSOCIALS_BASE:-https://diegonmarcos.github.io/mySocials}"
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
files="$(curl -fsS -m 30 "$BASE/facebook-diegonmarcos.html" | grep -o 'src="data-[A-Za-z0-9_.-]*\.json\.js"' | sed 's/src="//; s/"$//' | sort -u)"
[ -n "$files" ] || { echo "INCONCLUSIVE: no data files found at $BASE"; exit 2; }
for f in $files; do curl -fsS -m 60 "$BASE/$f" -o "$W/$f" || echo "warn: $f not readable"; done
node - "$W" <<'JS' > "$W/dead.tsv"
const fs = require("fs"), vm = require("vm"), path = require("path");
const dir = process.argv[2];
for (const f of fs.readdirSync(dir).filter((n) => n.endsWith(".json.js"))) {
  const ctx = { globalThis: null }; ctx.globalThis = ctx; ctx.window = ctx;
  try { vm.runInNewContext(fs.readFileSync(path.join(dir, f), "utf8"), ctx); } catch (e) { continue; }
  const walk = (o, d) => { if (!o || typeof o !== "object" || d > 12) return;
    if (typeof o.thumb_status === "string" && o.thumb_status.indexOf("dead") === 0 && o.thumbnail) console.log([f, o.title || "", o.thumbnail, o.thumb_checked || ""].join("\t"));
    for (const k in o) walk(o[k], d + 1); };
  walk(ctx.PORTAL_DATA, 0);
}
JS
n=0; alive=0; unreachable=0
while IFS=$'\t' read -r f title url checked; do
  [ -n "$url" ] || continue
  n=$((n + 1))
  code="$(curl -s -o /dev/null -m 30 -w '%{http_code}' "$url" || true)"
  case "$code" in
    200) alive=$((alive + 1)); echo "ALIVE AGAIN: $f '$title' $url answers 200 (declared dead-* on ${checked:-?}): remove its thumb_status/thumb_checked in the youtube data" ;;
    000) unreachable=$((unreachable + 1)); echo "inconclusive: $url not reachable from here" ;;
    *) echo "still dead ($code): $f '$title'" ;;
  esac
done < "$W/dead.tsv"
echo "declared-dead thumbnails probed: $n, alive again: $alive, unreachable: $unreachable"
[ "$alive" = 0 ] || exit 1
[ "$unreachable" = 0 ] || exit 2
exit 0
