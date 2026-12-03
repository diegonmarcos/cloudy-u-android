#!/usr/bin/env bash
# #2030 this app's own section of Configs > Cache & Data measures real folders: CacheDetailScan.java (plain Java, the measuring half
# of the section) is compiled with javac and run against a folder tree built here.
#
#   L  one line per first-level child of a root (scan) or per root (folders), a folder summed over its whole tree, largest first, a missing root gives nothing
#   S  a symbolic link is never followed: neither a link at the first level nor one deeper in a folder adds bytes
#   N  the newest date is the newest file's; the total is the sum of the lines
#   X  a cancelled scan stops (keeps nothing read after the cancel)
#   MUT each property, broken on a copy of the source, turns this tester red; a mutation that leaves it green fails it ("hollow").
#
# The SAME file is in every app whose section is measured by CacheDetailScan; it picks its app from the directory it lives in.
set -u
DIR="$(cd "$(dirname "$0")/.." && pwd)"
command -v javac >/dev/null 2>&1 || { echo "FAIL   javac is not installed: the section's scanner cannot be compiled, so nothing was checked"; exit 1; }
SRC="$(find "$DIR" -name CacheDetailScan.java -path '*/src/main/*' -not -path '*/build/*' | head -n 1)"
[ -n "$SRC" ] || { echo "FAIL   no src/main/**/CacheDetailScan.java under $(basename "$DIR")"; exit 1; }
PKG="$(sed -n 's/^package \([a-zA-Z0-9_.]*\);.*/\1/p' "$SRC" | head -n 1)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

mkdir -p "$WORK/tree/A/d/sub"
head -c 100 /dev/zero >"$WORK/tree/A/a1"
head -c 300 /dev/zero >"$WORK/tree/A/d/f"
head -c 50 /dev/zero >"$WORK/tree/A/d/sub/g"
ln -s ../a1 "$WORK/tree/A/d/link-to-a1"
ln -s d "$WORK/tree/A/L"
touch -d '2026-01-02 00:00:00 UTC' "$WORK/tree/A/a1" "$WORK/tree/A/d/f"
touch -d '2026-03-04 00:00:00 UTC' "$WORK/tree/A/d/sub/g"

cat >"$WORK/Harness.java" <<JAVA
import ${PKG}.CacheDetailScan;
import java.io.File;
import java.util.Arrays;
import java.util.List;

public class Harness {
    static int fails = 0;
    static void check(String what, boolean ok) { if (!ok) { System.out.println("FAIL   " + what); fails++; } }
    public static void main(String[] a) {
        File t = new File(a[0]);
        List<CacheDetailScan.Root> roots = Arrays.asList(new CacheDetailScan.Root("A", new File(t, "A")), new CacheDetailScan.Root("B", new File(t, "B")));
        List<CacheDetailScan.Entry> e = CacheDetailScan.scan(roots, () -> false);
        check("L two lines (a1 and d; the link L and the missing root B give none), got " + e.size(), e.size() == 2);
        if (e.size() == 2) {
            check("L largest first: d then a1, got " + e.get(0).name + ", " + e.get(1).name, e.get(0).name.equals("A · d") && e.get(1).name.equals("A · a1"));
            check("S d is 350 bytes in 2 files (its link to a1 not followed), got " + e.get(0).bytes + "/" + e.get(0).files, e.get(0).bytes == 350 && e.get(0).files == 2);
            check("L a1 is 100 bytes in 1 file, got " + e.get(1).bytes, e.get(1).bytes == 100 && e.get(1).files == 1);
            long g = new File(t, "A/d/sub/g").lastModified();
            check("N d's newest is sub/g's date", e.get(0).newest == g);
        }
        long[] tot = CacheDetailScan.total(e);
        check("N total 450 bytes in 3 files, got " + tot[0] + "/" + tot[1], tot[0] == 450 && tot[1] == 3);
        List<CacheDetailScan.Entry> f = CacheDetailScan.folders(roots, () -> false);
        check("L folders: one line for A (B is missing), got " + f.size(), f.size() == 1);
        if (f.size() == 1) check("S folder A is 450 bytes in 3 files (links not followed), got " + f.get(0).bytes + "/" + f.get(0).files, f.get(0).name.equals("A") && f.get(0).bytes == 450 && f.get(0).files == 3);
        check("X a scan cancelled at once keeps nothing", CacheDetailScan.scan(roots, () -> true).isEmpty());
        System.exit(fails == 0 ? 0 : 1);
    }
}
JAVA

run() {  # run <source file> -> 0 when every check holds
    local out="$WORK/out-$1"
    rm -rf "$out"; mkdir -p "$out"
    javac -encoding UTF-8 -nowarn -d "$out" "$2" "$WORK/Harness.java" >"$WORK/javac.log" 2>&1 || { cat "$WORK/javac.log"; return 2; }
    java -cp "$out" Harness "$WORK/tree"
}

fails=0
if run real "$SRC"; then echo "ok     $(basename "$DIR"): CacheDetailScan lines, links, dates, totals and cancel ($PKG)"; else echo "FAIL   $(basename "$DIR"): CacheDetailScan"; fails=$((fails + 1)); fi

mutant() {  # mutant <label> <python find> <python replace>
    python3 - "$SRC" "$WORK/mut/CacheDetailScan.java" "$2" "$3" <<'PY' || { echo "FAIL   MUT $1: the code it breaks is gone (stale mutation)"; fails=$((fails + 1)); return; }
import os, sys
src, dst, find, repl = sys.argv[1:5]
s = open(src, encoding="utf-8").read()
if find not in s:
    sys.exit(1)
os.makedirs(os.path.dirname(dst), exist_ok=True)
open(dst, "w", encoding="utf-8").write(s.replace(find, repl, 1))
PY
    if run "m" "$WORK/mut/CacheDetailScan.java" >/dev/null 2>&1; then echo "FAIL   MUT $1 left the tester green (hollow)"; fails=$((fails + 1)); else echo "ok     MUT $1"; fi
}
mutant "a first-level link followed" "if (isLink(k)) continue;" ""
mutant "a link inside a folder followed" "if (x != f && isLink(x)) continue;" ""
mutant "smallest first" "Long.compare(b.bytes, a.bytes)" "Long.compare(a.bytes, b.bytes)"
mutant "oldest date kept" "newest = Math.max(newest, x.lastModified());" "newest = newest == 0 ? x.lastModified() : Math.min(newest, x.lastModified());"
mutant "cancel ignored" "if (cancelled.getAsBoolean()) return sorted(out);" ""
mutant "a missing folder shown" "if (!r.dir.exists()) continue;" ""
mutant "a total that drops a line's files" "files += e.files;" ""
echo "test-cache-details-2030 ($(basename "$DIR")): $fails failure(s)"
exit $((fails > 0))
