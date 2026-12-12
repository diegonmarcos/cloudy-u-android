# Cloud Me Connect and Sync (layout v5.1, ticket #2091)

Organogram: `cloud-me-connect-sync-2091.html` (same folder). This file is the written spec.

## Idea

Every repo file lives in Cloud Drive. Cloud Me signs the owner in, fetches the private-repo keys and owns Connect;
Cloud Drive clones and serves the repos. Cloud Me and Cloud Account read and write through Cloud Drive over IPC
(default) or a mount. Cloud Me gets Devices under Configs and Profile (Connect, Sync side by side) as its own bottom-nav page after Configs (bar: Lnktree, Buro, Vault, Data, Configs, Profile; owner correction); Cloud Account keeps its pages
(nothing is removed) and gains a link to Cloud Me > Profile > Connect; Cloud Drive's connection pages
(Drive, Git, Fsync, Mounts) become links to the same Connect page and stay reachable.

## Flow

1. Cloud Me > Profile > Connect > Sign-in: Cloudflare One Zero Trust SSO (primary), Cloud-Authelia
   (fallback), every provider of Cloud Account's `Providers.kt`. Fetches the private-repo keys.
2. Cloud Drive > Git: holds the keys it was handed, clones and pulls every cloud-me repo (vault, configs, data).
3. Cloud Me reads and writes the repo files through the Cloud Drive IPC door (read, write, commit, push, status).
4. Cloud Me > Profile > Sync: drift per app, then Sync now over IPC (see `2080` design: secrets go
   vault to device only; configs both ways through the existing backup path, never secret-class keys).

## Cloud Me tree (Configs bar page, section id `declarative`; Profile is the section `me-profile`)

| Page | Content |
|---|---|
| Repos, Android, Desktop, C3, Import / Export | unchanged (the Configs files) |
| Devices | Mesh, Peer Control, Backup (Databases, Bundle, Me), Setup (Services, Perms, ADB Shell) |
| Profile (own bar page) > Connect | 1 Sign-in, 2 Repo keys, 3 Repos (in Cloud Drive), 4 Drive connections (Git, Rclone, FUSE, Fsync) |
| Profile (own bar page) > Sync | 1 Drift, 2 Sync now, 3 Health, 4 Activity |

ID takes IDs, PayCards (into Wallet) and Autocomplete; Secrets takes Provider keys, Fleet keys, Tokens, Grants,
Entries and Import beside Logins, TOTP, Passkeys, SSH, API Tokens, JWT, Certificates.

## Where each of the 43 Cloud Account pages goes

The machine-readable table is `ac_cloud-me/build.json::ui.account_parity` and is proven by
`ac_cloud-me/test/test-account-parity-2091.sh` (every Cloud Account leaf page has exactly one row; the Cloud Me
target exists; a hosted page renders in Cloud Me, a linked page opens the Cloud Account page by deep link).

## Cloud Drive IPC door

Provider `<package>.repodoor` in Cloud Drive: `status`, `read`, `write`, `commit`, `push`; callers must be fleet
signed; paths are confined to a declared repo root and may not contain `..`; secrets are never returned in `status`.

## SuperApp

Cloud > Apps > Me gets the tile `Me - Connect` after `Me - Configs`, opening Cloud Me > Profile > Connect. Cloud Account's bottom nav is exactly Connect | Sync (links to Cloud Me > Profile > Connect and > Sync); its Configs (General, Perms, About) is reached from the top bar.

## Owner alerts

`POST /fleet/alert` on c3-public-api (closed code set, dedupe, rate limit) and the phone client (outbox, backoff).
Server deploy only with owner approval.

## Credential stores owned by Cloud Me (phase 3, step 2)

Cloud Me hosts `libs:account` (its `build.json::ui.account` is the declaration the lib bakes, equal to Cloud Account's; no sign-in engine is bound here,
Cloud Account stays the sign-in owner). The stores (App credentials, provider tokens, fleet keys: the connections blob; and the per-app grants) move from
Cloud Account to Cloud Me in one verified pass over the fleet IPC, both ends fleet-signed:

1. Cloud Me asks Cloud Account for `vault_export` with a random salt (needs the revocable grant `vault.migrate`, seeded for Cloud Me, caller package checked).
   Account answers its connections and grants plus a manifest: one line per entry, salted fingerprints, never a value.
