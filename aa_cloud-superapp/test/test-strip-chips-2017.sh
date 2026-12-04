#!/usr/bin/env bash
# #2017 point 3: ONE source of truth for the device numbers. The home status strip's R / S / C chips read the Boards device table
# (boards/DeviceStatusSource.chips), the BAT chip the battery source of truth (DeviceStatusSource.battery -> libs:battery
# BatteryRepository); the strip keeps no reader of its own. Each check is proven red by its own mutation.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SRC="$HERE/../app/src/main/java/com/diegonmarcos/superapp"
STRIP="$SRC/launcher/LauncherStatusStrip.kt"; PROV="$SRC/boards/DeviceStatusSource.kt"
fail=0; pass=0
check() {  # NAME STRIP_TEXT PROVIDER_TEXT -> 0 when the property holds
    local s="$2" p="$3"
    grep -qF 'DeviceStatusSource.chips(context)' <<<"$s" || return 1
    for r in 'ActivityManager.MemoryInfo()' 'StatFs(' 'SysfsProc.cpuLoad()'; do
        grep -qF "$r" <<<"$s" && return 1
        grep -qF "$r" <<<"$p" || return 1
    done
    grep -qF 'fun chips(ctx: Context): StripChips = provider.chips(ctx)' <<<"$p" || return 1
    # BAT: the battery source of truth (libs:battery BatteryRepository.probe) through the provider, no broadcast parsing in the strip
    grep -qF 'DeviceStatusSource.battery(context, intent)' <<<"$s" || return 1
    grep -qF 'BatteryManager.EXTRA_LEVEL' <<<"$s" && return 1
    grep -qF 'BatteryRepository.probe(ctx, sticky)' <<<"$p" || return 1
    return 0
}
S="$(cat "$STRIP")"; P="$(cat "$PROV")"
if check real "$S" "$P"; then echo "  PASS  C1 the strip chips read DeviceStatusSource.chips and the strip reads no RAM / storage / load itself"; pass=$((pass+1)); else echo "  FAIL  C1"; fail=$((fail+1)); fi
mut() {  # NAME STRIP PROVIDER: the mutant must go red
    if check m "$2" "$3"; then echo "  FAIL  mutation stayed green: $1"; fail=$((fail+1)); else echo "  PASS  mutation goes red: $1"; pass=$((pass+1)); fi
}
mut "the strip reads memory again" "$S
val info = ActivityManager.MemoryInfo()" "$P"
mut "the strip reads storage again" "$S
val stat = StatFs(path)" "$P"
mut "the strip no longer asks the provider" "${S//DeviceStatusSource.chips(context)/readChips(context)}" "$P"
mut "the provider stops reading the load" "$S" "${P//SysfsProc.cpuLoad()/0.0}"
mut "the chips bypass the swappable provider" "$S" "${P//fun chips(ctx: Context): StripChips = provider.chips(ctx)/fun chips(ctx: Context): StripChips = PlatformDeviceStatus.readChips(ctx)}"
mut "the strip parses the battery broadcast again" "$S
val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)" "$P"
mut "the BAT chip no longer asks the provider" "${S//DeviceStatusSource.battery(context, intent)/null}" "$P"
mut "the provider stops reading the battery SoT" "$S" "${P//BatteryRepository.probe(ctx, sticky)/null}"
echo "test-strip-chips-2017: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
