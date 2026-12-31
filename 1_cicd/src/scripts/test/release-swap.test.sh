#!/usr/bin/env bash
# #1783 P4: a release asset is never missing while bytes are in transit; the swap restores the old asset on failure.
# Drives the REAL cloud-android-release-swap.sh against a mock `gh` that models the release's asset list. No network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
SW="$ROOT/1_cicd/src/scripts/cloud-android-release-swap.sh"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mkdir "$W/bin"
cat > "$W/bin/gh" <<'PY'
#!/usr/bin/env python3
import hashlib, json, os, re, sys
S = os.environ["MOCK_STATE"]; L = os.environ["MOCK_LOG"]
st = json.load(open(S)); a = sys.argv[1:]
def save(): json.dump(st, open(S, "w"))
def log(x): open(L, "a").write(x + " live=" + ",".join(sorted(v["name"] for v in st["assets"].values())) + "\n")
if a[:2] == ["release", "upload"]:
    if any("--clobber" in x for x in a):
        if not os.environ.get("MOCK_REAL_CLOBBER"): sys.exit(9)
        # the real gh: the live asset is deleted first, then the upload
        gone = os.path.basename(a[3])
        st["assets"] = {i: v for i, v in st["assets"].items() if v["name"] != gone}; save(); sys.stderr.write("HTTP 500\n"); sys.exit(1)
    p = a[3]; n = os.path.basename(p)
    if n in [v["name"] for v in st["assets"].values()]: sys.exit(1)
    body = open(p).read() + ("x" if os.environ.get("MOCK_CORRUPT") else "")
    dg = {} if os.environ.get("MOCK_NO_DIGEST") else {"digest": "sha256:" + hashlib.sha256(body.encode()).hexdigest()}
    if st.get("uploads_failed", 0) < int(os.environ.get("MOCK_FAIL_UPLOADS", "0")):
        st["uploads_failed"] = st.get("uploads_failed", 0) + 1; st["next"] += 1
        st["assets"][str(st["next"])] = {"name": n, "body": "partial"}; save(); log("UPLOAD-FAILED " + n)
        sys.stderr.write("HTTP 500\n"); sys.exit(1)
    st["next"] += 1; st["assets"][str(st["next"])] = dict({"name": n, "body": body}, **dg); save(); log("UPLOAD " + n)
elif a[0] == "api" and a[1] == "-X" and a[2] == "PATCH":
    if os.environ.get("MOCK_FAIL_RENAME_TO") and ("name=" + os.environ["MOCK_FAIL_RENAME_TO"]) in a and st.get("failed", 0) < int(os.environ.get("MOCK_FAIL_TIMES", "3")):
        st["failed"] = st.get("failed", 0) + 1; save(); log("PATCH-FAILED"); sys.stderr.write("HTTP 500\n"); sys.exit(1)
    i = a[3].rsplit("/", 1)[1]; n = a[5].split("=", 1)[1]
    if n in [v["name"] for v in st["assets"].values()]: sys.exit(1)
    st["assets"][i]["name"] = n; save(); log("RENAME %s" % n)
    if os.environ.get("MOCK_TERM_AFTER") == n and not st.get("termed"):
        st["termed"] = 1; save(); os.kill(os.getppid(), 15)
    if os.environ.get("MOCK_LOSE_ANSWER") == n and not st.get("lost"):
        st["lost"] = 1; save(); sys.stderr.write("unexpected end of JSON input\n"); sys.exit(1)
elif a[0] == "api" and a[1] == "-X" and a[2] == "DELETE":
    d = st["assets"].pop(a[3].rsplit("/", 1)[1]); save(); log("DELETE " + d["name"])
elif a[0] == "api" and a[1] == "-H":
    sys.stdout.write(st["assets"][a[3].rsplit("/", 1)[1]]["body"])
elif a[0] == "api" and ".digest" in " ".join(a):
    n = re.search(r'name==\\"([^"\\]+)\\"', " ".join(a)) or re.search(r'name=="([^"]+)"', " ".join(a))
    for i, v in st["assets"].items():
        if v["name"] == n.group(1) and v.get("digest"): print(v["digest"])
elif a[0] == "api" and "\\(.id)" in " ".join(a):
    for i, v in st["assets"].items(): print(i, v["name"], v.get("updated_at", "2000-01-01T00:00:00Z"))
