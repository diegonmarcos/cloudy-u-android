#!/usr/bin/env bash
# Tester: Cloud > Apps: the Me row reads Me-Lnktree Me-Buro Me-Vault Me-Data Me-Configs | Me-Invent. (#2058: one tile per Cloud Me bar page; before it
# Lnktree | Me-Pers Me-Prof Me-Prj | Me-Invent. Me-Buro Me-LLC, #1903; the Profile tile left it and stays in Setup);
# the Account tile lives in the Me group, last, behind a '|' rule (#1362),
# and is gone from Tools Primary (array position is render position). Static only.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"; BJ="$APP/build.json"; PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
eq()  { [ "$2" = "$3" ] && ok "$1 ($2)" || bad "$1: expected '$3', got '$2'"; }
command -v jq >/dev/null 2>&1 || { echo "ERROR: jq required" >&2; exit 2; }
G='.ui.sections[] | select(.id == "cloud") | .tile_groups[]'
eq "Me row reads Me - Lnktree, Me - Buro, Me - Vault, Me - Data, Me - Configs, Me - Profile (#2091 #2086: rule and Me-Invent. removed by owner order)" "$(jq -r "$G | select(.title == \"Me\") | [.tiles[].label] | join(\" \")" "$BJ")" "Me - Lnktree Me - Buro Me - Vault Me - Data Me - Configs Me - Profile"
eq "separators are declared separator tiles with no target" "$(jq -r "$G | select(.title == \"Me\") | [.tiles[] | select(.label == \"|\") | (.separator == true and (.target // \"\") == \"\")] | all" "$BJ")" "true"
eq "every Me tile deep-links its Cloud Me bar page: Lnktree, Buro, Vault > Secrets, Data > Text, Configs (#2058; Tasks left with Me-Invent., #2086)" "$(jq -r "$G | select(.title == \"Me\") | [.tiles[] | select((.target // \"\") | startswith(\"extapp:cloud-me#\")) | .target | capture(\"^extapp:cloud-me#page:(?<s>[a-z-]+)/\").s] | join(\",\")" "$BJ")" "lnktree,buro,secrets,text,cfg-infra,me-connect"
eq "MySocials and MyTrips left the Me row" "$(jq -r "$G | select(.title == \"Me\") | [.tiles[] | select(.id == \"mysocials\" or .id == \"mytrips\")] | length" "$BJ")" "0"
eq "Me row starts with the Me - Lnktree tile (#2086 spacing; #2058, was Lnktree, #1771 was Me)" "$(jq -r "$G | select(.title == \"Me\") | .tiles[0].label" "$BJ")" "Me - Lnktree"
eq "Me row ends with Me - Data, Me - Configs, Me - Profile (#2091): no rule, no Me-Invent. (#2086 owner order)" "$(jq -r "$G | select(.title == \"Me\") | [.tiles[-3:][].label] | join(\",\")" "$BJ")" "Me - Data,Me - Configs,Me - Profile"
# #2209 MOVE: the group is Setup Device; Profile is an alias of its Account tile (same page:config/profile) and About stays on the Configs grid (page:config/app-about)
eq "Profile is still reachable: the Setup Device Account tile carries the configs-profile alias (#1903, #2209)" "$(jq -r "$G | select(.title == \"Setup Device\") | .tiles[] | select(.id == \"configs-account\") | (.aliases // []) | index(\"configs-profile\") != null" "$BJ")" "true"
eq "About is still reachable: the Configs page app-about (#1903, #2209)" "$(jq -r '.ui.sections[] | select(.id == "config") | [.pages[] | select(.id == "app-about") | .label] | join(",")' "$BJ")" "About"
eq "the Profile entry (alias configs-profile of the Account tile) opens the Account page of this app (#2159, #2209)" "$(jq -r "$G | select(.title == \"Setup Device\") | .tiles[] | select((.aliases // []) | index(\"configs-profile\") != null) | .target" "$BJ")" "page:config/profile"
eq "the old Profile tile id (tools-account) is not in the Me row any more" "$(jq -r "$G | select(.title == \"Me\") | [.tiles[] | select(.id == \"tools-account\")] | length" "$BJ")" "0"
eq "Primary (renamed from 'Tools Primary', #1627) has no Account tile" "$(jq -r "$G | select(.title == \"Primary\") | [.tiles[] | select(.label == \"Account\")] | length" "$BJ")" "0"
eq "Primary now ends with Calc (#1916 MOVED Wallet to Data, where it follows Vault)" "$(jq -r "$G | select(.title == \"Primary\") | .tiles[-1].label" "$BJ")" "Calc"
eq "Wallet follows Vault in Data (#1916)" "$(jq -r "$G | select(.title == \"Data\") | [.tiles[].label] | (index(\"Wallet\")) as \$i | .[\$i-1]" "$BJ")" "Vault"
eq "Me-Lnktree tile (id me) opens Cloud Me's Lnktree bar page (#2058; was the app on its default Lnktree section, #1771)" "$(jq -r "$G | select(.title == \"Me\") | .tiles[0] | [.id, .target, .icon] | join(\" \")" "$BJ")" "me extapp:cloud-me#page:lnktree/lt-lnktree-site ic_tree"   # #1931 the icons of Lnktree and Me-Prj swapped
eq "Me-Prj (myroadmap), Me-Pers (myhealth) and Me-Prof (myexperiences) are aliases of Me-Lnktree, Me-LLC (myllc) of Me-Buro, Me-Connect (myconnect) of Me-Profile (#2091): their pages are on those bar pages (#2058; test-me-tiles-2058.sh)" "$(jq -r "$G | select(.title == \"Me\") | [.tiles[] | select(.aliases) | (.id + \":\" + (.aliases | join(\"+\")))] | join(\" \")" "$BJ")" "me:myhealth+myexperiences+myroadmap myburo:myllc myprofile:myconnect"
eq "Me-Vault opens Vault > Secrets, Me-Data Data > Text, Me-Configs the Configs page, each with its own icon (#2058)" "$(jq -r "$G | select(.title == \"Me\") | [.tiles[] | select(.id == \"myvault\" or .id == \"mydata\" or .id == \"myconfigs\") | [.id, .label, .target, .icon] | join(\" \")] | join(\";\")" "$BJ")" "myvault Me - Vault extapp:cloud-me#page:secrets/logins ic_p_vault_pw;mydata Me - Data extapp:cloud-me#page:text/data-browser ic_p_vault_db;myconfigs Me - Configs extapp:cloud-me#page:cfg-infra/ha-repos ic_settings"
eq "no Me row tile is still labelled Me or Tasks (#1771)" "$(jq -r "$G | select(.title == \"Me\") | [.tiles[] | select(.label == \"Me\" or .label == \"Tasks\")] | length" "$BJ")" "0"
echo; echo "== RESULT: $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
