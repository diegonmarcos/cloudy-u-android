# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-regen-bot.sh ───
#!/usr/bin/env bash
# cloud-android-regen-bot.sh — regenerate, and commit to main ONLY when every changed path is declared in
# 1_cicd/src/data/derived-files.json (regen-bot.yml). A failed generator, an undeclared path or a
# .github/workflows path (GITHUB_TOKEN cannot push one) commits nothing and exits 0: the verdict belongs to
# generated-up-to-date.yml, which stays red. Writes pushed=true to GITHUB_OUTPUT after a push.
# A lost push race resets to the new main and regenerates from it (runner checkout only, never a shared clone).
set -euo pipefail
cd "${REGEN_ROOT:-${GITHUB_WORKSPACE:?}}"
LIST=1_cicd/src/data/derived-files.json

# the same three commands generated-up-to-date.yml runs (regen-bot.test.sh holds them equal)
generate() {
  CLAUDE_SOT_DIR=/nonexistent/claude-source-of-truth ./build.sh workflow &&
  bash aa_cloud-superapp/data/regen.sh --constellation-only &&
  python3 1_cicd/src/scripts/cloud-android-ml-catalog.py . &&
  python3 1_cicd/src/scripts/cloud-android-fleet-hashes.py write .
}
skip() { echo "::warning::regen-bot committed nothing: $1"; exit 0; }

for try in 1 2 3 4 5; do
  generate || skip "the generator failed"
  changed=$(git status --porcelain --untracked-files=all | cut -c4-)
  [ -n "$changed" ] || { echo "nothing to regenerate"; exit 0; }
  other=$(printf '%s\n' "$changed" | python3 -c '
import json, re, sys
d = json.load(open(sys.argv[1]))["files"]
for p in sys.stdin.read().splitlines():
    if p.startswith(".github/workflows/") or not any(p == e or (e.endswith("/") and p.startswith(e)) or (e.startswith("re:") and re.fullmatch(e[3:], p)) for e in d):
        print(p)
' "$LIST")
  [ -z "$other" ] || skip "undeclared or unpushable paths changed: $(echo $other)"
  mapfile -t paths <<<"$changed"
  git add -- "${paths[@]}"
  git -c user.name="github-actions[bot]" -c user.email="noreply@anthropic.com" \
    commit -q -m "ci(regen): refresh the derived files from $(git rev-parse --short=8 HEAD) via run ${GITHUB_RUN_ID:-local} [skip ci]" -- "${paths[@]}"
  if git push -q origin HEAD:main; then
    printf '%s\n' "$changed"
    echo "pushed=true" >> "${GITHUB_OUTPUT:-/dev/null}"
    exit 0
  fi
  echo "push $try lost the race; regenerating on the new main"
  sleep "${REGEN_BACKOFF:-$((try * 5))}"
  git fetch -q --depth=1 origin main
  git reset -q --hard FETCH_HEAD
done
skip "main kept moving for 5 tries"