elif a[0] == "api":
    if st.get("lookups_failed", 0) < int(os.environ.get("MOCK_FAIL_LOOKUPS", "0")) and 'name=="app.apk")' in " ".join(a):
        st["lookups_failed"] = st.get("lookups_failed", 0) + 1; save(); sys.stderr.write("unexpected end of JSON input\n"); sys.exit(1)
    n = re.search(r'name=="([^"]+)"', " ".join(a)).group(1)
    for i, v in st["assets"].items():
        if v["name"] == n: print(i)
else:
    sys.exit(2)
PY
chmod +x "$W/bin/gh"
export PATH="$W/bin:$PATH" SWAP_REPO=o/r MOCK_STATE="$W/state.json" MOCK_LOG="$W/log"
printf 'new-bytes' > "$W/app.apk"; printf 'new-sha' > "$W/app.apk.sha256"
fresh() { echo '{"next":10,"assets":{"1":{"name":"app.apk","body":"old-bytes"},"2":{"name":"app.apk.sha256","body":"old-sha"}}}' > "$W/state.json"; : > "$W/log"; }
body() { python3 -c 'import json,sys;print(next((v["body"] for v in json.load(open(sys.argv[1]))["assets"].values() if v["name"]==sys.argv[2]),"MISSING"))' "$W/state.json" "$1"; }

fresh; sh "$SW" tag "$W/app.apk" "$W/app.apk.sha256" >/dev/null 2>&1
[ "$(body app.apk)" = new-bytes ] && [ "$(body app.apk.sha256)" = new-sha ] && ok "the new bytes and sidecar replace the old" || fail "swap did not replace the assets"
python3 -c 'import json,sys;n=sorted(v["name"] for v in json.load(open(sys.argv[1]))["assets"].values());sys.exit(0 if n==["app.apk","app.apk.sha256"] else 1)' "$W/state.json" && ok "no temp or .old asset is left behind" || fail "leftover assets: $(cat "$W/state.json")"

# the live name is missing only between the two renames: never while an upload happens
python3 - "$W/log" <<'PY' && ok "app.apk exists during the whole upload; the only gap is the two metadata renames" || fail "app.apk was missing during an upload"
import sys
for l in open(sys.argv[1]):
    if l.startswith("UPLOAD") and "live=" in l and "app.apk," not in l + "," and ",app.apk," not in "," + l.split("live=")[1].strip() + ",":
        sys.exit(1)
PY
ups="$(grep -c '^UPLOAD' "$W/log")"; [ "$ups" = 2 ] && ok "each file is uploaded once, under a temporary name" || fail "unexpected uploads: $ups"
grep -q 'swap-' <<<"$(grep '^UPLOAD' "$W/log")" && ok "uploads use the .swap- temporary name" || fail "upload used the live name"

# gap length: between the rename that frees app.apk and the rename that restores it there is no upload/delete
python3 - "$W/log" <<'PY' && ok "no upload or delete happens inside the gap" || fail "an operation ran inside the gap"
import sys
gap = False
for l in open(sys.argv[1]):
    live = l.split("live=")[1].strip().split(",")
    if "app.apk" not in live and gap is False and not l.startswith("UPLOAD"): gap = True; continue
    if gap:
        if "app.apk" in live: gap = False
        elif not l.startswith("RENAME"): sys.exit(1)
PY

# failure while swapping in: the old asset comes back
fresh; MOCK_FAIL_RENAME_TO=app.apk sh "$SW" tag "$W/app.apk" >/dev/null 2>&1 && fail "a failed swap reported success" || ok "a failed swap exits non-zero"
[ "$(body app.apk)" = old-bytes ] && ok "a failed swap restores the old asset" || fail "old asset lost after a failed swap: $(body app.apk)"

