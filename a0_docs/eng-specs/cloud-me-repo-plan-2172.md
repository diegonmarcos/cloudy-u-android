# Cloud Me repo rearrangement: PLAN ONLY (ticket #2172 part 8)

Status: PLAN READY, awaiting owner confirmation. Nothing was renamed, created or archived. No GitHub write call was made.
Facts below come from `gh api` reads, the GitHub search API and `git grep` over the fleet clones listed in section 3.

## 1. Mapping (current to target)

| Role | Today | Visibility | Target | Action | Notes |
|---|---|---|---|---|---|
| lnktree | `cloud-me-pub-profiles-_lnktree` | public | `cloud-me_lnktree` | RENAME | Member of the `cloud-me-pub-profiles-*` family (hub `cloud-me-pub-profiles-___`, SPLIT-PATHS.txt, symlinks). Its GitHub Pages URL does NOT redirect after a rename: check where the linktree site is served before renaming. |
| buro | none | private | `cloud-me_buro` | CREATE | No Buro repo exists today. Buro pack sources are spread over `cloud-me-pvt-configs/buro-pack` (bake-buro-pack.py, packs.json) and the packs `me-financial`, `me-portfolio`, `me-events` that `BuroPacks.REPO_OF` files under `cloud-me-pvt-data`. Owner decision needed: which folders move into the new repo (proposal: the three pack sources plus `buro-pack`). |
| vault | `cloud-me-pvt-vault` | private | `cloud-me_vault` | RENAME | The biggest blast radius (659 files in the six repos reached). Folders: Apks, Identity, Linux-Containers, Linux-Desktop, Linux-Terminal, Shared, 0_hub. |
| data | `cloud-me-pvt-data` | private | `cloud-me_data` | RENAME | Data-only since 2026-10-28 (MOVED-TO-VAULT.md): journal, logs, reports, profiles, health, pages. |
| configs | `cloud-me-pvt-configs` | private | `cloud-me_configs` | RENAME | Folders Apks, Linux-Containers, Linux-Desktop, Linux-Terminal, Shared, buro-pack, fleet-data, profile. `cloud-me_configs` is ALREADY the logical name in cloud-me-api (`/me/repos/cloud-me_configs/file`) and in `CloudMeApiData.REPO`. |
| (not in the list) tasks | `cloud-me-pvt-tasks` | private | stays `cloud-me-pvt-tasks` | NO CHANGE | The backlog ledger. The session hooks, `C3_BACKLOG_REPO`, the registry outline sync and 340 files in the six repos name it; it is not a section of Cloud Me. If the owner wants uniformity later it becomes `cloud-me_tasks` as a separate, later change with the same recipe. |

Other `cloud-me-*` repos found by the search API (`cloud-me-___`, `cloud-me-pvt-___`, `cloud-me-pub-___`, `cloud-me-pvt-notes`, `-cgc`, `-my-ai`, `cloud-me-pub-shared`, `cloud-me-pub-profiles-{___,leaf.y,nexus.z,stark.x,prf-prs}`, `z-archived_cloud-me-pub-data`, `z-archived_cloud-me-pvt-legacy`, `z-archived_cloud-me-pvt-containers`) are outside the five and keep their names. The app's Profile > Repos > Cloud Me filter matches both prefixes (`cloud-me-` and `cloud-me_`), so they stay listed.

History note: the underscore names are the PRE-rename names. `cloudy-u-containers/.claude/mcp-auth-headers.sh` says "a checkout still named cloud-me_vault, the pre-rename name, is read too", and `cloud-me-api` still keys its allow-list `cloud-me_configs`, `cloud-me_cgc` while its ssh URLs point at `cloud-me-pvt-*`. The plan therefore moves the repos back to the older scheme; the 70-odd existing `cloud-me_*` references need no edit, they start to match the real name.

## 2. The one declaration in the app (done in code, no rename executed)

`ac_cloud-me/build.json` `ui.cloud_me_repos` declares the five roles: `repo` (name in use today) and `target` (name wanted), the visibility, whether it is fetched online (lnktree), and which bar sections map onto which top-level folder. `app/build.gradle` validates it and writes the asset `cloud-me-repos.json`; `CloudMeRepos.kt` reads it. The rename in the app is the ONE-LINE change of `repo` per role (flip to the `target` value) once the GitHub rename is done. Until then the viewers and the filter already accept both names (`CloudMeRepos.matches`, `RepoFoldersScreen.load` match `repo` or `target`). Not yet on this declaration, to move there in step 1b: `BuroPacks.REPO_OF` (BuroPackLoader.kt), `CloudMeApiData.REPO`, WebPage.kt's repo text, `ui.account.forges[].repo` and `ui.account.vault.sources[].repo_dir` (all in ac_cloud-me), `FleetDataHost.kt` (libs), `AiData.kt` (Cloud SuperIntel).

