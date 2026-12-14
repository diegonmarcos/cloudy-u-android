# walk-unmetered.sh — sourced by the Cloud Me cache walks (#1951, #1957): before the first launch, Wi-Fi is switched on and the walk waits until
# the device has an unmetered Wi-Fi network. Why: the app's background cache job only runs on an unmetered network (#2028, WorkManager UNMETERED
# and the fetch gate); walk 49207231970 booted with mobile data only (AUTO_FETCH_STOPPED reason=metered from the first open), the job never ran and
# the walk spent 70 min waiting for a CACHE_TOTAL that could not come. The state is recorded in $OUT/network.txt; no unmetered Wi-Fi within the
# wait is reported as an infrastructure failure (exit 2), never as an app verdict.
# Needs: $T, $OUT.
unmetered_net() {
    local caps=""
    $T adb shell svc wifi enable
    for _ in $(seq 1 60); do
        caps=$($T adb shell dumpsys connectivity | tr -d '\r' | grep -E "Transports: WIFI.*NOT_METERED" | head -1)
        [ -n "$caps" ] && break; sleep 2
    done
    { echo "== $(date +%T) unmetered Wi-Fi: ${caps:+yes}${caps:-no}"; $T adb shell dumpsys connectivity | tr -d '\r' | grep -E "Transports: " | cut -c1-300; } >> "$OUT/network.txt"
    [ -n "$caps" ] || { echo "INFRA: no unmetered Wi-Fi on the emulator after 120 s (see network.txt); the background cache job cannot run" | tee -a "$OUT/verdict.txt"; exit 2; }
    echo "unmetered Wi-Fi: yes"
}