# a failed lookup is not an absent asset (run 52843932512): retried, and a lasting failure stops before any rename
fresh; MOCK_FAIL_LOOKUPS=2 sh "$SW" tag "$W/app.apk" >/dev/null 2>&1 && [ "$(body app.apk)" = new-bytes ] && ok "a lookup that fails twice is retried and the swap succeeds" || fail "a transient lookup failure broke the swap: $(body app.apk)"
fresh; MOCK_FAIL_LOOKUPS=99 sh "$SW" tag "$W/app.apk" >/dev/null 2>&1 && fail "a lasting lookup failure reported success" || ok "a lasting lookup failure exits non-zero"
[ "$(body app.apk)" = old-bytes ] && ! grep -q '^RENAME' "$W/log" && ok "the live asset is not touched when its id cannot be read" || fail "the swap renamed without knowing the live asset: $(cat "$W/log")"

# first publish (no old asset)
echo '{"next":10,"assets":{}}' > "$W/state.json"; : > "$W/log"
sh "$SW" tag "$W/app.apk" >/dev/null 2>&1; [ "$(body app.apk)" = new-bytes ] && ok "a first publish works" || fail "first publish failed"

# mutation: the old delete-then-upload shape is red
cat > "$W/clobber.sh" <<'SH'
gh release upload tag "$1" --clobber
SH
sh "$W/clobber.sh" "$W/app.apk" >/dev/null 2>&1 && fail "mock accepted --clobber" || ok "mutant: a --clobber upload is rejected by the mock (the harness would catch a regression)"

# #2343 the asset is there at EVERY step: the live name, or its .old twin during the two-rename handover; never a delete first
present() { python3 - "$1" <<'PY'
import re, sys
for l in open(sys.argv[1]):
    live = l.split("live=")[1].strip().split(",")
    if not any(n == "app.apk" or re.fullmatch(r"app\.apk\.old-\d+", n) for n in live):
        sys.exit(1)
PY
}
fresh; sh "$SW" tag "$W/app.apk" "$W/app.apk.sha256" >/dev/null 2>&1
present "$W/log" && ok "the asset (live name or its .old twin) is on the release after every operation" || fail "the asset was absent at a step: $(cat "$W/log")"
sed 's|^    cp "\$f" "\$TMP/\$tmpn"$|    first="$(_id "$name")"; [ -z "$first" ] \|\| gh api -X DELETE "repos/$REPO/releases/assets/$first" >/dev/null\n&|' "$SW" > "$W/mut-delfirst.sh"
cmp -s "$SW" "$W/mut-delfirst.sh" && fail "mutant delfirst did not change the script"
fresh; sh "$W/mut-delfirst.sh" tag "$W/app.apk" >/dev/null 2>&1
present "$W/log" && fail "mutant delfirst not caught" || ok "mutant: deleting the old asset before the upload is red"

# #2343 the upload is verified before the live asset is touched
fresh; MOCK_CORRUPT=1 sh "$SW" tag "$W/app.apk" >/dev/null 2>&1 && fail "a corrupt upload reported success" || ok "a checksum mismatch exits non-zero"
[ "$(body app.apk)" = old-bytes ] && ! grep -q '^RENAME' "$W/log" && ok "a corrupt upload is removed and the live asset is not touched" || fail "corrupt upload reached the live name: $(cat "$W/log")"
fresh; MOCK_NO_DIGEST=1 sh "$SW" tag "$W/app.apk" >/dev/null 2>&1; [ "$(body app.apk)" = new-bytes ] && ok "no digest on the upload: the bytes are downloaded back and compared" || fail "no-digest path failed"
fresh; MOCK_NO_DIGEST=1 MOCK_CORRUPT=1 sh "$SW" tag "$W/app.apk" >/dev/null 2>&1; [ "$(body app.apk)" = old-bytes ] && ok "no digest and damaged bytes: the live asset stays" || fail "damaged bytes published without a digest"
sed 's|    if \[ "\$got" != "\$want" \]; then|    if false; then|' "$SW" > "$W/mut-noverify.sh"
cmp -s "$SW" "$W/mut-noverify.sh" && fail "mutant noverify did not change the script"
fresh; MOCK_CORRUPT=1 sh "$W/mut-noverify.sh" tag "$W/app.apk" >/dev/null 2>&1; [ "$(body app.apk)" = old-bytes ] && fail "mutant noverify not caught" || ok "mutant: without the checksum check damaged bytes go live (red)"

