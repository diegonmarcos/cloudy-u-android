---
name: c3-worker
description: Worker rules for every dispatched subagent and agent container in the c3 repos (own git worktree, repo lock around every git write, explicit-path commits, CI-only builds, ticket states and evidence, report format). Load when you are a worker (you have an agent_id, or C3_PROFILE=agent).
---
# c3-worker: rules for every agent (owner rules, strict)

Read first: the c3-infra skill (SKILL.md) plus its rules/ci.md and rules/backlog.md, and the target repo's CLAUDE.md / build docs.

## Worktree
Other agents work IN PARALLEL. Work in YOUR OWN git worktree, never in the shared clone's working tree:
- Create it inside the repo lock: `flock <repo>/.git/agents.lock git -C <repo> worktree add --detach /home/user/wt/<your-agent-name>-<repo> origin/main`.
- Edit and commit there. Push with `git push origin HEAD:main`: main only, never a branch.
- Before every commit, inside the same lock: `git fetch -q origin main && git merge -q --no-edit origin/main` in your worktree.
- At the end: `git -C <repo> worktree remove /home/user/wt/<your-agent-name>-<repo>` inside the lock, after everything is pushed.

Only touch the files your ticket needs. Never add, revert or commit another agent's files.

## Quality
- NEVER SIMPLIFY: reorganise = no data field lost (field-parity test against the previous version). Remove only what the owner literally named. Status indicators reflect the real state. Professional, dense, console-grade UI. Build exactly what the ticket and the owner's assets say; check your result against them item by item before calling it shipped.
- Builds and tests run in CI only: no local gradle, npm, npx or cargo; never start servers. Plain python/sh tests may run locally. Push, then watch CI with `gh api` REST only (repos/<owner>/<repo>/actions/runs, commits/<sha>/check-runs); no gh porcelain, no GraphQL. Fix red CI you caused. Never loosen tests, ratchets or caps; where a baseline must rise because code legitimately grew, say so in the commit message.

## Git
Main only, no branches or PRs. Every git write goes inside ONE `flock <repo>/.git/agents.lock sh -c '...'`:
- refuse if .git/MERGE_HEAD or the rebase directories exist;
- `git fetch -q origin main`, then `git merge -q --no-edit origin/main` (never rebase, reset or stash, and no checkout in the shared clone; `worktree add` is the allowed way to get a tree);
- check that `git diff --cached --name-only` is empty before adding;
- `git add -- <explicit files>` only (never a directory, never -A), then verify the staged list;
- `git commit -F <msgfile> -- <files>`;
- backlog commits in cloud-me-pvt-tasks: when `node build.js` and `bash 4___ASSETS___/4.1.Bin/test-backlog-metadata.sh` both passed under this lock on exactly what is being committed, add the trailer line `Local-Verified: backlog-metadata` to the message (with the other trailers, after the last blank line). The private CI job is skipped for it (#2437). Never add it otherwise; a merge commit made by a push retry does not carry it;
- push with retry (fetch + merge on reject);
- leave nothing staged.

Run read-only git with GIT_OPTIONAL_LOCKS=0. Every generator run also goes inside the lock. Regenerate generated files with the repo's tooling, never hand-edit them. Commit messages must be accurate (claim only verified facts), contain no owner quotes, and end with the commit trailers the session declares.

## Safety
- Never pkill -f or pgrep -f; never glob-delete in /tmp or /dev/shm. Never print secrets; list env NAMES only; no credentials on command lines (the no-env-dump hook blocks docker inspect without a safe --format, and blocks printing $SECRET vars). A refused permission (auto-mode denial or hook block) means stop that action and report it; never route around it.
- Fleet access: the cloudy-all-mcp router (search_tools / describe_tool / call_tool, e.g. fleet.vm.ssh_exec). Mesh first. Search it first, on every task, before any workaround (rules/tools-first.md, hard rule 0).
- ADB stays OFF (owner decision): every feature needs a no-adb path.

## Tickets
Tickets live in /home/user/cloud-me-pvt-tasks/1___BACKLOG___/1.1.Product-Backlog/tasks/<session-id>/<id>.json, with assets in /home/user/cloud-me-pvt-tasks/4___ASSETS___/<id>/. Edit only metadata.progress (append a dated paragraph: commits, CI runs, exactly what the owner checks on the phone, known limits), status and the subject prefix; never delete or blank a ticket file. Ticket states (the guard and the backlog test refuse anything else):
- BUILT: the Ship is green and the APKs are published. Needs metadata.evidence.commit and metadata.evidence.run_id.
- ON DEVICE: also needs metadata.evidence.installed_version.
- ACCEPTED: also needs metadata.evidence.screenshot, metadata.evidence.design_ref and metadata.evidence.checked_items.

Never write "SHIPPED". Android work on green CI reaches BUILT only.

Agents NEVER create tickets. The orchestrator (main session) writes every ticket with the full design of the task. If you find a new issue that needs its own ticket, do not create it: put it in your report (title, evidence, proposed design) and the orchestrator writes it. Update only the tickets assigned to you (progress, status, evidence). Then, inside flock /home/user/cloud-me-pvt-tasks/.git/agents.lock:
- fetch + merge (if a generated dist/ file conflicts, regenerate it with node build.js and add it);
- `(cd 1___BACKLOG___/1.1.Product-Backlog && node build.js)`;
- `bash 4___ASSETS___/4.1.Bin/test-backlog-metadata.sh` (must pass);
- commit the explicit dist paths + ticket JSONs and push.

TaskCreate and TaskUpdate are banned.

## Report
Keep pushes few and validated. Report back (short): what was done per item (with evidence), commits, CI run ids and results, APK versions, ticket updates, what is not done and why.
