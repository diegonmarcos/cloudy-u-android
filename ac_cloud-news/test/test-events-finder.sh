#!/usr/bin/env bash
# #1465 Cloud News Events finder. Holds, statically (no network, no device):
#  1. the node suites pass under three time zones (date ranges are local-time maths): events-core (filters, When ranges, city search,
#     request building, robots.txt, prefs, month grid, the source parsers against tests/fixtures/, runFinder), plus the swipe and
#     event-date suites the Events tab shares code with;
#  2. data/event-finder.json declares what the owner asked for (the 8 categories, the 5 When rules, the 3 views, one row per
#     ticketer with its fetch kind / hosts / terms / cache, a ticketer from each of Eventim, RA, Ticketmaster, Dice, Eventbrite);
#  3. the app wires it: it ships no page, both hosts implement what the shared tabs call, and every engine door the phone's host
#     calls exists in NewsBridge.kt. The node suites run over the frozen page (tests/page), the parity oracle of the Kotlin port.
# Usage: ./test-events-finder.sh
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS + 1)); echo "PASS  $1"; }
bad() { FAIL=$((FAIL + 1)); echo "FAIL  $1"; }

for tz in Europe/Berlin America/Los_Angeles Asia/Tokyo; do
  for t in events-core swipe eventdate sources-decl; do
    if out="$(cd "$APP" && TZ="$tz" node "tests/$t.test.js" 2>&1)"; then ok "$t.test.js under $tz"; else bad "$t.test.js under $tz"; echo "$out" | head -20; fi
  done
done

D="$APP/data/event-finder.json"
jq -e . "$D" >/dev/null 2>&1 && ok "event-finder.json is valid JSON" || { bad "event-finder.json is not valid JSON"; exit 1; }
[ "$(jq -r '[.categories[].id] | join(",")' "$D")" = "all,sports,raves,art,music,theatre,food,other" ] && ok "categories" || bad "categories"
[ "$(jq -r '[.when[].rule] | join(",")' "$D")" = "today,week,weekend,month,custom" ] && ok "when rules" || bad "when rules"
[ "$(jq -r '[.views[].id] | join(",")' "$D")" = "calendar,list,cards" ] && ok "views" || bad "views"
for id in eventim ra ticketmaster dice eventbrite; do
  jq -e --arg id "$id" '.ticketers[] | select(.id == $id) | .fetch.kind and .terms_url and (.cache_hours > 0)' "$D" >/dev/null 2>&1 && ok "ticketer $id declared" || bad "ticketer $id declared"
done
[ "$(jq '[.ticketers[].id] | length == (unique | length)' "$D")" = "true" ] && ok "one row per ticketer" || bad "ticketer ids repeat"

A="$APP/app/src/main/assets"; K="$APP/app/src/main/java/com/diegonmarcos/cloudnews"
C="$APP/app/src/commonMain/kotlin/com/diegonmarcos/cloudnews"
[ "$(ls "$A" | tr '\n' ' ')" = "migrate.html " ] && ok "the APK ships no page, only the storage migration's" || bad "the APK ships no page, only the storage migration's: $(ls "$A" | tr '\n' ' ')"
for m in eventConfig eventFetch hasEventKey sourceDecl apifyRun configure; do
  grep -q "override .*fun $m(" "$K/AndroidNewsHost.kt" && grep -q "override .*fun $m(" "$C/BrowserHost.kt" && ok "host method $m is implemented on the phone and the page" || bad "host method $m is implemented on the phone and the page"
done
# #1470 the declaration: baked, read through the host, and every Apify call goes through the declared-source runner
for m in eventFinder eventFetchNow eventHasKey sourceDecl apifyConfig apifySetBackend apifySetSelfUrl apifySetToken apifyNow; do
  grep -q "bridge\.$m(" "$K/AndroidNewsHost.kt" && grep -q "fun $m(" "$K/NewsBridge.kt" && ok "engine door $m is called and implemented" || bad "engine door $m is called and implemented"
done
grep -q 'SOURCE_DECL_B64' "$APP/app/build.gradle" && ok "build.gradle bakes the source declaration" || bad "build.gradle bakes the source declaration"
S="$APP/data/source-decl.json"
[ "$(jq -r '.apify.default_backend' "$S")" = "cloud" ] && ok "default Apify backend is Apify Cloud" || bad "default Apify backend is Apify Cloud"
[ "$(jq -r '[.apify.backends[].id] | join(",")' "$S")" = "cloud,selfhosted,cloudflare,phone,headless" ] && ok "backends cloud, selfhosted, cloudflare, phone, headless" || bad "backends cloud, selfhosted, cloudflare, phone, headless"
[ "$(jq '[.sources[] | select(.area == "events" and .method == "apify")] | length' "$S")" = "6" ] && ok "events ticketers are Apify-method" || bad "events ticketers are Apify-method"
[ "$(jq -r '[.sources[] | select(.id == "youtube")][0].method' "$S")" = "direct" ] && ok "YouTube is Direct" || bad "YouTube is Direct"
BN="$APP/build.json"
[ "$(jq -r '[.ui.sections[] | select(.id == "configs") | .pages[].id] | join("|")' "$BN")" = "media|events|news|apify|general|perms|about" ] && ok "Configs tabs: Media|Events|News|Apify|General|Perms|About" || bad "Configs tabs order"
[ "$(jq -r '.ui.sections[] | select(.id == "feed") | .label' "$BN")" = "News" ] && ok "bottom nav item feed is labelled News" || bad "bottom nav item feed is labelled News"
grep -q 'EVENT_FINDER_B64' "$APP/app/build.gradle" && ok "build.gradle bakes the finder data" || bad "build.gradle bakes the finder data"

echo; echo "$PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