# repo guard (#2343): the publish paths that delete an asset before uploading it are a shrink-only list; no new one can appear
clobbers() { LC_ALL=C git -C "$1" grep -I -n -e 'release upload.*--clobber' -- '*.sh' '*.yml' '*.in' '*.py' ':!z_archive' ':!.github' ':!1_cicd/dist' ':!1_cicd/src/scripts/test' 2>/dev/null | grep -v -E '^[^:]*:[0-9]+:[[:space:]]*#' | cut -d: -f1 | LC_ALL=C sort -u; }
drift() { diff <(clobbers "$1") <(jq -r '.files[]' "$ROOT/1_cicd/src/data/release-clobber-baseline.json" | LC_ALL=C sort); }
D="$(drift "$ROOT")"
[ -z "$D" ] && ok "clobbering publish paths are exactly the shrink-only baseline" || fail "clobber drift (< new clobber, > migrated: remove it from the baseline): $D"
[ -z "$(clobbers "$ROOT" | grep -x -e ac_cloud-wallet/build.sh -e ab_cloud-libs-shared/lib-apks/build.sh)" ] && ok "the Wallet and lib-APK publishes use the swap" || fail "Wallet or lib-APKs clobber again"
git init -q "$W/mutrepo" && printf 'gh release upload latest a.apk --clobber\n' > "$W/mutrepo/build.sh" && git -C "$W/mutrepo" add build.sh
M="$(drift "$W/mutrepo")"; grep -qx '< build.sh' <<<"$M" && ok "mutant: one new --clobber upload in a build.sh is found" || fail "the guard does not see a new clobber upload"

# #1783 P5 equal content is not a new version
DG="sha256:$(sha256sum "$W/app.apk" | cut -d' ' -f1)"; DS="sha256:$(sha256sum "$W/app.apk.sha256" | cut -d' ' -f1)"
echo "{\"next\":10,\"assets\":{\"1\":{\"name\":\"app.apk\",\"body\":\"new-bytes\",\"digest\":\"$DG\"},\"2\":{\"name\":\"app.apk.sha256\",\"body\":\"new-sha\",\"digest\":\"$DS\"}}}" > "$W/state.json"; : > "$W/log"
sh "$SW" tag "$W/app.apk" "$W/app.apk.sha256" >/dev/null 2>&1
[ ! -s "$W/log" ] && ok "same bytes and same sidecar: nothing is uploaded, renamed or deleted" || fail "an unchanged publish touched the release: $(cat "$W/log")"
echo "{\"next\":10,\"assets\":{\"1\":{\"name\":\"app.apk\",\"body\":\"new-bytes\",\"digest\":\"$DG\"},\"2\":{\"name\":\"app.apk.sha256\",\"body\":\"old-sha\",\"digest\":\"sha256:other\"}}}" > "$W/state.json"; : > "$W/log"
sh "$SW" tag "$W/app.apk" "$W/app.apk.sha256" >/dev/null 2>&1
[ "$(grep -c '^UPLOAD' "$W/log")" = 1 ] && [ "$(body app.apk.sha256)" = new-sha ] && grep -q 'UPLOAD app.apk.sha256' "$W/log" && ok "same bytes, changed sidecar: only the sidecar is replaced" || fail "partial unchanged case wrong: $(cat "$W/log")"
echo '{"next":10,"assets":{"1":{"name":"app.apk","body":"old-bytes","digest":"sha256:different"}}}' > "$W/state.json"; : > "$W/log"
sh "$SW" tag "$W/app.apk" >/dev/null 2>&1
[ "$(body app.apk)" = new-bytes ] && ok "different bytes: the asset is replaced" || fail "changed bytes were skipped (a suppressed update)"
echo '{"next":10,"assets":{"1":{"name":"app.apk","body":"old-bytes"}}}' > "$W/state.json"; : > "$W/log"
sh "$SW" tag "$W/app.apk" >/dev/null 2>&1
[ "$(body app.apk)" = new-bytes ] && ok "an old asset with no digest is replaced (fail-open)" || fail "a missing digest suppressed an upload"
echo "{\"next\":10,\"assets\":{\"1\":{\"name\":\"app.apk\",\"body\":\"stale\",\"digest\":\"$DG\"}}}" > "$W/state.json"; : > "$W/log"
SWAP_FORCE=1 sh "$SW" tag "$W/app.apk" >/dev/null 2>&1
[ "$(body app.apk)" = new-bytes ] && ok "SWAP_FORCE=1 uploads even when the digest matches" || fail "SWAP_FORCE did not force"

