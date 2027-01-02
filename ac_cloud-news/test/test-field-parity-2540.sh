#!/usr/bin/env bash
# #2540 field parity: nothing Cloud News showed before the redesign is gone (field-parity-2540.py), and the check itself catches each
# kind of loss (the mutants, on a scratch copy).
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
CHECK="$APP/test/field-parity-2540.py"
fail=0
ok()  { echo "ok     $1"; }
bad() { echo "FAIL   $1"; fail=1; }

if python3 "$CHECK" "$APP"; then ok "every word, control and page is still there"; else bad "something was lost"; fi

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
C=app/src/commonMain/kotlin/com/diegonmarcos/cloudnews
mutant() {  # <what> <file> <sed expression>
    rm -rf "$WORK/app" "$WORK/test" "$WORK/build.json"
    mkdir -p "$WORK/$C" "$WORK/test"
    cp "$APP/$C"/*.kt "$WORK/$C/"
    cp "$APP/test/field-parity-2540.json" "$WORK/test/"
    cp "$APP/build.json" "$WORK/"
    sed -i "$3" "$WORK/$2"
    if python3 "$CHECK" "$WORK" >/dev/null; then bad "MUT $1"; else ok "MUT $1"; fi
}
mutant "a word's value changed"          "$C/FeedData.kt"   's/const val LOAD_MORE = "Load more"/const val LOAD_MORE = "More"/'
mutant "a word no screen draws"          "$C/FeedScreen.kt" 's/FeedText\.LOAD_MORE/""/g'
mutant "a News action dropped"           "$C/FeedCards.kt"  's/actions\.addToCalendar(/ignore(/g'
mutant "the Saved calendar words gone"   "$C/SavedScreen.kt" 's/SavedText\.PICK_DAY/""/g'
mutant "a Configs call dropped"          "$C/ConfigsScreen.kt" 's/"removeTopic"/"x"/g'
mutant "the Media tab's retry gone"      "$C/MediaScreen.kt" 's/MediaText\.RETRY/""/g'
mutant "an Events control gone"          "$C/EventsScreen.kt" 's/BasicTextField(/Nothing(/g'
mutant "the saved section removed"       "build.json"       's/"id": "saved",/"id": "kept",/'
mutant "a Configs page removed"          "build.json"       's/{"id": "apify", "label": "Apify", "icon": "cloud"},//'
echo "test-field-parity-2540: $fail failure(s)"
exit $fail