2. Cloud Me takes the payload (a value it already holds and that differs is kept, grants are a union) and verifies against the manifest (every line present,
   counts match, fingerprints equal). A dropped entry or a lost grant turns the take red and nothing is confirmed.
3. Cloud Me confirms with `vault_handover` (the manifest digest); Account recomputes the digest over its own copy and, only when it agrees, switches to
   read-through (`VaultOwnerRouting`): its reads and writes go to Cloud Me's `vaultstore` provider (answers Cloud Account only). Its own copy is kept as the safety
   net and answers when Cloud Me is unreachable. Grantees keep their package and grant: every app still asks Cloud Account.

Proof: `VaultMigration2091Test` (no credential lost, types survive, grants preserved, no value in a log line or report, planted defects: dropped entry, lost
grant, logged value, a store that changed meanwhile) and `test-credential-owner-2091.sh`.

## Sync engine (phase 3, step 3)

Per app and per lane the engine says IN_SYNC (same value), DRIFTED (both hold a value and they differ; the repo moved, or no sync is on record), MISSING (the repo
declares a value the app does not hold), NEWER_ON_DEVICE (the app holds a value the repo does not, or the repo still holds what the last sync pushed and the app has
moved). Lanes: secrets (repo to device only, a newer device secret is held back, never pulled) and configs (both ways, a newer device value is committed back through
Cloud Drive's door). The lane of a field is decided by the page's declared `secret_markers`. A field an app did not observe is never drift. The repo file is the
declared config source (`auth.config_source.git`) read through the door; Sync now pushes over the fleet IPC, files the fleet mesh token in Cloud Me's store and opens
Cloud C3 Webserver, which owns the token and takes it from the store when it is in front.

## Sign-in, Drive connections and Fleet Data are Cloud Me's (phase 4)

All 43 Cloud Account pages are native in Cloud Me (`test-account-parity-2091.sh` N: no row opens Cloud Account; About is the one page Cloud Account keeps).

**Sign-in owner.** Cloud Me binds the gh engine (`ac_cloud-me/build.json::engines.gh`, moved from Cloud Account; libs:account bakes it from the host's own build.json),
so `SignInOwner.isOwner` is true only there, and the sign-in pages run in Cloud Me: Profile > Connect > Sign-in > Providers (every provider of `Providers.kt`,
Cloudflare One Zero Trust SSO first, Cloud-Authelia as the fallback), Sign-in providers (old Connect > Authentication providers), Sign in (the forge ways, the
offline file, App credentials) and Settings. Cloud Account is the DOOR of the fleet wire (`SignInContract.ACCOUNT_PACKAGE`: every grant other apps hold names its
provider): its `sign_in_status` and `session` answers come from Cloud Me first (`SignInOwner.answer / session`, over Cloud Me's `vaultstore` door, which answers
Cloud Account only) and from its own copy only when Cloud Me does not answer; its sign-in pages are link rows and its OPEN intent forwards to Cloud Me
(`SignInOwner.forward`). The mail OAuth grants other apps ask over its provider still run in its process (`isOwner || isDoor`).
The guard (`1_cicd/src/data/sign-in-owner-guard.json`) names `ac_cloud-me` as owner and `ac_cloud-account` as the declared door (`owner_delegates`); the
libs:account allowance for Cloud Me is gone (it is the owner).

**No session is lost.** `SignInMigration` (Cloud Me, at start after `VaultMigration`): Cloud Account's `signin_export` (Cloud Me only, grant `vault.migrate`, a salt) carries
the identity each provider family signed in as and the live Authelia lease with ITS expiry; Cloud Me takes (a differing identity it holds is kept), verifies against a
salted manifest by reading back, and `SessionLease.adopt` never grants a fresh TTL and never adopts a dead lease. Cloud Account keeps its own copy, so an unreachable Cloud
Me loses nothing. JVM `SignInMigration2091Test` with planted defects; `test-signin-owner-2091.sh`.

**Drive connections.** Connect > Drive connections > Drive is libs:account's `DriveSetupPage` (rclone remotes, git ssh, mounts) over Cloud Me's own store; Cloud Drive's pages
keep linking to Cloud Me (`ui.connect_link`).

**Fleet Data.** Profile > Sync > Activity > Fleet Data is libs:fleet-data-ui's page over Cloud Me's OWN endpoint on the account authority (same tiers 1-2 from the same
authenticated route, with Cloud Me's vault bearer; `FleetDataHost.register` in App.kt, no background job: Sync now on the page). Cloud Account's provider keeps serving the other apps.