# a run that fails or is cancelled after its upload takes its own temporary asset with it
temps() { python3 -c 'import json,sys;print(sum(1 for v in json.load(open(sys.argv[1]))["assets"].values() if ".swap-" in v["name"] or ".old-" in v["name"]))' "$W/state.json"; }
died() { fresh; SWAP_SFX=4242 MOCK_FAIL_RENAME_TO="$2" sh "$1" tag "$W/app.apk" >"$W/out" 2>&1; rc=$?; }
for step in app.apk.old-4242 app.apk; do
    died "$SW" "$step"
    [ "$rc" != 0 ] && [ "$(temps)" = 0 ] && [ "$(body app.apk)" = old-bytes ] && ok "rename to $step failing: non-zero, old asset live, no temp left" || fail "rename to $step failing left rc=$rc temps=$(temps) $(cat "$W/state.json")"
done
cp "$W/bin/gh" "$W/gh.real"
sed 's|    st\["next"\] += 1; .*log("UPLOAD " + n)|&\n    if os.environ.get("MOCK_TERM"): os.kill(os.getppid(), 15)|' "$W/gh.real" > "$W/bin/gh"
fresh; SWAP_SFX=4242 MOCK_TERM=1 sh "$SW" tag "$W/app.apk" >/dev/null 2>&1; rc=$?
[ "$rc" != 0 ] && [ "$(temps)" = 0 ] && [ "$(body app.apk)" = old-bytes ] && ! grep -q '^RENAME' "$W/log" && ok "cancelled (SIGTERM) after the upload: temp removed, the swap does not go on" || fail "cancel left rc=$rc temps=$(temps) $(cat "$W/log")"
cp "$W/gh.real" "$W/bin/gh"
sed 's|^    pending=1$|    pending=""|' "$SW" > "$W/mut-noclean.sh"
cmp -s "$SW" "$W/mut-noclean.sh" && fail "mutant noclean did not change the script"
died "$W/mut-noclean.sh" app.apk.old-4242; [ "$(temps)" = 0 ] && fail "mutant noclean not caught" || ok "mutant: without the exit cleanup the temp asset stays (red)"

