#!/usr/bin/env bash
# #2490 busybox for wasm32-wasi (the web shell's applets): one multi-call busybox.wasm, a fresh instance per command. Sources and toolchain
# are the pinned releases of busybox.json. WASI has no fork, users, terminals or sockets: include/ holds the headers wasi-libc lacks and
# compat.c answers those calls with "not available".
#   build-busybox-wasm.sh <out-dir>     writes <out-dir>/busybox.wasm (kept and reused when already there)
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$1"
OUT="$(cd "$1" && pwd)"
[ -s "$OUT/busybox.wasm" ] && { echo "busybox.wasm already built in $OUT"; exit 0; }
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
pin() { jq -er ".components[\"$1\"].$2" "$HERE/busybox.json"; }
fetch() { curl -fsSL --retry 3 -o "$2" "$(pin "$1" url)"; echo "$(pin "$1" sha256)  $2" | sha256sum -c - >/dev/null; }
fetch busybox.net/busybox "$WORK/busybox.tar.bz2"
fetch github.com/WebAssembly/wasi-sdk "$WORK/wasi-sdk.tar.gz"
mkdir "$WORK/sdk" "$WORK/src"
tar -xzf "$WORK/wasi-sdk.tar.gz" -C "$WORK/sdk" --strip-components=1
tar -xjf "$WORK/busybox.tar.bz2" -C "$WORK/src" --strip-components=1
BIN="$WORK/sdk/bin"
EMU="-D_WASI_EMULATED_SIGNAL -D_WASI_EMULATED_MMAN -D_WASI_EMULATED_PROCESS_CLOCKS -D_WASI_EMULATED_GETPID"
FLAGS="--target=wasm32-wasip1 --sysroot=$WORK/sdk/share/wasi-sysroot $EMU -I$HERE/override -idirafter $HERE/include -include $HERE/compat.h"
FLAGS="$FLAGS -Wno-implicit-function-declaration -Wno-int-conversion -Wno-ignored-optimization-argument -Wno-string-plus-int -Wno-unknown-warning-option -ferror-limit=0"

cd "$WORK/src"
# files for sockets, serial lines and ulimit: WASI has none of the three and no applet here calls them
sed -i -E '/(xconnect|speed_table|shell_common)\.o/d' libbb/Kbuild.src shell/Kbuild.src
make allnoconfig >/dev/null
for name in $(jq -r '.applets[], .features[]' "$HERE/busybox.json"); do
    if grep -q "^# CONFIG_$name is not set" .config; then sed -i "s/^# CONFIG_$name is not set/CONFIG_$name=y/" .config
    else echo "::warning::busybox has no option CONFIG_$name"; fi
done
# the web shell is Kotlin: no busybox sh or ash (allnoconfig still picks ash as "sh", with builtins WASI cannot give)
sed -i -E 's/^CONFIG_(SH_IS_ASH|SH_IS_HUSH|BASH_IS_ASH|BASH_IS_HUSH|ASH|HUSH|SHELL_ASH|SHELL_HUSH)=y/# CONFIG_\1 is not set/; s/^# CONFIG_(SH_IS_NONE|BASH_IS_NONE) is not set/CONFIG_\1=y/' .config
(yes "" || true) | make oldconfig >/dev/null

# Kbuild hands its partial links "-nostdlib", which wasm-ld does not take
printf '#!/usr/bin/env bash\nargs=()\nfor a in "$@"; do [ "$a" = -nostdlib ] || args+=("$a"); done\nexec "%s" "${args[@]}"\n' "$BIN/wasm-ld" > "$WORK/ld"
chmod +x "$WORK/ld"

# every object first (-k: all the errors at once), then our own link: busybox's trylink probes GNU ld options wasm-ld has not got
make -k -j"$(nproc)" CC="$BIN/clang $FLAGS" LD="$WORK/ld" AR="$BIN/llvm-ar" NM="$BIN/llvm-nm" STRIP="$BIN/llvm-strip" \
    OBJCOPY=true HOSTCC=gcc SKIP_STRIP=y busybox_unstripped >"$WORK/make.log" 2>&1 || true
# every object that compiled, as one archive: only what the applets reach is linked, so a libbb file that needs sockets or a
# terminal and did not compile is missed only if something calls it (the link then names it)
find . -name '*.o' ! -name built-in.o ! -path './scripts/*' ! -path './applets/*' -print0 | xargs -0 "$BIN/llvm-ar" rcs "$WORK/all.a"
if grep -qE ' error:|Error [0-9]' "$WORK/make.log"; then
    echo "files that did not compile (fine when the link needs none of them):"
    grep -E ' error:' "$WORK/make.log" | sort | uniq -c | sort -rn | head -60 || true
fi
# main() is libbb's appletlib.o (applets/applets.o is an empty stub), so it is named: nothing else would pull it from the archive
# shellcheck disable=SC2086
if ! "$BIN/clang" $FLAGS -Os "$HERE/compat.c" libbb/appletlib.o "$WORK/all.a" \
        -lwasi-emulated-signal -lwasi-emulated-mman -lwasi-emulated-process-clocks -lwasi-emulated-getpid \
        -Wl,--gc-sections -Wl,-z,stack-size=1048576 -o "$OUT/busybox.wasm" >"$WORK/link.log" 2>&1; then
    head -120 "$WORK/link.log"
    tail -30 "$WORK/make.log"
    rm -f "$OUT/busybox.wasm"
    exit 1
fi
# a call whose two sides disagree on the signature traps when reached: name them in the log
grep -A2 'signature mismatch' "$WORK/link.log" | head -40 || true
"$BIN/llvm-strip" "$OUT/busybox.wasm"
[ "$(stat -c %s "$OUT/busybox.wasm")" -gt 100000 ] || { echo "::error::busybox.wasm holds no applets"; tail -30 "$WORK/make.log"; rm -f "$OUT/busybox.wasm"; exit 1; }
ls -l "$OUT/busybox.wasm"