## 3. Reference inventory (git grep -F, files; excludes the backlog ledger `1___BACKLOG___`, which is history and is never rewritten)

Repos reached: cloudy-u-android (the worktree at origin/main), cloudy-t-infra (FRESH shallow clone, the local .git is corrupt), cloudy-u-containers, cloudy-h-webapps-mob, diegonmarcos.github.io (fresh clone), git-repos-master (the SoT), plus the three repos themselves (`cloud-me-pvt-vault`, `-configs`, `-tasks`). Not reachable from this session: cloud-u-linux, the z-archived repos, GitHub org/user settings (deploy keys, Actions secrets, webhooks: `gh api .../keys` and `/hooks` are blocked by the session proxy).

Files per name and repo:

| repo | pvt-vault | pvt-data | pvt-configs | pvt-tasks | pub-profiles-_lnktree | `cloud-me_*` (already) |
|---|---|---|---|---|---|---|
| cloudy-u-android | 400 | 37 | 58 | 89 | 32 | 46 |
| cloudy-t-infra | 90 | 23 | 14 | 35 | 13 | 19 |
| cloudy-u-containers | 34 | 25 | 18 | 28 | 19 | 37 |
| cloudy-h-webapps-mob | 13 | 3 | 4 | 27 | 3 | 3 |
| diegonmarcos.github.io | 28 | 9 | 10 | 54 | 15 | 8 |
| git-repos-master | 94 | 89 | 73 | 107 | 76 | 29 |
| cloud-me-pvt-vault (self) | 17 | 5 | 12 | 29 | 7 | 3 |
| cloud-me-pvt-configs (self) | 5 | 4 | 5 | 2 | 3 | 4 |
| cloud-me-pvt-tasks (self) | 15 | 6 | 6 | 31 | 6 | 6 |

Split by kind (vault / data / configs / tasks, files, six repos reached): CI and actions 127 / 0 / 2 / 1; code (kt, go, mjs, py, sh, gradle) 58 / 18 / 21 / 139; config and data (json, yml) 378 / 92 / 90 / 64; docs (md, html, canvas) 91 / 74 / 62 / 134.

The reference classes that matter, with where each lives:

1. CI that clones the vault by name (`repository: diegonmarcos/cloud-me-pvt-vault`):
   - cloudy-u-android: 110 workflows in `.github/workflows`, generated from `1_cicd/src/cicd/*.yml` (112 sources) through `1_cicd/dist/cicd` (110) by the workflow engine (`1_cicd/src/scripts/cloud-ship-repo-workflow-engine.sh`, `./9_others/build.sh`). The edit is the SOURCE template plus a regenerate, never 110 hand edits. `.github/actions/fleet-private/action.yml` checks out `cloud-me-pvt-configs` (sparse `fleet-data`) with `ANDROID_SIGNING_VAULT_TOKEN`.
   - cloudy-t-infra: `.github/actions/fetch-vault/action.yml` (source `1_cicd/src/actions/fetch-vault`, dist copy) clones `git@github.com:diegonmarcos/cloud-me-pvt-vault.git` with the read-only deploy key `VAULT_DEPLOY_KEY`; `overlay-vault-files`, `sops-copy`, `sops-cover`, `sops-gen-sshkey`, `sso-oidc-issue/deliver`, `vault-mtls-issue`, `vault-provision`, `vault-emit-sections`, `github-secrets-sync`, `lint-secrets-coverage`, `lint-agent-credential`, `lint-pipeline`, `gcp-vm-project-audit`, `ship-wrangler` (16 workflow files).
   - cloudy-u-containers: `.github/workflows/no-sops-in-public-guard.yml`.