# leftovers of cancelled runs: <name>.swap-<digits> / <name>.old-<digits> are swept per file before the upload
names() { python3 -c 'import json,sys;print(",".join(sorted(v["name"] for v in json.load(open(sys.argv[1]))["assets"].values())))' "$W/state.json"; }
# stale siblings + decoys: another file's sibling, a non-digit suffix, a name that merely contains "swap"
seed() { echo '{"next":10,"assets":{"1":{"name":"app.apk","body":"old-bytes"},"2":{"name":"app.apk.swap-111","body":"x"},"3":{"name":"app.apk.old-222","body":"x"},"4":{"name":"myswap.apk","body":"real"},"5":{"name":"other.apk.swap-333","body":"x"},"6":{"name":"app.apk.swap-abc","body":"x"},"8":{"name":"xapp.apk.swap-9","body":"x"},"9":{"name":"app.apk.swap-1.bak","body":"x"}}}' > "$W/state.json"; : > "$W/log"; }
sweep_run() { seed; SWAP_SFX=4242 sh "$1" tag "$W/app.apk" >"$W/out" 2>&1; }
sweep_run "$SW"
! grep -q 'app.apk.swap-111\|app.apk.old-222' <<<"$(names)" && ok "stale .swap-N and .old-N siblings of the file are deleted" || fail "stale siblings remain: $(names)"
grep -q 'swept stale app.apk.swap-111' "$W/out" && grep -q 'removed app.apk.old-222' "$W/out" && ok "each sweep is logged" || fail "sweep not logged: $(cat "$W/out")"
[ "$(names)" = "$(printf '%s' "app.apk,app.apk.swap-abc,app.apk.swap-1.bak,myswap.apk,other.apk.swap-333,xapp.apk.swap-9" | tr ',' '\n' | sort | paste -sd,)" ] && [ "$(body app.apk)" = new-bytes ] && ok "myswap.apk, other files' siblings, non-digit suffixes and lookalikes are never deleted" || fail "wrong survivors: $(names)"
# the run's own temp survives the sweep (unchanged file: nothing else touches the release)
DG="sha256:$(sha256sum "$W/app.apk" | cut -d' ' -f1)"
seed; python3 -c 'import json,sys;s=json.load(open(sys.argv[1]));s["assets"]["1"]["digest"]=sys.argv[2];s["assets"]["7"]={"name":"app.apk.swap-4242","body":"own"};json.dump(s,open(sys.argv[1],"w"))' "$W/state.json" "$DG"
SWAP_SFX=4242 sh "$SW" tag "$W/app.apk" >/dev/null 2>&1
case ",$(names)," in *,app.apk.swap-4242,*) ok "the current run's own .swap-<its suffix> survives the sweep";; *) fail "own temp deleted: $(names)";; esac
# mutants: each must turn a case red
mut() { sed "$2" "$SW" > "$W/mut-$1.sh"; cmp -s "$SW" "$W/mut-$1.sh" && { fail "mutant $1 did not change the script"; return 1; }; return 0; }
mut nosweep 's|^    _list \| sort|    true \| sort|' && { sweep_run "$W/mut-nosweep.sh"; case ",$(names)," in *,app.apk.swap-111,*) ok "mutant: no sweep leaves the stale siblings (red)";; *) fail "mutant nosweep not caught";; esac; }
mut own 's|\[ "\$sx" != "\$SFX" \]|true|' && { seed; python3 -c 'import json,sys;s=json.load(open(sys.argv[1]));s["assets"]["1"]["digest"]=sys.argv[2];s["assets"]["7"]={"name":"app.apk.swap-4242","body":"own"};json.dump(s,open(sys.argv[1],"w"))' "$W/state.json" "$DG"; SWAP_SFX=4242 sh "$W/mut-own.sh" tag "$W/app.apk" >/dev/null 2>&1; case ",$(names)," in *,app.apk.swap-4242,*) fail "mutant own not caught";; *) ok "mutant: sweeping the own suffix deletes the live temp (red)";; esac; }
mut broad 's|"\$name".swap-\*\|"\$name".old-\*|*swap*\|*old*|; s|\[ "\$sn" = "\$name.swap-\$sx" \] \|\| \[ "\$sn" = "\$name.old-\$sx" \]|true|; s|case "\$sx" in .*) continue ;; esac|true|' && { sweep_run "$W/mut-broad.sh"; case ",$(names)," in *,myswap.apk,*) fail "mutant broad not caught";; *) ok "mutant: a loose swap match deletes myswap.apk (red)";; esac; }
mut strict 's|case "\$sx" in .*) continue ;; esac|true|' && { sweep_run "$W/mut-strict.sh"; case ",$(names)," in *,app.apk.swap-abc,*) fail "mutant strict not caught";; *) ok "mutant: dropping the digits check deletes a non-digit suffix (red)";; esac; }

# runs 52852990546 / 52860530335: the rename that puts the new bytes live happened but its answer was lost
clean() { [ "$(names)" = app.apk ] && [ "$(body app.apk)" = "$1" ]; }
one() { echo '{"next":10,"assets":{"1":{"name":"app.apk","body":"old-bytes"}}}' > "$W/state.json"; : > "$W/log"; }
lost() { one; SWAP_SFX=4242 MOCK_LOSE_ANSWER="$2" sh "$1" tag "$W/app.apk" >"$W/out" 2>&1; }
for step in app.apk app.apk.old-4242; do
    lost "$SW" "$step" && clean new-bytes && ok "lost answer on the rename to $step: success, nothing left" || fail "lost answer on $step left $(names): $(cat "$W/out")"
done
mut noreadback '/\[ "\$(_id "\$2")" = "\$1" \] && return 0$/d' && { lost "$W/mut-noreadback.sh" app.apk && fail "mutant noreadback not caught" || ok "mutant: trusting a lost answer fails a swap that happened (red)"; }

