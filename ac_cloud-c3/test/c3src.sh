# #2216 step 6: a Kotlin source of this app is in app/src/main/java or, when the wasm page compiles it too, in
# app/src/commonMain/kotlin. Sourced by the testers; python heredocs import the same rule from c3src.py.
export C3SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export PYTHONPATH="$C3SRC${PYTHONPATH:+:$PYTHONPATH}" PYTHONDONTWRITEBYTECODE=1
# at <src/main/java path>: the file's commonMain twin when it is there, else the path as given
at() {
  local t="${1/\/src\/main\/java\//\/src\/commonMain\/kotlin\/}"
  if [ -f "$t" ]; then printf '%s\n' "$t"; else printf '%s\n' "$1"; fi
}
