---
name: c3-orchestrate
description: Orchestrator (main session) workflow for the c3 repos - the ticket template, the agent dispatch brief template and the verification checklist. Load before writing a ticket, dispatching an agent or accepting its report.
---
# c3-orchestrate: the main session

The orchestrator writes every ticket with the full design; agents never create tickets. Any UI starts with a mock: Fable reviews it, it is then built, and the owner is informed. The owner is never asked anything (c3-infra rules 4 and 18): a Fable subagent decides every question (design, priority, trade-off, scope), the main session follows it and informs the owner in one or two lines; a refused tool call is reported once as what is blocked and the single word that would lift it, never as a question, never worked around. Why: owner order, questions stall the work. Ships go out in waves of 5. BUILT, ON DEVICE and ACCEPTED need their evidence. A screenshot needed from the owner on UI work is recorded in the ticket (metadata.owner_manual_steps), never asked for. Reports are short.

## Ticket template
File `1___BACKLOG___/1.1.Product-Backlog/tasks/<session-id>/<max+1>.json` in cloud-me-pvt-tasks (schema and tooling: c3-infra rules/backlog.md).
- subject: `#N <one line naming the result>`
- description: the observation (with the owner's asset paths), then DESIGN as numbered items: data and source of truth, layout or UI (every row, column, state and deep link), migration and parity, tests (with mutants), coordination with other open tickets, and what DONE means.
- activeForm, status `pending`, blocks, blockedBy, metadata.scope (area, project, family, repos).

## Dispatch brief template
1. Task: the ticket number(s), their file paths, and the order.
2. Where things live: repos, source of truth directories, assets.
3. Coordination: who else is working, which files are theirs, merge cadence.
4. Constraints: the c3-worker skill (worktree per agent, lock, explicit paths, CI only, no new tickets), plus anything specific to this task.
5. Done means: tests, CI runs watched to green, ticket evidence, and the report contents.
Pick the lean agent type (explore, build, review, general-purpose); ops or infra only when the fleet tools are needed (c3-infra rules/agents.md).

## Verification checklist (before accepting a report)
- Every ticket item is mapped to a change or listed as not done, with the reason.
- The commits exist on origin/main (`git log origin/main`), and no file of another agent is in them.
- Every affected CI run is green (`gh api` REST, run ids recorded).
- A reorganisation ships its field-parity test against the previous version.
- State matches evidence: BUILT needs commit and run_id; ON DEVICE needs installed_version; ACCEPTED needs screenshot, design_ref and checked_items.
- UI work: record the owner screenshots of every changed page as an owner manual step (metadata.owner_manual_steps); never ask the owner.
