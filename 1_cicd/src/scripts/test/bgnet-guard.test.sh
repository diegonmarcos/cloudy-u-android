#!/usr/bin/env bash
# #2039 the BackgroundNet guard must be RED (mode fail) for each way a background network job can bypass libs:core BackgroundNet, and
# GREEN on a conforming tree; mode report never fails. A fixture tree is planted per case; the real tree is the workflow's next step.
set -u
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
GUARD="$HERE/../cloud-android-bgnet-guard.py"
fails=0
OUT="$(mktemp)"
K="ac_a/app/src/main/java/a"
L="ab_cloud-libs-shared/libs/updater/src/main/java/u"
mk() {
  local r; r="$(mktemp -d)"
  mkdir -p "$r/1_cicd/src/data" "$r/$K" "$r/$L" "$r/ab_cloud-libs-shared/libs/core"
  echo '{"mode":"fail","g1_exempt":{},"g2_exempt":{}}' > "$r/1_cicd/src/data/bgnet-guard.json"
  echo '{"jobs":[{"id":"self-update","metered":"allowed","why":"w"}]}' > "$r/ab_cloud-libs-shared/libs/core/bgnet-jobs.json"
  cat > "$r/ac_a/build.json" <<'J'
{"background_network": {"jobs": [{"id": "rates", "metered": "budget", "metered_budget_mb_per_day": 1, "store": "rates", "why": "w"}],
 "stores": [{"id": "rates", "path": "files/rates"}]}}
J
  cat > "$r/$K/RatesWorker.kt" <<'X'
class RatesWorker : CoroutineWorker() {
    override suspend fun doWork(): Result = BackgroundNet.session(applicationContext, JOB_RATES, false) { s -> URL(u).openConnection(); Result.success() }
    companion object {
        const val JOB_RATES = "rates"
        fun c() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.valueOf(BackgroundNet.workNetworkType(JOB_RATES)))
            .build()
    }
}
X
  printf 'object Gate {\n  fun n() = NetworkType.valueOf(BackgroundNet.workNetworkType("self-update"))\n}\n' > "$r/$L/Gate.kt"
  echo "$r"
}
expect() { # name want-exit root [args]
  python3 "$GUARD" "$3" ${4:-} > "$OUT" 2>&1; got=$?
  if [ "$got" -eq "$2" ]; then echo "  ok   $1"; else echo "  FAIL $1 (exit $got, wanted $2)"; cat "$OUT"; fails=$((fails+1)); fi
  rm -rf "$3"
}
expect "a conforming tree is green" 0 "$(mk)"
r="$(mk)"; printf 'class W : CoroutineWorker() { fun c() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build() }\n' > "$r/$K/W.kt"; expect "G1 a bare NetworkType.CONNECTED is red" 1 "$r"
r="$(mk)"; printf 'class W : CoroutineWorker() { fun c() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build() }\n' > "$r/$K/W.kt"; expect "mode report stays green with the same finding" 0 "$r" --mode=report
r="$(mk)"; printf 'class J { fun j() = b.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY) }\n' > "$r/$K/J.kt"; expect "G1 a JobInfo network type is red" 1 "$r"
r="$(mk)"; printf 'class J { fun j() = 1 // setRequiredNetworkType(NetworkType.CONNECTED)\n}\n' > "$r/$K/J.kt"; expect "G1 a commented-out constraint is green" 0 "$r"
r="$(mk)"; printf 'class W : Worker() { fun c() = Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED) }\n' > "$r/$K/W.kt"; expect "G1 NOT_REQUIRED (no network) is green" 0 "$r"
r="$(mk)"; printf 'class S : Service() { fun f() { URL(u).openConnection() } }\n' > "$r/$K/S.kt"; expect "G2 a service that opens a connection without BackgroundNet is red" 1 "$r"
r="$(mk)"; sed -i 's/const val JOB_RATES = "rates"/const val JOB_RATES = "ratez"/' "$r/$K/RatesWorker.kt"; expect "G3 an undeclared job id in code is red (and the declared one unused)" 1 "$r"
r="$(mk)"; sed -i 's/"metered_budget_mb_per_day": 1, //' "$r/ac_a/build.json"; expect "G3 a budget job without a budget is red" 1 "$r"
r="$(mk)"; sed -i 's/"budget"/"sometimes"/' "$r/ac_a/build.json"; expect "G3 an unknown metered rule is red" 1 "$r"
r="$(mk)"; sed -i 's/"why": "w"}\]/"why": ""}]/' "$r/ac_a/build.json"; expect "G3 a job with no why is red" 1 "$r"
r="$(mk)"; sed -i 's/"self-update"/"self-updatez"/' "$r/$L/Gate.kt"; expect "G3 a lib job used under another id is red" 1 "$r"
r="$(mk)"; sed -i 's#files/rates#cache/rates#' "$r/ac_a/build.json"; expect "G4 a job's store under cache is red" 1 "$r"
r="$(mk)"; sed -i 's/"store": "rates"/"store": "nope"/' "$r/ac_a/build.json"; expect "G4 a job's undeclared store is red" 1 "$r"
r="$(mk)"; sed -i 's#"path": "files/rates"#"path": "files/rates", "version": 3#' "$r/ac_a/build.json"; expect "G4 a store with a version key is red" 1 "$r"
r="$(mk)"; echo '{"mode":"fail","g1_exempt":{"ac_a/app/src/main/java/a/RatesWorker.kt":"was needed"},"g2_exempt":{}}' > "$r/1_cicd/src/data/bgnet-guard.json"; expect "G5 a stale exemption is red" 1 "$r"
r="$(mk)"; printf 'class W : CoroutineWorker() { fun c() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build() }\n' > "$r/$K/W.kt"
echo '{"mode":"fail","g1_exempt":{"ac_a/app/src/main/java/a/W.kt":"upstream worker, own runtime rule"},"g2_exempt":{}}' > "$r/1_cicd/src/data/bgnet-guard.json"; expect "G1 an exempted site with a reason is green" 0 "$r"
rm -f "$OUT"
[ "$fails" -eq 0 ] && echo "bgnet-guard.test: all green" || { echo "bgnet-guard.test: $fails FAILED"; exit 1; }
