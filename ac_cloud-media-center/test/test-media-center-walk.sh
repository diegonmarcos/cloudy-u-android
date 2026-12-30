#!/bin/sh
# test-media-center-walk.sh — the fleet frame on a 360x780 phone in headless Chrome (test/walk.py). No server and no
# network: the pages are file://. A runner without Chrome fails, it never skips.
# Screenshots go to $WALK_OUT, default <app>/build/walk.
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
WALK_OUT="${WALK_OUT:-$HERE/../build/walk}" python3 "$HERE/walk.py"
