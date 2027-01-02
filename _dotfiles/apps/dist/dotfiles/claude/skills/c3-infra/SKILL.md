---
name: c3-infra
description: Owner rules for ANY fleet, Android app, CI, GitHub Actions, backlog/ticket, MCP, Caddy/addressing, secrets or agent-orchestration work in the c3 repos (cloud-*, _git-repos-master). Load before acting.
---
# c3-infra: owner rules

Hard rules first, index last. Each rule has a one-line why in `rules/*.md` (read the file for your topic on demand). Guards are named where one exists: `hooks/` scripts block at tool-call time, `scripts/guard.sh` checks this plugin in CI.

## Hard rules (every session, every agent)
0. **Tools first: every task starts by searching the C3 MCP Router `cloudy-all-mcp` (search_tools, describe_tool, call_tool) for the tool it needs, before any shell workaround, script or raw curl, and nothing is called missing before a search came back empty.** The router fronts every MCP the owner declares (Cloud Me holds the directory, Cloud SuperIntel > Context shows it); it is a search tool, never a tool list, and it is the only MCP server any session or agent loads (rules/tools-first.md). Why: an unsearched tool looks exactly like a missing one, and loading the backends costs about 45k tokens per agent. Guard: router-first reminder hook, test-claude-sot.sh router-only and plugin checks.
1. Main only. No branches, no PRs; commit and push straight to main. Why: owner order, branches rot. Guard: hooks no-branch-create, main-only-push. Every agent works in its own detached worktree and pushes HEAD:main; staging is by explicit path only (rules/agents.md; hook no-git-add-all).
2. Never print or hardcode a secret; secrets files stay encrypted; no credentials as CLI args. Why: logs and transcripts leak. Guard: hook no-secrets-commit.
3. Never quote the owner verbatim in commits, comments, specs or tickets; neutral third-person prose. Why: publication rule. Guard: none.
4. **The owner is never asked anything.** Every question (design, priority, trade-off, scope) is decided by a Fable subagent; the main session follows the decision, then informs the owner in one or two lines. A tool call refused by auto mode or a hook is reported once, as a plain statement of what is blocked and what single word from the owner would lift it, never as a question and never repeated; move on to other work. Never split or reshape a change to slip under a guard or refusal. Decide, deploy, verify, record each decision in the ticket's STATUS line and the session report, without waiting for a reply. The C3 infra bot (`infra_devops telegram_send`) carries decisions taken and reports the owner asked for, never a question or progress; its only poll is "approve X: yes/no" for an action a refusal or hook requires the owner to approve (rules/relay-inbox.md). Why: owner order, a question or a silent workaround costs the owner more than a reversible decision. Guard: hooks owner-auto-answer (AskUserQuestion) and owner-question-guard (a question written in the reply, at Stop).
5. Do only what was asked; explain/how/what-is questions are read-only. Why: scope creep costs trust. Guard: none.
6. Reports are short: result, files touched, verification, blockers. Why: token budget. Guard: none.
7. "New task" is a ticket: write it to the Product Backlog (repo cloud-me-pvt-tasks) first, build, test, push (rules/backlog.md). Why: single task ledger. NEVER use TaskCreate/TaskUpdate for tickets (they truncate the session store and delete tickets); tickets are files, never deleted or blanked. Guard: test-backlog-metadata.sh, hooks ticket-guard, backlog-session-start, backlog-stop-push.
8. Builds run in CI only. No local Gradle, no npm/npx, never start servers; `build.sh build` after source edits. Why: runners are the only trusted builders. Guard: hook no-local-gradle.
9. Android work is not done on green CI: it reaches BUILT, then ON DEVICE, and is ACCEPTED only with screenshot, design reference and checked items (rules/backlog.md). Why: CI cannot see the device. Guard: hook ticket-guard, test-backlog-metadata.sh.
10. One agent at a time, within about 14% of the daily token budget; Opus orchestrates, Sonnet workers. Why: the budget is shared across sessions. Guard: none.
11. Never `pkill -f`/`pgrep -f`; never glob-delete in /tmp or /dev/shm; one Gradle/Android build at a time. Why: it killed the shell (2026-10-15). Guard: hooks no-pkill-pgrep-f, no-glob-rm-tmp.
12. Declarative: edit the source, never a generated copy (DO NOT EDIT headers); dist is committed code. Why: drift. Guard: per-repo byte-equal guards.
13. Agents start at ≤20k tokens. Pick the lean type; use `ops`/`infra` only when the task needs the fleet MCPs. Measure with a probe. Why: fleet MCP schemas cost about 45k tokens per agent. Guard: guard.sh lean-agent check.
13. Addressing: mesh first, public bearer fallback; c3-pvt/c3-pub; mesh names in the mesh namespace, never a public TLD; the vault is never put behind an edge gate the client cannot satisfy. Why: tickets #1100/#1104/#1117/#1123. Guard: fleet-addressing guard in cloudy-u-containers CI.
14. GitHub work uses the `gh` CLI or the router `cloudy-all-mcp` (`github.*`). Agents load ONLY the router and search it before assuming a tool is missing (rules/agents.md, #2110). The GitHub MCP server and every fleet backend are denied (`deniedMcpServers`). Why: about 28k tokens per session for tools that duplicate gh. Guard: settings.json deniedMcpServers.
15. No cost-affecting changes (machine types, paid instances) without explicit approval. Why: free-tier fleet. Guard: none.
16. **NEVER SIMPLIFY. 'Organize', 'clean up', 'redesign' or 'reorg' never means removing or reducing anything. Every declaration, group, filter, action, column, status detail, page and data point stays; organization only adds structure (grouping, filters, search, sort, hierarchy, detail views). UIs are professional operations-console grade: dense, rich, complete. Before shipping any reorg, diff the previous version and prove (with a test) that nothing was removed. Status indicators must reflect the real underlying state, never a proxy (e.g. ADB 'up' only from a real adb round-trip with Wireless debugging on). Why: owner order, reorgs silently dropped data. Guard: none.**
   **Definition (owner): REORGANISE = new UI display, NO data field lost; fields are only rearranged. SIMPLIFY happens only when the owner literally says 'simplify'. Any reorg must ship with a field-parity test against the previous version.** Why: owner order, same as rule 16. Guard: none.
17. **Every app is multiplatform, never Android-only.** A new app, and every app being changed, keeps its UI and logic in `app/src/commonMain` (Compose Multiplatform); Android-only code is limited to expect/actual seams for platform APIs. Its web (wasm) build is generated from that same source by the same commit (`build.json` `web.shared`) and published with the APK. No hand-written web project, no mock web page, no Android-only app. Why: owner order (#2351, #2456): the APK and the web build are one app. Guard: the #2456 hand-made-web guard and wasm-purity-guard.
18. **Fable decides; the owner is informed.** Any question for the owner — a design choice, an option between approaches, a mock review, a 'should I' — goes to Fable (Agent, model fable, read-only, a decision under 150 words). The session follows Fable's decision, does the work, and tells the owner the decision taken and why, in one or two lines. The owner is never asked a question. Items only the owner can do (refused permissions, device checks and screenshots, spending) are also decided by Fable and recorded as metadata.owner_manual_steps in the ticket, never asked. Why: owner order 2026-12-29. Guard: none.

## Index (load on demand)
The plugin is split into profiles (rules/plugin-profiles.md): with an `agent_id` (or `C3_PROFILE=agent`) you are a worker, so load the c3-worker skill; otherwise you are the main session, so load c3-orchestrate. Hard rules above are Shared.

| File | Profile | Topic |
|---|---|---|
| rules/tools-first.md | shared | the C3 MCP Router first on every task: search, describe, call; router only; where the MCP directory is declared |
| rules/declarative.md | shared | source of truth, generated copies, lifecycle, submodules |
| rules/addressing.md | shared | mesh vs public, c3-pvt/c3-pub, mesh namespace, vault, exposure |
| rules/ci.md | shared | CI-only builds, Gradle, GHA tools, emulator tests |
| rules/session-survival.md | shared | dead shell recovery, disk, /tmp, one clone per repo and one worktree per agent |
| rules/security.md | shared | secrets, gitleaks, geo-fence, MCP auth |
| rules/plugin-profiles.md | shared | profiles, hook categories, detection, the AGI catalog |
| rules/agent-tracker.md | shared | every session, subagent and fleet agent in Stores > Agents: events, payload, privacy, API, states, UI |
| rules/owner.md | orchestration | workflow, reporting, quality, publication |
| rules/backlog.md | orchestration | tickets: schema, build, test, push, closing, phone check |
| rules/agents.md | orchestration | orchestration, token budget, lean agents, tools |
| rules/relay-inbox.md | orchestration | c3-bot Telegram relay inbox, lease, reply routing, session tag |

| Skill | Profile | When |
|---|---|---|
| c3-orchestrate | orchestration | ticket template, dispatch brief, verification checklist |
| c3-worker | agent | worktree, lock, explicit paths, evidence, report format |
| c3-android, c3-fleet, c3-containers, c3-mail | packs | on demand by topic (ponytail and claude-api ship as their own plugins) |

## Delivery
Source of truth: `0_claude-sot/` in the repo `_git-repos-master` (GitHub `diegonmarcos/_git-repos-master`, local clone `/home/user/git-repos-master`), which holds this plugin (`0_claude-sot/cloud-marketplace/c3-infra`), `agents/`, `settings.project.json`, `permissions-fleet.json` and the dotfiles engine (`0_claude-sot/engine/deploy-dotfiles.sh`). Owner order 2026-11-25: everything flows from there to every child repo. cloudy-u-linux `da_my-ai/data/claude` is a generated child mirror (README header "GENERATED ... DO NOT EDIT"), kept so local sessions can still load the plugin from its `cloud-marketplace` path. The former plugin repo `c3-infra-plugin` is archived (`z-archived_c3-infra-plugin`) and is not a source. Local sessions use the plugin via `cloud-marketplace` + `enabledPlugins`. Claude Code cloud sessions do NOT install plugins (docs: cloud-environments, "What carries over"), so `sh 0_claude-sot/deploy-all.sh` runs the engine on this repo and on every repo in `mirror-repos.txt` with a local clone (`--check` exits 1 on drift): it refreshes `_dotfiles/apps/src/claude`, renders `_dotfiles/apps/dist/dotfiles/claude`, and copies this skill to `<repo>/.claude/skills/c3-infra`, the hooks to `<repo>/.claude/hooks/c3`, the agents to `<repo>/.claude/agents`, and `settings.project.json` (hooks wired) to `<repo>/.claude/settings.json`. Edit `0_claude-sot` in `_git-repos-master`, never a mirror, never cloudy-u-linux `da_my-ai/data/claude`. Verify with `0_claude-sot/test-claude-sot.sh`.
