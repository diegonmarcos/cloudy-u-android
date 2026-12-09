#!/bin/sh
# #2064: the mail core's #2064 tests (mail-core-rs, `t2064_*`, against the fake JMAP server) for the mutation workflow
# (mail-2064-mutation.yml). A failing TEST (not a compile error) writes a JUnit failure file the workflow's check reads;
# a build that never ran a test exits 2, which the workflow does not count as a caught mutant.
set -u
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
log="$(mktemp)"
(cd "$root/ab_cloud-libs-shared/libs/mail-core-rs" && cargo test --lib t2064 2>&1) | tee "$log"
if grep -q '^test result: FAILED' "$log"; then
  printf '<testsuite name="cargo-2064"><testcase name="t2064"><failure message="a mail-core #2064 test failed"/></testcase></testsuite>\n' \
    > "$here/../TEST-cargo-2064.xml"
  exit 1
fi
grep -q '^test result: ok' "$log" || { echo "cargo ran no test (compile error?)"; exit 2; }
exit 0
