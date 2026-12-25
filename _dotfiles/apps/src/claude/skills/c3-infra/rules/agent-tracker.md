# Agent tracker (#2219, #2330): every agent in Cloud C3 Stores > Agents

The full design. The code: `hooks/agent-tracker.sh` (the one tracker), `hooks/ai-usage-post.sh post` (its transport), `hooks/hooks.json` (plugin wiring) and `0_claude-sot/settings.project.json` (cloud sessions). API: `infra-api_cloudy-c3-api` (cloudy-u-containers, `shared/libs/ai-sessions.ts`, `routes/aiUsage.ts`). UI: cloudy-u-android `ac_cloud-c3`, `StoresAgents` (StoresFeeds.kt) on the shared `StoresBoardScreen`, drawn by both Stores > Agents and AGI > Agents (#2328).

Rule: every Claude session, every subagent and every fleet agent publishes itself. Why: the list showed 3 sessions while 14 subagents ran. Guard: hooks/tests/agent-tracker.sh, agent-tracker-coverage.sh (test-claude-sot.sh), cloudy-u-containers test-agent-tracker-carriers.mjs.

## Events and rows
| Hook event | Row | status | notes |
|---|---|---|---|
| SessionStart | session | started | started_at; model and session_title (as `name`) when the input carries them; reopens a resumed session |
| UserPromptSubmit | session | working | |
| Stop | session | waiting | `running_agents` = the ids of type subagent in `background_tasks` (Claude Code's task registry): a running row the list lacks lost its stop (#2435) |
| SessionEnd | session | ended | ended=true; the API ends its running subagents (`session_ended`) |
| PreToolUse (matcher `Agent`) | none | | posts nothing: keeps the Agent tool's description on the host until the SubagentStart of that type takes it |
| SubagentStart | subagent | started | agent_id, agent_type, started_at, the description (as `name`); fires again on resume and reopens the row |
| SubagentStop | subagent | completed, or waiting | ended=true; `waiting` and not ended when the agent's transcript shows a background command of its own with no completion notice and no report handed back (#2435); skipped when agent_type is empty (Claude Code internal agents) |
| PostToolUse | the agent's (agent_id), else the session's own | working | last activity, tool NAME, model; one post per agent per 60 s |

Hook input fields read (top level only, never inside tool_input or tool_response): `hook_event_name`, `session_id`, `agent_id`, `agent_type`, `tool_name`, `cwd`, `model`, `session_title`. SubagentStart and SubagentStop carry no description or name (checked against code.claude.com/docs/en/hooks), so a subagent row is named by the Agent tool's `description` (#2388), read at PreToolUse(Agent): the one tool-input field ever sent. It is redacted (secret token shapes, bearer and key=value credentials, URL credentials, opaque runs of 32 characters or more), stripped to characters that need no JSON escaping and capped at 80. PreToolUse carries no agent_id, so the description waits in a per-session queue in the state dir and the next SubagentStart of the same type takes it (`tool_input.subagent_type` is read for that match only, `general-purpose` when absent); parallel spawns keep their order, an entry not taken within 120 s is dropped, a resumed subagent keeps the name it has. Without jq no tool input is read and the row is named by its type.

The queue matches by type only and parallel spawns start in any order, so it swapped the names of agents of one type (#2435). The agent's own record, `subagents/agent-<agent_id>.meta.json` beside the session transcript, is read first (its `description`, redacted the same way), at SubagentStart and again with each activity post; the queue is the fallback. Transcript and record files are read on the host only.

Other agents: `agent-tracker.sh external <agent> <id> [started|working|waiting|ended]` or the same API body. Dispatched hermes and goose runs are posted by `_dispatch/run.sh` (started, a beat every 60 s, ended); dispatched and API claude runs publish through hooks (mirrored project settings, and the claude container's `claude-config/settings.json`).

## Payload (schema 2)
`source:"hook"`, `schema:2`, `kind` session|subagent|external, `session_id`, `parent_session_id` and `agent_id` (subagent), `agent_type`, `name`, `agent` (claude, hermes, goose, ...), `repo` (last path segment only), `host`, `model`, `status`, `tool`, `started_at`, `observed_at`, `ended`. Strings are sanitised and length-capped; empty ones are omitted.

## Privacy
Never sent: prompts, tool inputs (except the Agent tool's description, redacted and capped as above) or outputs, file contents, environment values, tokens, transcript paths, the remote URL. The test sends every such field as a marker and fails if a marker or an undeclared key leaves.

## Never blocks, never fails
The work is detached, curl has connect and total time limits, hook timeout 5 s, exit code always 0, no output. `C3_BEACON_CHILD` (beacon CLI, auth probes) posts nothing.

## Auth
Mesh leg first (no credential), then the public leg with a scoped bearer. The credential goes on curl's stdin config, never in argv, never printed.

## API contract
`POST /ai/usage/claude` accepts schema 2 and the old heartbeat. `GET /agents/sessions[?state=]` returns `generated_at, active_s, alive_s, retention_s, counts{active,idle,history}` (sessions), `subagent_counts{...}` and `sessions[]`: `session_id, kind, agent, host, repo, name, model, status, tool, first_seen, started_at, last_activity, age_s, state, ended, ended_at, ended_by, subagent_count, subagents[]`; a subagent has `agent_id, parent_session_id, agent_type, repo, host` and the same time, state, status, name, model, tool fields.

## States and retention
Active = activity within 5 min. A subagent that has not stopped stays Active while quiet for up to 1 h, since a long tool call or a wait on its own background command posts nothing (#2435), and so does its session. Idle = not ended, quiet longer. History = ended, or idle over 24 h (`ended_by` timeout). A subagent's activity counts as its session's. An older post never rewinds a newer one; only a later start reopens an ended row. Retention 30 days; at most 2000 sessions and 300 subagents per session.

## UI contract
Each session row shows its subagent count and expands to its subagents: type, description (name when known), state, started and last activity. A page (Active | Idle | History) lists the sessions in that state or holding a subagent in it, with the subagents in that state nested. Header and chips count sessions and subagents, e.g. `Active 15 (3 sessions, 12 subagents)`. Filters: by host, by repo, by type, search. Every field the page showed before stays. One shared composable for Stores and AGI.

## Distribution
`sh 0_claude-sot/deploy-all.sh` copies the hooks and the wiring to every mirror repo; local sessions get the plugin through `enabledPlugins`. An API change ships before the hooks that need it.
