#!/usr/bin/env bash
# #2039 the BackgroundNet ledger has one writer (libs:core BackgroundNetLedger) and one reader (libs:ui-nav-bars FleetDataUse, which
# does not link libs:core). Their file names, the directory and both headers (format v1, the column order) must be equal, or Configs >
# Cache & Data shows nothing while the gate keeps counting. Mutation: a changed header on either side turns this red (checked below).
set -u
ROOT="${1:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)}"
W="$ROOT/ab_cloud-libs-shared/libs/core/src/main/java/com/diegonmarcos/superapp/core/BackgroundNetLedger.kt"
B="$ROOT/ab_cloud-libs-shared/libs/core/src/main/java/com/diegonmarcos/superapp/core/BackgroundNet.kt"
R="$ROOT/ab_cloud-libs-shared/libs/ui-nav-bars/src/androidMain/kotlin/com/diegonmarcos/superapp/fleetconfigs/FleetDataUse.kt"
check() { # writer reader -> prints mismatches
  python3 - "$1" "$2" "$3" <<'PY'
import re, sys
w, b, r = (open(p).read() for p in sys.argv[1:4])
def const(src, name):
    m = re.search(r'const val %s(?:: String)? = "((?:[^"\\]|\\.)*)"' % name, src)
    return m.group(1) if m else None
bad = []
for n in ("FILE", "STORES", "HEADER", "STORES_HEADER"):
    a, c = const(w, n), const(r, n)
    if a is None or a != c: bad.append("%s: writer %r reader %r" % (n, a, c))
m = re.search(r'File\(ctx\.applicationContext\.filesDir, "([^"]+)"\)', b)
if not m or m.group(1) != const(r, "DIR"): bad.append("DIR: writer %r reader %r" % (m and m.group(1), const(r, "DIR")))
for k in ("unmetered", "metered"):
    if '"%s"' % k not in b: bad.append("network key %s missing in BackgroundNet" % k)
if const(r, "UNMETERED") != "unmetered": bad.append("reader UNMETERED key")
print("\n".join(bad))
sys.exit(1 if bad else 0)
PY
}
fails=0
if out="$(check "$W" "$B" "$R")"; then echo "  ok   writer and reader agree"; else echo "  FAIL writer and reader differ:"; echo "$out"; fails=1; fi
# the check itself must catch a drift (one mutation per side)
T="$(mktemp -d)"
sed 's/#bgnet-ledger v1\\tday\\tjob/#bgnet-ledger v1\\tjob\\tday/' "$W" > "$T/w.kt"
if check "$T/w.kt" "$B" "$R" >/dev/null; then echo "  FAIL a reordered writer header went unnoticed"; fails=1; else echo "  ok   a reordered writer header is caught"; fi
sed 's/"stores.tsv"/"store.tsv"/' "$R" > "$T/r.kt"
if check "$W" "$B" "$T/r.kt" >/dev/null; then echo "  FAIL a renamed reader file went unnoticed"; fails=1; else echo "  ok   a renamed reader file is caught"; fi
rm -rf "$T"
[ "$fails" -eq 0 ] && echo "test-bgnet-ledger-format: green" || { echo "test-bgnet-ledger-format: RED"; exit 1; }
