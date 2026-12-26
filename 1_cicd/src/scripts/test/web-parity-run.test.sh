#!/usr/bin/env bash
# web-parity-run.test (#2216 G1 G3 G4): the runtime parity comparison (cloud-android-web-parity-run.py compare) is green on two equal halves and red,
# naming the rule, on each way the wasm can stop being the same app as the APK; the declared differences pass only when they are real.
# Needs numpy and Pillow (the parity job installs the same pins: numpy 2.5.5, Pillow 12.3.0, wheels only).
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
RUN="$ROOT/1_cicd/src/scripts/cloud-android-web-parity-run.py"
PY="${PARITY_PYTHON:-python3}"
export PYTHONDONTWRITEBYTECODE=1
F=0; ok(){ printf 'ok     %s\n' "$1"; }; bad(){ printf 'FAIL   %s\n' "$1"; F=$((F+1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT; T="$W/t"; A="$W/android"; B="$W/wasm"; R="$W/report"

# a repo root with one shared app: section `shop` (home, list, a menu with deep, an action), section `search` (no pages), page `radio` declared unavailable
stage() {
  rm -rf "$T" "$A" "$B" "$R"; mkdir -p "$T/1_cicd" "$T/ab_cloud-libs-shared" "$T/ac_cloud-fix" "$A" "$B"
  cat > "$T/ac_cloud-fix/build.json" <<'EOF'
{"name":"cloud-fix","ui":{"sections":[{"id":"shop","pages":[{"id":"home"},{"id":"list"},{"id":"menu","pages":[{"id":"deep"}]},{"id":"go","action":"open"},{"id":"radio"}]},{"id":"search"}]},
 "web":{"kind":"wasm","shared":true,"entry":"com.x.AppRoot","unavailable":[{"page":"radio","seam":"BLUETOOTH","reason":"needs the phone radio"}],
        "private_labels":[{"page":"home","text":"vm-secret-7","web":"VM","reason":"the VM name is fleet-private (G6)"}]}}
EOF
  "$PY" - "$A" "$B" <<'EOF'
import sys, base64, numpy as np
from PIL import Image
a, b = sys.argv[1], sys.argv[2]
def sem(page, extra="", label="VM"):
    return "fleet-parity-semantics/1\npage=%s tag=menu\n  tag=shell\n    text=Title %s\n    tag=row:1 role=button text=%s\n%s" % (page, page, label, extra)
for p in ["home", "list", "deep", "search", "radio"]:
    img = np.zeros((40, 30, 4), np.uint8); img[..., 3] = 255; img[5:15, 5:25, :3] = (200, 120, 40)
    rng = np.random.default_rng(7); img[18:26, 2:28, :3] = rng.integers(0, 256, (8, 26, 3), dtype=np.uint8)    # a line of text
    img[27:39, 2:14, :3] = (60, 200, 90)                                                                       # a row bullet (12 px, as at 2.625)
    Image.fromarray(img, "RGBA").save("%s/%s.png" % (a, p))
    open("%s/%s.rgba" % (b, p), "wb").write(b"30 40 " + base64.b64encode(img.tobytes()))
    open("%s/%s.pages" % (a, p), "w").write(p); open("%s/%s.pages" % (b, p), "w").write(p)
    sa = sem(p, label="vm-secret-7" if p == "home" else "VM")
    sw = sem(p)
    if p == "radio":
        sa = sem(p, "    text=Radio on\n")
        sw = sem(p, "    tag=platform_unavailable text=Unavailable | needs the phone radio\n")
    open("%s/%s.sem" % (a, p), "w").write(sa); open("%s/%s.sem" % (b, p), "w").write(sw)
EOF
}
run() { (cd "$T" && "$PY" "$RUN" compare ac_cloud-fix "$A" "$B" "$R" 2>&1); }
expect() { local out; out="$(run)"; [[ $? -ne 0 && "$out" == *"$1"* ]] && ok "$2" || bad "$2 not caught: $out"; }
img() {  # img PAGE PYTHON-EXPR-ON-x : rewrite the wasm picture of PAGE
  "$PY" - "$B/$1.rgba" "$2" <<'EOF'
import sys, base64, numpy as np
p, expr = sys.argv[1], sys.argv[2]
w, h, d = open(p, "rb").read().split(b" ", 2)
x = np.frombuffer(base64.b64decode(d), np.uint8).reshape(int(h), int(w), 4).copy()
x = eval(expr)
open(p, "wb").write(b"%d %d " % (x.shape[1], x.shape[0]) + base64.b64encode(np.ascontiguousarray(x).tobytes()))
EOF
}

stage; out="$(run)"; [[ $? -eq 0 ]] && ok "two equal halves pass (declared unavailable + private label honoured)" || bad "equal halves are red: $out"
stage; out="$(cd "$T" && "$PY" "$RUN" pages ac_cloud-fix)"; [[ "$out" == $'home\nlist\ndeep\nradio\nsearch' ]] && ok "leaf pages: nested leaves, sections without pages, no action, no menu" || bad "leaf pages wrong: $out"
stage; sed -i 's/"id":"list"/"id":"home"/' "$T/ac_cloud-fix/build.json"; out="$(cd "$T" && "$PY" "$RUN" pages ac_cloud-fix 2>&1)"; [[ $? -ne 0 && "$out" == *"twice"* ]] && ok "a page id declared twice is refused" || bad "duplicate page id passed: $out"
stage; sed -i 's/text=Title list/text=Title lisT/' "$B/list.sem"; expect "G3 ac_cloud-fix/list" "M1 a text differs on the web (G3)"
stage; printf '    tag=extra\n' >> "$B/list.sem"; expect "G3 ac_cloud-fix/list" "M2 an extra node on the web (G3)"
stage; sed -i 's/  tag=shell/  tag=shell role=button/' "$A/deep.sem"; expect "G3 ac_cloud-fix/deep" "M3 a role differs (G3)"
stage; : > "$B/deep.pages"; expect "G1 ac_cloud-fix/deep" "M4 the web router did not mark the page (G1)"
stage; echo home > "$A/list.pages"; expect "G1 ac_cloud-fix/list" "M5 the APK router opened another page (G1)"
stage; rm "$B/search.sem"; expect "G1 ac_cloud-fix/search: the browser run produced no dump" "M6 a page missing from the browser run (G1)"
stage; rm "$A/search.sem"; expect "G1 ac_cloud-fix/search: the Android run produced no dump" "M7 a page missing from the Android run (G1)"
stage; img list 'x if (x.__setitem__((slice(0,4), slice(0,30), slice(0,3)), 255) or True) else x'; expect "G4 ac_cloud-fix/list" "M8 10% of the pixels changed (G4)"
stage; img list 'x if (x.__setitem__((slice(0,1), slice(24,30), slice(0,3)), 255) or True) else x'; out="$(run)"; [[ $? -eq 0 ]] && ok "0.5% changed pixels pass (under 2%)" || bad "0.5% change is red: $out"
stage; img list 'np.roll(x, 1, axis=1)'; out="$(run)"; [[ $? -eq 0 ]] && ok "a one-pixel shift passes (anti-alias neighbourhood)" || bad "1 px shift is red: $out"
stage; img list 'np.roll(x, 2, axis=1)'; out="$(run)"; [[ $? -eq 0 ]] && ok "a 2 px (0.76 dp) glyph-placement shift passes (radius floor(0.8 dp x 2.625))" || bad "2 px shift is red: $out"
stage; img list 'x if (x.__setitem__((slice(18,26), slice(2,28)), np.roll(x[18:26, 2:28], 3, axis=1)) or True) else x'; expect "G4 ac_cloud-fix/list" "M19 a text block shifted by 1 dp (3 px) (G4)"
stage; img list 'x if (x.__setitem__((slice(27,39), slice(2,14), slice(0,3)), 0) or x.__setitem__((slice(25,40), slice(2,3), slice(0,3)), 150) or x.__setitem__((slice(25,40), slice(13,14), slice(0,3)), 150) or x.__setitem__((slice(25,26), slice(2,14), slice(0,3)), 150) or x.__setitem__((slice(39,40), slice(2,14), slice(0,3)), 150) or True) else x'; expect "dp area" "M20 one missing-glyph box in place of a bullet (G4 local)"
stage; img list 'x if (x.__setitem__((slice(5,15), slice(5,25), slice(0,3)), (40, 120, 200)) or True) else x'; expect "G4 ac_cloud-fix/list" "M9 a colour drift of a block (G4)"
stage; img list 'x[:30]'; expect "not the same viewport" "M10 a different viewport (G4)"
stage; sed -i 's/text=Title home/tag=platform_unavailable text=Title home/' "$B/home.sem"; expect "U ac_cloud-fix/home" "M11 an undeclared KitUnavailable on the web (U)"
stage; cp "$A/radio.sem" "$B/radio.sem"; expect "U ac_cloud-fix/radio: declared unavailable on the web, but the page draws no KitUnavailable" "M12 a stale unavailable declaration (U)"
stage; sed -i 's/needs the phone radio/later/' "$B/radio.sem"; expect "does not show the declared reason" "M13 the pane without the declared reason (U)"
stage; cp "$B/radio.sem" "$A/radio.sem"; expect "the APK draws KitUnavailable too" "M14 unavailable on both is not a web difference (U)"
stage; sed -i 's/vm-secret-7/VM/' "$A/home.sem"; expect "G6 ac_cloud-fix/home" "M15 a stale private label (G6)"
stage; sed -i 's/text=VM/text=vm-secret-7/' "$B/home.sem"; expect "G6 ac_cloud-fix/home" "M16 the private value reached the public page (G6)"
stage; sed -i 's/"web":"VM",//' "$T/ac_cloud-fix/build.json"; expect "has no web" "M17 a private label without what the page shows instead"
stage; sed -i 's/fleet-parity-semantics\/1/other/' "$B/home.sem"; expect "G3 ac_cloud-fix/home: the wasm dump is not" "M18 a dump of another format (G3)"

# ── #2351 partial mode: home and list are on the web, deep radio search are on the APK only ──
stage_partial() {
  stage
  sed -i 's/"shared":true,/"shared":true,"partial":true,"screens_on_web":["home","list"],/' "$T/ac_cloud-fix/build.json"
  mkdir -p "$T/1_cicd/src/data"; echo '{"apps":{"ac_cloud-fix":["deep","radio","search"]}}' > "$T/1_cicd/src/data/web-partial-baseline.json"
  local p
  for p in deep radio search; do
    rm "$A/$p.sem" "$A/$p.pages" "$A/$p.png" "$B/$p.rgba" "$B/$p.pages"
    printf 'fleet-parity-semantics/1\ntag=web_nav_shop\ntag=web_apk_only\n  text=%s: on the APK only\n' "$p" > "$B/$p.sem"
  done
}
stage_partial; out="$(run)"; [[ $? -eq 0 && "$out" == *"2 page(s), 3 on the APK only, 0 violation"* ]] && ok "partial: listed pages compared, the others shown as on the APK only" || bad "partial is red: $out"
stage_partial; sed -i '/role=button/d' "$B/list.sem"; expect "G3 ac_cloud-fix/list" "P1 a listed page missing a field"
stage_partial; rm "$B/home.sem"; expect "G1 ac_cloud-fix/home: the browser run produced no dump" "P2 a listed page missing from the browser run"
stage_partial; sed -i 's/tag=web_apk_only/tag=other/' "$B/deep.sem"; expect "G1 ac_cloud-fix/deep: a page not on the web" "P3 an unlisted page with no APK-only state"
stage_partial; sed -i 's/text=deep:/text=radio:/' "$B/deep.sem"; expect "G1 ac_cloud-fix/deep: a page not on the web" "P4 the APK-only pane naming another page"
stage_partial; rm "$B/search.sem"; expect "G1 ac_cloud-fix/search: a page not on the web" "P5 an unlisted page the browser never drew"
stage_partial; sed -i 's/"deep",//' "$T/1_cicd/src/data/web-partial-baseline.json"; expect "M3 ac_cloud-fix/deep" "P6 an unlisted page the baseline does not declare"

stage_partial; sed -i 's|"partial":true,|"partial":true,"apk_link":"c3://{page}",|' "$T/ac_cloud-fix/build.json"; expect "draws no link" "P7 a declared apk_link with no link in the pane"
stage_partial; sed -i 's|"partial":true,|"partial":true,"apk_link":"c3://{page}",|' "$T/ac_cloud-fix/build.json"; for p in deep radio search; do printf '    tag=web_apk_link role=button text=open in the app\n' >> "$B/$p.sem"; done; out="$(run)"; [[ $? -eq 0 ]] && ok "P8 a declared apk_link drawn in every pane passes" || bad "apk_link drawn is red: $out"
# search is not on the web: declared as missing in the baseline and shown as on the APK only, with no Android dump and no picture to compare
partial() {
  sed -i 's/"shared":true,/"shared":true,"partial":true,"screens_on_web":["home","list","deep","radio"],/' "$T/ac_cloud-fix/build.json"
  mkdir -p "$T/1_cicd/src/data"; echo '{"apps":{"ac_cloud-fix":["search"]}}' > "$T/1_cicd/src/data/web-partial-baseline.json"
  rm "$A/search.sem" "$B/search.sem"
  printf 'fleet-parity-semantics/1\ntag=web_nav_shop\ntag=web_apk_only\n  text=search: on the APK only\n' > "$B/search.sem"
}
stage; partial; out="$(run)"; [[ $? -eq 0 ]] && ok "partial: a page that is not on the web is not compared" || bad "partial: the unlisted page is compared: $out"
stage; partial; rm "$B/search.sem"; expect "G1 ac_cloud-fix/search: a page not on the web" "M22 partial: the unlisted page without its APK-only state"
stage; partial; rm "$A/list.sem"; expect "G1 ac_cloud-fix/list: the Android run produced no dump" "M21 partial: a listed screen missing from the Android run (G1)"

echo; [ "$F" -eq 0 ] && echo "== RESULT(#2216 runtime parity compare): held ==" || { echo "== RESULT(#2216 runtime parity compare): $F FAILED =="; exit 1; }