# cancelled between the renames and the delete: the exit trap finishes or rolls back its own .old
term() { one; SWAP_SFX=4242 MOCK_TERM_AFTER="$2" sh "$1" tag "$W/app.apk" >"$W/out" 2>&1; }
term "$SW" app.apk.old-4242; clean old-bytes && ok "cancelled with the live name free: the old asset is back" || fail "cancel after the first rename left $(names)"
term "$SW" app.apk; clean new-bytes && ok "cancelled with the new asset live: its own .old is removed" || fail "cancel after the second rename left $(names)"
mut nosettle 's|^        \[ -z "\$back" \] \|\| _settle .*$|        :|' && { term "$W/mut-nosettle.sh" app.apk; clean new-bytes && fail "mutant nosettle not caught" || ok "mutant: without the trap's settle the .old stays (red)"; }

# a killed job's .old is settled at the start of the next swap, by the age of the RENAME (updated_at)
NOW="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
dead() { echo "{\"next\":10,\"assets\":{$1}}" > "$W/state.json"; : > "$W/log"; }
o1='"1":{"name":"app.apk.old-111","body":"older","updated_at":"2001-01-01T00:00:00Z"}'
o2='"2":{"name":"app.apk.old-222","body":"old-bytes","updated_at":"2002-01-01T00:00:00Z"}'
live="\"3\":{\"name\":\"app.apk\",\"body\":\"new-bytes\",\"digest\":\"$DG\"}"
young="\"4\":{\"name\":\"app.apk.old-333\",\"body\":\"x\",\"updated_at\":\"$NOW\"}"
run() { SWAP_SFX=4242 sh "$1" tag "$W/app.apk" >"$W/out" 2>&1; }
missing() { dead "$o1,$o2"; run "$1"; grep -q '^RENAME app.apk ' <<<"$(head -n1 "$W/log")" && grep -q 'restored app.apk from app.apk.old-222' "$W/out" && clean new-bytes; }
missing "$SW" && ok "live asset missing: the newest stale .old is restored before the upload, the other removed" || fail "stale .old not rolled back: $(cat "$W/log")"
mut norestore 's|^    if \[ -z "\$_live" \]; then|    if false; then|' && { missing "$W/mut-norestore.sh" && fail "mutant norestore not caught" || ok "mutant: deleting a stale .old with no live asset is red"; }
dead "$o1,$live"; run "$SW"; clean new-bytes && ! grep -qv '^DELETE app.apk.old-111' "$W/log" && ok "live asset present: the stale .old is deleted" || fail "stale .old not finished: $(cat "$W/log")"
kept() { dead "$live,$young"; run "$1"; [ "$(names)" = app.apk,app.apk.old-333 ]; }
kept "$SW" && ok "a .old renamed just now (a swap still running) is left alone" || fail "young .old touched: $(names)"
mut noage 's|-ge \$((\${SWAP_STALE_MIN:-10} \* 60))|-ge -999999|' && { kept "$W/mut-noage.sh" && fail "mutant noage not caught" || ok "mutant: without the age check a running swap loses its .old (red)"; }

# a push and a dispatch Ship of one app overlap: the other run's .swap upload is young and must survive this run's sweep
inflight="\"5\":{\"name\":\"app.apk.swap-555\",\"body\":\"other\",\"updated_at\":\"$NOW\"}"
alive() { dead "$live,$inflight"; run "$1"; [ "$(names)" = app.apk,app.apk.swap-555 ]; }
alive "$SW" && ok "another run's in-flight .swap upload is left alone" || fail "in-flight upload deleted: $(names)"
mut swapage '/-ge \$((\${SWAP_STALE_MIN:-10} \* 60))/{s/|| continue$/|| [ "$sn" = "$name.swap-$sx" ] || continue/}' && { alive "$W/mut-swapage.sh" && fail "mutant swapage not caught" || ok "mutant: sweeping .swap regardless of age deletes another run's upload (red)"; }
# two runners can have the same pid: the suffix carries the run id
one; GITHUB_RUN_ID=777 sh "$SW" tag "$W/app.apk" >/dev/null 2>&1; grep -qE '^UPLOAD app\.apk\.swap-777[0-9]+ ' "$W/log" && ok "the temporary name carries the run id" || fail "suffix has no run id: $(cat "$W/log")"

