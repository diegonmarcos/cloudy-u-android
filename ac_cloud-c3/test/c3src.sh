# #2216 step 6: a Kotlin source of this app is in app/src/main/java or, when the wasm page compiles it too, in
# app/src/commonMain/kotlin. Sourced by the testers; python heredocs import the same rule from c3src.py.
export C3SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export PYTHONPATH="$C3SRC${PYTHONPATH:+:$PYTHONPATH}" PYTHONDONTWRITEBYTECODE=1
# #2503 the Stores and Deploys sources are libs:c3-stores' (beside the app's directory), under the same package path
C3LIB="ab_cloud-libs-shared/libs/c3-stores"
# at <src/main/java path>: the file's commonMain or library twin when it is there, else the path as given
at() {
  local t="${1/\/src\/main\/java\//\/src\/commonMain\/kotlin\/}" l
  if [ -f "$t" ]; then printf '%s\n' "$t"; return; fi
  if [[ "$1" == *app/src/* ]]; then
    l="${1%%app/src/*}"; l="${l:-./}../$C3LIB/src/commonMain/kotlin/${t#*app/src/commonMain/kotlin/}"
    if [ -f "$l" ]; then printf '%s\n' "$l"; return; fi
  fi
  printf '%s\n' "$1"
}
# c3lib <copy of the app dir>: put a fresh copy of the library beside it, so a mutated tree holds every source the real one does
c3lib() {
  local from="$C3SRC/../../$C3LIB" to
  to="$(dirname "$1")/$C3LIB"
  if [ -e "$to" ] && [ "$to" -ef "$from" ]; then return 0; fi
  rm -rf "$to"; mkdir -p "$to"; cp -r "$from/src" "$to/src"
}