2. Deploy keys and tokens: `VAULT_DEPLOY_KEY` (read-only ssh key on the vault repo), `ANDROID_SIGNING_VAULT_TOKEN` (reads the configs repo), the cloud-me-api per-repo keys `CME_KEY_CONFIGS_B64`, `CME_KEY_CGC_B64`, `CME_KEY_CONTAINERS_B64` (sops env_file values, one deploy key per repo). A deploy key, an Actions secret and a webhook belong to the repo id, not to the name: they survive a rename. Verify once after each rename by running the consumer (a fetch-vault run, a cloud-me-api reload).
3. Services: `cloudy-u-containers/infra-api_cloud-me-api/build.json` (`repos.list[].ssh` = `git@github.com:diegonmarcos/cloud-me-pvt-configs.git`, logical name `cloud-me_configs`), `infra-api_cloud-me-go-api` (build.json, runtime.json, parity_test.go), `_cloud-data-consolidated.json` in the mcp services (`cloud-me_vault` allow-lists), `.claude/mcp-auth-headers.sh` (checkout dirs `~/cloud-shared-store/git/cloud-me_vault` and `cloud-me-pvt-vault`), the Gitea mirror policy (`infra-dat_gitea` `mirror_policy.exclude` lists `cloud-me-pvt-vault`: it MUST be updated with the new name or the vault would be mirrored to Gitea).
4. Vault paths: `VAULT_PATH` (17 files), `~/git/cloud-vault/...`, `Shared/configs/devices`, `Shared/configs/profile-secrets.json` (`ui.account.vault` in build.json). Paths inside the repo do not change; only the repo-dir name where a clone is looked up by name.
5. App code (cloudy-u-android): `BuroPacks.REPO_OF` (packs to repo names), `CloudMeApiData.REPO/DIR`, `WebPage.kt`, `ui.account.forges[].repo`, `ui.account.vault.sources[].repo_dir` (3 sources), `FleetDataHost.kt`, `AiData.kt`, Cloud Drive `data/repos.sot.json` and its `RepoSot` (the clone list: names are the folder names Cloud Drive clones into) plus Declarations.kt, about 40 JVM and shell tests that assert names.
6. Registry and SoT (git-repos-master): `0_registry/projects-repos.json` (the repo tree and `renamed_from` entries), `gen-registry.js`, `0_registry/clone.sh` (`repo-master/1.2.Cloud-me/Pvt/cloud-me-pvt-vault -> ~/cloud-shared-store/git/cloud-me-pvt-vault`), the vendored `registry-outline.json` of the backlog, `0_hub` repos.json, docs (about 190 files), `.claude` settings and skill rules that name the ledger repo.
7. Sites: diegonmarcos.github.io (82 files: dashboards and docs that link the repos), cloudy-h-webapps-mob (37 files).
8. The five repos' own content: README, CLAUDE.md, `.github` workflows, `.sops.yaml` (check path rules), `0_hub` symlinks, submodules `.gitmodules` of hub repos that point at the old URL.
9. Releases and packages: Cloud Me reads Buro packs from GitHub releases named `buro-packs-*` of the owning repo (`BuroPacks.RELEASE_PREFIX`); release asset URLs redirect after a rename, GHCR packages are NOT renamed with the repo.

## 4. GitHub rename behaviour (what redirects, what does not)

- `git` over https and ssh, the web UI and the REST API (`/repos/owner/old`) redirect to the new name (301). The redirect lasts until a NEW repo is created with the old name under the same owner: never create a repo named `cloud-me-pvt-vault` after the rename.
- Stars, issues, deploy keys, Actions secrets and variables, webhooks, releases and the repo id are kept.
- NOT kept: a GitHub Pages project URL (`owner.github.io/<repo>/`), GHCR packages, local clones' remote URLs (they keep working through the redirect but should be updated), anything that matches the name as a plain string (our configs, workflow `repository:` lines are fine through redirect but should be updated so the redirect is not load-bearing), a fine-grained PAT scoped to the repo by name (it is scoped by id and survives; classic tokens are unaffected).
- Cloud Drive clones into a folder named after the repo. After the rename the folder on the phone keeps the old name until it is re-cloned; the app accepts both (`repo` or `target`), and Drive's clone job uses the name from `repos.sot.json`.

## 5. Step-by-step migration (references first, renames last)

Order of repos to rename: data, configs, vault, lnktree (smallest blast radius first), then create buro. One repo per day, each with its own rollback point.

Step 0, freeze and confirm (owner): confirm the mapping table (tasks stays, buro content, lnktree Pages), pick the day, ask for no ship in flight (`gh api repos/diegonmarcos/cloudy-u-android/actions/runs?status=in_progress`).

