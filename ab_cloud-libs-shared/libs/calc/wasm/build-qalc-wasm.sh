#!/usr/bin/env bash
# build-qalc-wasm.sh — #2350: libqalculate and what it links, built with Emscripten from the pinned tarballs of
# data/qalc-native.json, then the golden corpus (native/golden.tsv) run on the result under node, so the web engine and
# the APK engine are held to one table. Needs emsdk activated (emcc on PATH), jq, curl. Work tree: $QALC_WORK.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"   # libs/calc/wasm
MOD="$(cd "$HERE/.." && pwd)"
CFG="$MOD/data/qalc-native.json"
WASM="$MOD/data/qalc-wasm.json"
WORK="${QALC_WORK:-$(cd "$MOD/../.." && pwd)/.cache/qalc-wasm}"
PREFIX="$WORK/prefix"
BUILD="$WORK/build"
JOBS="$(nproc 2>/dev/null || echo 2)"
mkdir -p "$WORK/src" "$PREFIX" "$BUILD"

log() { printf '  • %s\n' "$*" >&2; }
die() { printf '  ✗ %s\n' "$*" >&2; exit 1; }
cfg() { jq -er "$1" "$CFG"; }
command -v emcc >/dev/null || die "emcc is not on PATH: activate emsdk $(jq -r .emsdk "$WASM")"

export CFLAGS="-O2" CXXFLAGS="-O2 -fexceptions" CPPFLAGS="-I$PREFIX/include" LDFLAGS="-L$PREFIX/lib -fexceptions"
export EM_PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig" PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"

fetch() {
    local url sum file
    url="$(cfg ".build.sources.\"$1\".url")"
    sum="$(cfg ".build.sources.\"$1\".sha256")"
    file="$WORK/src/$(basename "$url")"
    if [ ! -f "$file" ]; then
        # the declared mirrors when the url does not answer: the sha256 below holds whichever served it
        local from
        while IFS= read -r from; do
            curl -fsSL --retry 2 --connect-timeout 30 -o "$file.part" "$from" && { mv "$file.part" "$file"; break; }
            echo "fetch $1: no answer from $from" >&2
        done < <(cfg ".build.sources.\"$1\" | [.url] + (.mirrors // []) | .[]")
        [ -f "$file" ] || die "download failed: $url and its mirrors"
    fi
    echo "$sum  $file" | sha256sum -c --quiet - >&2 || die "$1: checksum mismatch — refusing $url"
    printf '%s' "$file"
}

for name in $(jq -r '.build.order[]' "$CFG"); do
    tarball="$(fetch "$name")"
    dir="$BUILD/$name"
    rm -rf "$dir"; mkdir -p "$dir"
    tar -xf "$tarball" -C "$dir" --strip-components=1
    for patch in $(jq -r --arg n "$name" '.build.sources[$n].patches // [] | .[]' "$CFG"); do
        patch -d "$dir" -p1 --forward --quiet < "$MOD/$patch" || die "$name: $patch does not apply"
    done
    mapfile -t args < <(jq -r --arg n "$name" '.build.sources[$n] | (.configure // []) + (.android // []) | .[]' "$CFG")
    args=("${args[@]//\{prefix\}/$PREFIX}")
    host="$(jq -er --arg n "$name" '.host[$n]' "$WASM")"
    log "$name: configure --host=$host ${args[*]}"
    (cd "$dir" && emconfigure ./configure --prefix="$PREFIX" --host="$host" "${args[@]}" > "$BUILD/$name.configure.log" 2>&1) \
        || { tail -n 60 "$BUILD/$name.configure.log"; tail -n 80 "$dir/config.log" 2>/dev/null; die "$name: configure failed"; }
    if [ "$name" = libqalculate ]; then
        (cd "$dir" && emmake make -j"$JOBS" -C data && emmake make -j"$JOBS" -C libqalculate && emmake make -C libqalculate install) \
            > "$BUILD/$name.make.log" 2>&1 || { grep -m5 -B3 'error' "$BUILD/$name.make.log"; tail -n 40 "$BUILD/$name.make.log"; die "$name: make failed"; }
    else
        (cd "$dir" && emmake make -j"$JOBS" && emmake make install) > "$BUILD/$name.make.log" 2>&1 \
            || { grep -m5 -B3 'error' "$BUILD/$name.make.log"; tail -n 40 "$BUILD/$name.make.log"; die "$name: make failed"; }
    fi
done

VERSION="$(cfg '.build.sources.libqalculate.version')"
BIN="$BUILD/qalc_golden.js"
em++ -std=c++17 -O2 -fexceptions -DQALC_VERSION="\"$VERSION\"" -I"$PREFIX/include" \
    "$MOD/native/qalc_core.cc" "$MOD/native/qalc_golden.cc" -L"$PREFIX/lib" -lqalculate -lxml2 -lmpfr -lgmp \
    -sNODERAWFS=1 -sALLOW_MEMORY_GROWTH=1 -sSTACK_SIZE=8MB -sEXIT_RUNTIME=1 -o "$BIN"
scratch="$(mktemp -d)"
log "golden on wasm: native/golden.tsv"
node "$BIN" "$MOD/native/golden.tsv" "$scratch/user" || die "golden calculations failed on wasm (rows above)"
log "wasm engine: $(stat -c%s "$BUILD/qalc_golden.wasm") bytes (with the test driver), golden green"
