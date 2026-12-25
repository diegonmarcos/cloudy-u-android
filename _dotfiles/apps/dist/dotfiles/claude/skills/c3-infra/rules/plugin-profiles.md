# Plugin profiles and the AGI catalog (#2332)

## Layout
- `profiles/shared`, `profiles/orchestration`, `profiles/agent` hold rules, skills, hooks (and the lean agent definitions under orchestration/agents); `packs/<name>` hold on-demand skills; ponytail and the claude-api skill are packs that keep their own plugin directory. Why: a worker must not pay for orchestrator context. Guard: tests/profiles.py.
- `skills/c3-infra/rules/*.md`, `hooks/*.sh` and `0_claude-sot/agents` are links into the profiles; `hooks/hooks.json` stays where the plugin loader reads it; mirrors receive real files. Why: one source, stable paths for sessions. Guard: tests/profiles.py, check-mirrors.sh.
- `profiles.json` is the manifest: one entry per rule file, skill, hook, agent definition and MCP server, plus the fleet agent catalogue. Why: the UI and the tests read one declaration. Guard: tests/profiles.py.
- `parity.json` maps every hook, rule, fragment, skill and agent of the archived plugins to where it lives now; archived plugin manifests sit in `0_claude-sot/z_archive-plugins`. Why: nothing is dropped silently. Guard: tests/profiles.py.

## Profile detection
- A hook input with an `agent_id` is the Agent profile, without one Orchestration; dispatched containers set `C3_PROFILE=agent`. Why: the hook input is the only per-call fact. Guard: tests/profiles.py (mutants).
- An Orchestration hook sources `_profile.sh` and calls `c3_orchestration_only`, which exits 0 in the Agent profile. Why: workers get the Shared guards and the tracker only. Guard: tests/profiles.py.

## Hook categories
Every hook declares one category in `profiles.json`. Why: the UI groups by it. Guard: tests/profiles.py fails on a hook without one.

| Category | Purpose |
|---|---|
| safeguard | PreToolUse blockers and warnings |
| tracker | publishes sessions and agents to Stores > Agents |
| context | injects context at session start, per prompt or per tool call |
| sync | commits and pushes the backlog and memory at Stop |
| relay | the Telegram relay inbox and the standing answer to questions |
| usage | publishes AI usage |

## Catalog
`0_claude-sot/gen-agi-context.py` renders the manifest, the skill front matter, the rule headings, the hook wiring, the agent definitions and the MCP list into `data/fleet/agi-context.json` of cloudy-u-android; the android workflow `agi-context.yml` regenerates it.

Schema (schemaVersion 1):

* `schemaVersion`, `generated_by`, `version` (plugin version).
* `profiles[]`: id, name, description.
* `categories[]`: id, purpose.
* `plugins[]`: name, profile, version, description, counts {agents, skills, rules, hooks, mcps}, source, last_deploy.
* `archived[]`: name, version, description, mapped_to.
* `items[]`: id, kind (rule|skill|hook|agent|mcp), profile, category (hooks), name, description, why, guard, hard, source, plugin, events, matcher, timeout, script, blocks_or_posts, header, headings, tools, model, start_tokens, loaded_by, version, last_deploy.
* `fleet_agents[]`: id, name, harness, provider, model, location, container, profile, plugin_wiring, tracker {covered, evidence}, agent_key.
* `mirror_sync`: checked, in_sync, total, drifted[], checked_at (from a real check-mirrors run; absent when none ran).