Step 1, make every reference tolerant of BOTH names, then point them at the target (still before any rename; everything keeps working because the old name is still the real one):
 1a. cloudy-u-android `ui.cloud_me_repos` (shipped with #2172) is the app declaration. Done.
 1b. Move the remaining app names onto it: `BuroPacks.REPO_OF`, `CloudMeApiData.REPO`, forges `repo`, vault `sources[].repo_dir`, `FleetDataHost`, `AiData`, Cloud Drive `repos.sot.json` (add the target name as `renamed_from`-style alias; the clone list accepts both).
 1c. cloudy-t-infra: change the `fetch-vault` source action and the 15 other workflows to read the repo name from ONE repository variable (`vars.CLOUD_ME_VAULT_REPO`, default `diegonmarcos/cloud-me-pvt-vault`), regenerate dist, run `lint-pipeline`. Same variable pattern for the android generator (`1_cicd/src/cicd/*.yml`, one template edit, regenerate the 110 workflows) and `fleet-private` (`CLOUD_ME_CONFIGS_REPO`). Changing the variable is then the single switch at rename time.
 1d. cloudy-u-containers: cloud-me-api `repos.list[].ssh`, cloud-me-go-api build.json/runtime.json/parity test, `mcp-auth-headers.sh` (search both dirs, as today), `_cloud-data-consolidated.json` allow-lists (both names), Gitea `mirror_policy.exclude` (BOTH names, added now), `no-sops-in-public-guard.yml`.
 1e. git-repos-master: `0_registry/projects-repos.json` + `gen-registry.js` (`renamed_from` of each target), `clone.sh` (target path, old path kept as a symlink), `0_hub` repos.json, `1.1.Product-Backlog/data/registry-outline.json` refresh (`tools/sync-registry-outline.sh`) so `test-backlog-metadata.sh` accepts both. Then `sh 0_claude-sot/deploy-all.sh` for the mirrors.
 1f. diegonmarcos.github.io and cloudy-h-webapps-mob: links and docs; regenerate their dashboards.
 1g. Run `sh 0_claude-sot/test-claude-sot.sh`, the android `test/test-*.sh`, and Ship Cloud Me, Cloud Account, Cloud Drive: all green BEFORE any rename.

Step 2, per repo, in the order above:
 2a. Tag the current head of the repo `pre-rename-2172` (rollback anchor) and note the repo id (`gh api repos/diegonmarcos/<old> -q .id`).
 2b. Rename: `gh api -X PATCH repos/diegonmarcos/<old> -f name=<new>` (owner token). For lnktree: first check how the Pages site is published; if it is served at `diegonmarcos.github.io/<old>/`, update every link to the new path in the same hour or keep a stub.
 2c. Verify the redirect and the keys: `git ls-remote git@github.com:diegonmarcos/<old>.git` still answers; `gh api repos/diegonmarcos/<old>` returns 301 to the new name; run one consumer: a `fetch-vault` workflow_dispatch for the vault, a cloud-me-api reload for configs, a Cloud Me fleet-private job for configs.
 2d. Flip the variables (`CLOUD_ME_VAULT_REPO`, `CLOUD_ME_CONFIGS_REPO`) to the new name; flip `repo` to the `target` value in `ui.cloud_me_repos` (one line per role) and in the 1b names; ship Cloud Me; re-clone on the phone through Profile > Repos (Clone the Cloud Me repo) and check the viewer lists the folders.
 2e. Update local clones: `git remote set-url origin git@github.com:diegonmarcos/<new>.git` in `~/cloud-shared-store/git/*` and every worktree; rename the checkout dir only after the sessions using it end.

Step 3, create `cloud-me_buro`: `gh repo create diegonmarcos/cloud-me_buro --private`, add a read-only deploy key if a service needs it, seed it from the agreed folders with history (`git filter-repo --path buro-pack` on a scratch clone, push), add it to the registry, `ui.cloud_me_repos` `repo` = `cloud-me_buro` (the declaration already names `cloud-me-pvt-buro` as the placeholder: change to `cloud-me_buro`), and point the pack baking (`bake-buro-pack.py`) and `BuroPacks.REPO_OF` at it. Until the repo exists the Buro viewer says "cloud-me-pvt-buro is not on this phone" and the three Buro sections are marked "no folder yet".

Step 4, clean up after one week of green: remove the old names from the tolerance lists (Gitea exclude keeps both permanently), delete `pre-rename-2172` tags only if the owner wants, regenerate the registry docs. Do not create a repo with an old name.

## 6. Rollback

- Per repo, before step 2d: `gh api -X PATCH repos/diegonmarcos/<new> -f name=<old>` restores the name in seconds; the references were tolerant of both, so nothing else changes.
- After step 2d: rename back, flip the variables back, revert the one-line `repo` flip in `ui.cloud_me_repos` and re-ship Cloud Me (the viewers accept both names so a phone with the old clone keeps working meanwhile).
- If a deploy key or secret seems lost: they are bound to the repo id; if a consumer fails, re-run the 2c consumer and compare the key fingerprint with `VAULT_DEPLOY_KEY` in the secrets store (never print it).
- The `pre-rename-2172` tags and the repo ids recorded in 2a are the proof of what the repo was.
- A repo CREATED in step 3 is rolled back by archiving it (never delete).

## 7. Risks and open questions for the owner

1. tasks: stays (recommended), or later `cloud-me_tasks`.
2. buro: which sources move (proposal above); the Buro sections read nothing until the repo exists.
3. lnktree: where the public site is published; a Pages path changes with the repo name.
4. The vault is excluded from the Gitea mirror by NAME: update the policy before the rename or the renamed repo can be mirrored.
5. Session-side blind spot: deploy keys, Actions secrets and webhooks could not be listed from this session (proxy blocks those API paths); the key and secret inventory must be read once by the owner from the repo settings pages before step 2.
