#!/bin/sh
# test-media-center-kotlin.sh — the move to Kotlin (#2526, owner-directed) holds its two rules.
#
# This replaces test-media-center-no-kotlin.sh ("Rust and web only"). The app is being rebuilt as Kotlin Multiplatform in app/
# and Tauri (src-tauri/ + web/) keeps shipping until it is retired in phase 4. So:
#   1. wasm-pure   Kotlin lives in app/src/<source set>; src/commonMain (what the web build compiles) names no Android and no JVM.
#   2. no early retirement   src-tauri/, web/ and build.json::tauri stay until build.json::migration says phase 4 AND parity
#                  "green", naming a parity test that exists.
#   3. while src-tauri/ is there, its only Kotlin is still the declared glue (build.json::tauri.glue, sha256-pinned; names
#                  in tauri.generated_kotlin are accepted only untracked; only tauri.build_scripts may be *.gradle.kts).
#   4. the Kotlin app takes libs:torrent's engine only, never its public indexers (TorrentSearch).
#
#   sh test-media-center-kotlin.sh          the guard, then every mutation below
#   sh test-media-center-kotlin.sh check    the guard alone (build.sh runs it before and after the gradle build)
set -eu

HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"

guard() {
  python3 - "$1" <<'PY'
import hashlib, json, os, re, subprocess, sys

app = sys.argv[1]
bj = json.load(open(os.path.join(app, "build.json")))
migration = bj.get("migration") or {}
has_tauri = os.path.isdir(os.path.join(app, "src-tauri"))
retirable = (migration.get("phase") == 4 and migration.get("parity") == "green"
             and os.path.isfile(os.path.join(app, migration.get("parity_test") or "-")))
tauri = bj.get("tauri") or {}
glue = {k: v for k, v in (tauri.get("glue") or {}).items() if not k.startswith("_")} if has_tauri else {}
gen = tauri.get("generated_kotlin") or {"dir": "-", "files": []}
gen_dir, gen_names = gen["dir"], set(gen["files"])
scripts = set(tauri.get("build_scripts") or [])
KMP = re.compile(r"^app/src/(commonMain|commonTest|androidMain|wasmJsMain|main|test)/.+\.kt$")
# comments and string literals are not code
NOISE = re.compile(r'"(?:\\.|[^"\\\n])*"|//[^\n]*|/\*.*?\*/', re.S)
IMPURE = re.compile(r"\bandroid\.|\bandroidx\.(?!compose)|\bjavax?\.[a-z]|\borg\.json\b|\bBuildConfig\b|\bMath\.")
SKIP = {".git", "target", "build", ".gradle", "dist", "node_modules"}

def tracked(rel):
    r = subprocess.run(["git", "-C", app, "ls-files", "--error-unmatch", rel],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return r.returncode == 0

errors, seen = [], set()
if not retirable:
    for rel in ("src-tauri/tauri.conf.json", "web/index.html"):
        if not os.path.isfile(os.path.join(app, rel)):
            errors.append("%s is gone: Tauri is retired only at phase 4 with parity green (build.json::migration)" % rel)
    if "tauri" not in bj:
        errors.append("build.json::tauri is gone: Tauri is retired only at phase 4 with parity green")
for base, dirs, files in os.walk(app):
    dirs[:] = [d for d in dirs if d not in SKIP]
    for name in files:
        rel = os.path.relpath(os.path.join(base, name), app)
        if name.endswith(".gradle.kts"):
            if rel not in scripts:
                errors.append("%s: a gradle Kotlin script build.json::tauri.build_scripts does not declare" % rel)
            continue
        if not name.endswith((".kt", ".java", ".kts")):
            continue
        if KMP.match(rel):
            code = NOISE.sub(" ", open(os.path.join(app, rel), encoding="utf-8").read())
            if rel.startswith("app/src/commonMain/") and IMPURE.search(code):
                errors.append("%s: commonMain is not wasm-pure: %s" % (rel, IMPURE.search(code).group(0)))
            if re.search(r"\bTorrent(Search|Indexers)\b", code):
                errors.append("%s: public torrent indexers; Cloud Media uses only its declared legal sources" % rel)
            continue
        if rel in glue:
            seen.add(rel)
            got = hashlib.sha256(open(os.path.join(app, rel), "rb").read()).hexdigest()
            if got != glue[rel]:
                errors.append("%s: Tauri glue edited by hand (sha256 %s, declared %s)" % (rel, got, glue[rel]))
            continue
        if os.path.dirname(rel) == gen_dir and name in gen_names:
            if tracked(rel):
                errors.append("%s: build-generated Kotlin is committed; it must only ever come from the build" % rel)
            continue
        errors.append("%s: Kotlin/Java outside app/src/<source set> and the declared Tauri glue" % rel)
for rel in sorted(set(glue) - seen):
    errors.append("%s: declared Tauri glue is missing — the pin names a file that is not there" % rel)

for e in errors:
    print("  FAIL " + e)
if errors:
    sys.exit(1)
print("  ok   commonMain wasm-pure; %d glue files pinned; Tauri %s" % (len(glue), "retirable" if retirable else "kept"))
PY
}

echo "== the Kotlin app is wasm-pure, Tauri retired only at phase 4 =="
guard "$APP"
[ "${1:-}" = "check" ] && exit 0

echo "== mutations: each planted defect must turn the guard red =="
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
fails=0
PKG="src-tauri/gen/android/app/src/main/java/com/diegonmarcos/cloudmediacenter"

# mutate <name> <shell snippet run inside the copy> <path that must differ>
mutate() {
  name="$1"; snippet="$2"; probe="$3"
  rm -rf "$WORK/app"
  python3 -c 'import shutil,sys; shutil.copytree(sys.argv[1], sys.argv[2], ignore=shutil.ignore_patterns("target","build",".gradle","dist"))' "$APP" "$WORK/app"
  before="$(cat "$WORK/app/$probe" 2>/dev/null || echo '<absent>')"
  (cd "$WORK/app" && sh -c "$snippet")
  after="$(cat "$WORK/app/$probe" 2>/dev/null || echo '<absent>')"
  if [ "$before" = "$after" ]; then
    echo "  FAIL mutation $name did not apply ($probe unchanged)"; fails=$((fails + 1)); return 0
  fi
  if guard "$WORK/app" >/dev/null 2>&1; then
    echo "  FAIL mutation $name: the guard stayed green"; fails=$((fails + 1))
  else
    echo "  ok   mutation $name: red"
  fi
}

mutate kotlin-beside-glue "printf 'package x\nclass Extra\n' > $PKG/Extra.kt" "$PKG/Extra.kt"
mutate java-in-rust-crate "printf 'class Helper {}\n' > src-tauri/src/Helper.java" "src-tauri/src/Helper.java"
mutate glue-edited "printf '// hand-written\n' >> $PKG/MainActivity.kt" "$PKG/MainActivity.kt"
mutate glue-missing "rm src-tauri/gen/android/buildSrc/src/main/java/com/diegonmarcos/cloudmediacenter/kotlin/RustPlugin.kt" \
  "src-tauri/gen/android/buildSrc/src/main/java/com/diegonmarcos/cloudmediacenter/kotlin/RustPlugin.kt"
mutate unknown-generated "mkdir -p $PKG/generated && printf 'class Evil\n' > $PKG/generated/Evil.kt" "$PKG/generated/Evil.kt"
mutate undeclared-gradle-kts "printf 'println(1)\n' > src-tauri/gen/android/app/extra.gradle.kts" "src-tauri/gen/android/app/extra.gradle.kts"
mutate standalone-kts "printf 'println(1)\n' > web/tool.main.kts" "web/tool.main.kts"

CM="app/src/commonMain/kotlin/com/diegonmarcos/cloudmediacenter"
mutate android-in-common "printf 'import android.content.Context\n' >> $CM/MediaState.kt" "$CM/MediaState.kt"
mutate jvm-in-common "printf 'val d = java.util.Date()\n' >> $CM/MediaState.kt" "$CM/MediaState.kt"
mutate public-indexers "printf 'import com.diegonmarcos.superapp.torrent.TorrentSearch\n' >> app/src/androidMain/kotlin/com/diegonmarcos/cloudmediacenter/MainActivity.kt" app/src/androidMain/kotlin/com/diegonmarcos/cloudmediacenter/MainActivity.kt
mutate kotlin-outside-source-sets "printf 'val x = 1\n' > app/Stray.kt" app/Stray.kt
mutate tauri-retired-early "rm -rf src-tauri" src-tauri/tauri.conf.json
mutate web-retired-early "rm -rf web" web/index.html
mutate retired-without-parity "sed -i 's/\"phase\": 1/\"phase\": 4/' build.json && rm -rf src-tauri" src-tauri/tauri.conf.json

# The two shapes the guard must ACCEPT, so it is not red for everything: a
# declared generated name, untracked, as the build leaves it.
rm -rf "$WORK/app"
python3 -c 'import shutil,sys; shutil.copytree(sys.argv[1], sys.argv[2], ignore=shutil.ignore_patterns("target","build",".gradle","dist"))' "$APP" "$WORK/app"
mkdir -p "$WORK/app/$PKG/generated"
printf 'abstract class TauriActivity\n' > "$WORK/app/$PKG/generated/TauriActivity.kt"
printf 'class WryActivity\n' > "$WORK/app/$PKG/generated/WryActivity.kt"
if guard "$WORK/app" >/dev/null 2>&1; then
  echo "  ok   control: build-generated TauriActivity.kt/WryActivity.kt are accepted"
else
  echo "  FAIL control: the guard rejects the files the build itself generates"; fails=$((fails + 1))
fi

rm -rf "$WORK/app"
python3 -c 'import shutil,sys; shutil.copytree(sys.argv[1], sys.argv[2], ignore=shutil.ignore_patterns("target","build",".gradle","dist"))' "$APP" "$WORK/app"
rm -rf "$WORK/app/src-tauri" "$WORK/app/web"
python3 - "$WORK/app/build.json" <<'PY'
import json, sys
bj = json.load(open(sys.argv[1]))
bj["migration"] = {"phase": 4, "parity": "green", "parity_test": "build.json"}
del bj["tauri"]
json.dump(bj, open(sys.argv[1], "w"))
PY
if guard "$WORK/app" >/dev/null 2>&1; then
  echo "  ok   control: phase 4 with parity green may retire Tauri"
else
  echo "  FAIL control: the guard still holds Tauri after phase 4"; fails=$((fails + 1))
fi

[ "$fails" -eq 0 ] || { echo "$fails check(s) failed"; exit 1; }
echo "all mutations red, control green"