# run 52857669237: HTTP 500 during the swap must never leave the live asset missing
h500() { one; SWAP_SFX=4242 MOCK_FAIL_UPLOADS="$2" sh "$1" tag "$W/app.apk" >"$W/out" 2>&1; }
h500 "$SW" 2 && clean new-bytes && ok "HTTP 500 on two uploads: retried, published, nothing left" || fail "upload was not retried: $(names) $(cat "$W/out")"
h500 "$SW" 9; rc=$?; [ "$rc" != 0 ] && clean old-bytes && ! grep -q '^RENAME' "$W/log" && ok "HTTP 500 on every upload: non-zero, the live asset is untouched" || fail "failed upload left rc=$rc $(names)"
mut noretry 's|^    for _u in 1 2 3; do$|    for _u in 3; do|' && { h500 "$W/mut-noretry.sh" 2 && fail "mutant noretry not caught" || ok "mutant: a single upload attempt fails on one HTTP 500 (red)"; }
ren() { one; SWAP_SFX=4242 MOCK_FAIL_RENAME_TO=app.apk MOCK_FAIL_TIMES="$2" sh "$1" tag "$W/app.apk" >"$W/out" 2>&1; }
ren "$SW" 2 && clean new-bytes && ok "HTTP 500 on two renames: retried, published" || fail "rename was not retried: $(names) $(cat "$W/out")"
ren "$SW" 5; rc=$?; [ "$rc" != 0 ] && clean old-bytes && ok "HTTP 500 on the swap-in and twice on the restore: the old asset is restored" || fail "live asset lost, rc=$rc $(names)"
sed 's|^        \[ -z "\$back" \] \|\| _settle .*$|        :|' "$SW" > "$W/mut-norestore500.sh"
ren "$W/mut-norestore500.sh" 3; [ "$(body app.apk)" = MISSING ] && ok "mutant: without the restore a failed swap leaves the live asset missing (red)" || fail "mutant norestore500 not caught: $(names)"
# run 52874000565: Cloud Drive's own build.sh still clobbered, so the swap's retries never ran and Cloud-Drive.apk left the release.
# The publish function of EVERY app build.sh that is off the clobber baseline is run for real against a GitHub that answers 500.
publish500() {   # <build.sh>: true when the failed publish is reported and the live asset is still there
    one
    # its own bash, so the app's `set -e` holds: inside an `a || b` caller bash would ignore it
    MOCK_FAIL_UPLOADS=9 MOCK_REAL_CLOBBER=1 GITHUB_WORKSPACE="$ROOT" PATH="$W/nosleep:$PATH" bash -c '
        set -euo pipefail; SCRIPT_DIR="$(dirname "$1")"
        in_nix() { "$@"; }; _sha256_sidecar() { printf s > "$1.sha256"; }; _verify_release_asset() { :; }
        eval "$(sed -n "/^_publish_release_asset() {/,/^}/p" "$1")"
        _publish_release_asset tag "$2"' _ "$1" "$W/app.apk" >"$W/out" 2>&1
    [ $? != 0 ] && [ "$(body app.apk)" = old-bytes ]
}
ran=0; bad=""
for b in "$ROOT"/a*/build.sh; do
    grep -q '^_publish_release_asset() {' "$b" || continue
    jq -e --arg f "${b#"$ROOT"/}" '.files | index($f)' "$ROOT/1_cicd/src/data/release-clobber-baseline.json" >/dev/null && continue
    ran=$((ran + 1)); publish500 "$b" || bad="$bad ${b#"$ROOT"/}"
done
[ "$ran" -gt 0 ] && [ -z "$bad" ] && ok "HTTP 500 on upload: the publish of each of $ran migrated build.sh fails with the live asset still there" || fail "live asset lost or failure swallowed ($ran run):$bad"
sed 's|^  in_nix sh .*release-swap\.sh" "\$tag" \(.*\)$|  in_nix gh release upload "$tag" \1 --clobber|' "$ROOT/ad_Capital-Stack-FinTerminal/build.sh" > "$W/mut-clob.sh"
publish500 "$W/mut-clob.sh" && fail "mutant clobber-publish not caught" || { [ "$(body app.apk)" = MISSING ] && ok "mutant: a build.sh publish with the old --clobber line leaves the live asset missing (red)" || fail "mutant clobber-publish failed for another reason: $(cat "$W/out")"; }

echo
[ "$FAILURES" -eq 0 ] && { echo "== RESULT(#1783 atomic release swap): held =="; exit 0; }
echo "== RESULT(#1783 atomic release swap): $FAILURES check(s) failed =="; exit 1
