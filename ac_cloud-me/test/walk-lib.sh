# Shared by the Cloud Me walks: declared labels and dump-derived positions (walk-decl.py). Source after T, OUT, rc and dump() are set.
DECL="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/walk-decl.py"
decl() { python3 -I "$DECL" "$@"; }
verdict() { echo "$*" | tee -a "$OUT/verdict.txt"; case "$*" in FAIL*) rc=1 ;; esac; }
titled() {  # TAIL SHOT WHAT: the top bar's breadcrumb ("Cloud Me / Pers / Media / face0") ends with "/ TAIL"
    if decl titled "$OUT/$2.xml" "$1"; then verdict "PASS $3: title ends '/ $1'"; else verdict "FAIL $3: title does not end '/ $1' in $2.xml"; fi
}
scan_row() {  # NAME ANCHOR [MIN_Y]: every label of the strip holding ANCHOR, scrolled to its end when it overflows (and back). Sets ROW (TAB separated) and ROW_Y
    local y1 y2 over yc i n=0 files
    ROW=""; ROW_Y=0
    dump "$1-0"
    read -r y1 y2 over <<<"$(decl band "$OUT/$1-0.xml" "$2" "${3:-0}")"
    [ -n "${y1:-}" ] || return 1
    ROW_Y=$y1; yc=$(( (y1 + y2) / 2 )); files="$OUT/$1-0.xml"
    ROW=$(decl row "$y1" "$y2" $files)
    if [ "$over" = 1 ]; then
        for i in 1 2 3 4 5 6; do
            $T adb shell input swipe 950 "$yc" 250 "$yc" 500; sleep 2; dump "$1-$i"; n=$i; files="$files $OUT/$1-$i.xml"
            local now; now=$(decl row "$y1" "$y2" $files); [ "$now" = "$ROW" ] && break; ROW=$now
        done
        for i in $(seq 1 $n); do $T adb shell input swipe 250 "$yc" 950 "$yc" 300; sleep 1; done
    fi
}
row_is() {  # NAME ANCHOR EXPECTED_TAB_SEPARATED WHAT [MIN_Y]: the strip reads exactly the declared labels, in order
    scan_row "$1" "$2" "${5:-0}" || true
    if [ "$ROW" = "$3" ]; then verdict "PASS $4: ${3//$'\t'/ | }"; else verdict "FAIL $4: got '${ROW//$'\t'/ | }' want '${3//$'\t'/ | }'"; fi
}
