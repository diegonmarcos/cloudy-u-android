#!/usr/bin/env bash
# Cloud News Media feed. Holds, statically (no network, no device):
#  1. the node suite passes under three time zones (relative times and dates): tests/media-core.test.js, which parses the yt: namespace
#     fixture videos.xml, resolves a handle, orders the feed, maps videos to cards, builds the embed URL and FAILS an empty feed with valid sources;
#  2. data/media.json declares the channels, the chips and the cache / auto-refresh rules the page reads;
#  3. the app wires it: both hosts implement what the Media tab calls, no JavaScript bridge is left but the player's, the player is
#     the official nocookie embed in MainActivity's overlay, rotation does not recreate the activity;
#  4. the battery rules hold: no timers in the Media UI, no sp literal, the fetch door allows only YouTube feeds, pages and the Data API.
# Usage: ./test-media-feed.sh
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
A="$APP/tests/page"; K="$APP/app/src/main/java/com/diegonmarcos/cloudnews"
C="$APP/app/src/commonMain/kotlin/com/diegonmarcos/cloudnews"
PASS=0; FAIL=0
ok()  { PASS=$((PASS + 1)); echo "PASS  $1"; }
bad() { FAIL=$((FAIL + 1)); echo "FAIL  $1"; }

for tz in Europe/Berlin America/Los_Angeles Asia/Tokyo; do
  if out="$(cd "$APP" && TZ="$tz" node tests/media-core.test.js 2>&1)"; then ok "media-core.test.js under $tz ($out)"; else bad "media-core.test.js under $tz"; echo "$out" | head -20; fi
done

D="$APP/data/media.json"
jq -e . "$D" >/dev/null 2>&1 && ok "media.json is valid JSON" || { bad "media.json is not valid JSON"; exit 1; }
[ "$(jq '([.channels[] | select((.channel_id // .playlist_id // .handle) != null)] | length) == (.channels | length)' "$D")" = "true" ] && ok "every channel has a channel_id, playlist_id or handle" || bad "a channel has no source id"
[ "$(jq '[.channels[].id] | length == (unique | length)' "$D")" = "true" ] && ok "one row per channel" || bad "channel ids repeat"
[ "$(jq -r '.chips | join(",")' "$D")" = "all,shorts,live,category,channel" ] && ok "chips: all, shorts, live, category, channel" || bad "chips order"
[ "$(jq -r '.feed.auto_refresh.require_unmetered_network' "$D")" = "true" ] && ok "automatic refresh needs an unmetered network" || bad "automatic refresh gate"

for m in config fetch hasKey resumeSec play playerMode; do
  grep -q "override .*fun $m(" "$K/AndroidNewsHost.kt" && grep -q "override .*fun $m(" "$C/BrowserHost.kt" && ok "host method $m is implemented on the phone and the page" || bad "host method $m is implemented on the phone and the page"
done
grep -q '"setKey" -> media.setKey' "$K/AndroidNewsHost.kt" && grep -q 'fun setKey(' "$K/MediaBridge.kt" && ok "the optional key is stored natively" || bad "the optional key is stored natively"
[ "$(grep -l '@JavascriptInterface' "$K"/*.kt | xargs -n1 basename | tr '\n' ' ')" = "MediaPlayerOverlay.kt " ] && ok "the only JavaScript bridge left is the player's position sink" || bad "a JavaScript bridge came back"
grep -q 'https://www.youtube-nocookie.com/embed/' "$K/MediaPlayerOverlay.kt" && grep -q 'youtube-nocookie.com/embed/' "$C/MediaData.kt" && ok "the player and the URL builder use the official nocookie embed" || bad "embed host"
grep -q 'android:configChanges="[^"]*orientation' "$APP/app/src/main/AndroidManifest.xml" && ok "rotation does not recreate the activity (fullscreen keeps playing)" || bad "configChanges"

grep -qE 'delay\(|while \(true\)|withFrame' "$C/MediaScreen.kt" && bad "the Media UI has a timer loop" || ok "no polling loop in the Media UI"
grep -E '[0-9]\s*sp\b|\.sp\b' "$K"/Media*.kt "$A/media-ui.js" "$A/media-core.js" >/dev/null 2>&1 && bad "an sp literal in the Media code" || ok "no sp literal in the Media code"
hosts="$(grep -oE 'u\.host (in|==) [A-Za-z_"./]+' "$K/MediaFetcher.kt" | tr '\n' ' ')"
case "$hosts" in *YT_HOSTS*'www.googleapis.com'*) ok "the fetch door names YouTube and the Data API only";; *) bad "fetch door hosts: $hosts";; esac
grep -q 'autoAllowed' "$K/MediaFetcher.kt" && grep -q 'NET_CAPABILITY_NOT_METERED' "$K/MediaBridge.kt" && ok "the automatic refresh is gated (unmetered, charging when asked)" || bad "auto gate"

echo; echo "$PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
