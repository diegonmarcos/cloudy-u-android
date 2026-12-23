# Shared by the memory hooks (#2098): locate the am tool and the memory repo checkout.
# am: the mirror (.claude/hooks/c3 -> .claude/agents-memory), the SoT plugin (cloud-marketplace/c3-infra/hooks ->
# 0_claude-sot/agents-memory), or $CLAUDE_PROJECT_DIR/.claude/agents-memory. AM_DIR overrides.
am_dir() {
  local h c; h="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
  for c in "${AM_DIR:-}" "$h/../../agents-memory" "$h/../../../agents-memory" "${CLAUDE_PROJECT_DIR:-.}/.claude/agents-memory" "${CLAUDE_PROJECT_DIR:-.}/0_claude-sot/agents-memory"; do
    [ -n "$c" ] && [ -f "$c/am.mjs" ] && [ -f "$c/memory.schema.json" ] && { (cd "$c" && pwd); return 0; }
  done
  return 1
}
# The memory repo checkout (same search as am.mjs findRepo), or nothing.
memory_repo() {
  local n c
  for c in "${AM_ROOT:-}" "${CLAUDE_PROJECT_DIR:-.}/../cloud-me-pvt-my-ai" "${AGENT_GIT_TREE:-/nonexistent}/cloud-me-pvt-my-ai" "$HOME/git/cloud-me-pvt-my-ai" "$HOME/cloud-me-pvt-my-ai" "${C3_MEMORY_DEFAULT_REPO-/home/user/cloud-me-pvt-my-ai}"; do
    [ -n "$c" ] && [ -d "$c/4___ASSETS___/4.3.Memory" ] && { (cd "$c" && pwd); return 0; }
  done
  return 1
}
