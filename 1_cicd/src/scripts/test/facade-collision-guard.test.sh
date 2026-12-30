#!/bin/sh
# cloud-android-facade-collision-guard must fail on two libs compiling one facade class, and pass when a rename or @file:JvmName separates them.
set -eu
GUARD="$(cd "$(dirname "$0")/.." && pwd)/cloud-android-facade-collision-guard.py"
T="$(mktemp -d)"
trap 'rm -rf "$T"' EXIT
put() { mkdir -p "$T/ab_cloud-libs-shared/libs/$1/src/$2/kotlin/p"; printf '%b' "$4" > "$T/ab_cloud-libs-shared/libs/$1/src/$2/kotlin/p/$3"; }
want() { if python3 "$GUARD" "$T" >/dev/null; then got=0; else got=1; fi; [ "$got" = "$1" ] || { echo "FAIL $2"; exit 1; }; echo "PASS $2"; }

put one commonMain Grid.kt 'package p\n\n@Composable\npublic fun Grid() {}\n'
put two main Grid.kt 'package p\n\ndata class OnlyAType(val a: Int)\n'
want 0 "a file of types only compiles no facade"
put two main Grid.kt 'package p\n\nfun Other() {}\n'
want 1 "the same package and file name with top-level declarations in two libs collides"
put two main Grid.kt '@file:JvmName("OtherKt")\npackage p\n\nfun Other() {}\n'
want 0 "@file:JvmName separates them"
put two main Grid.kt 'package q\n\nfun Other() {}\n'
want 0 "another package separates them"
