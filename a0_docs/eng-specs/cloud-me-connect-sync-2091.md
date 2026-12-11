# Cloud Me Connect and Sync (layout v5.1, ticket #2091)

Organogram: `cloud-me-connect-sync-2091.html` (same folder). This file is the written spec.

## Idea

Every repo file lives in Cloud Drive. Cloud Me signs the owner in, fetches the private-repo keys and owns Connect;
Cloud Drive clones and serves the repos. Cloud Me and Cloud Account read and write through Cloud Drive over IPC
(default) or a mount. Cloud Me gets Devices and Profile (Connect, Sync) under Configs; Cloud Account keeps its pages
(nothing is removed) and gains a link to Cloud Me > Configs > Profile > Connect; Cloud Drive's connection pages
(Drive, Git, Fsync, Mounts) become links to the same Connect page and stay reachable.

## Flow

1. Cloud Me > Configs > Profile > Connect > Sign-in: Cloudflare One Zero Trust SSO (primary), Cloud-Authelia
   (fallback), every provider of Cloud Account's `Providers.kt`. Fetches the private-repo keys.
2. Cloud Drive > Git: holds the keys it was handed, clones and pulls every cloud-me repo (vault, configs, data).
3. Cloud Me reads and writes the repo files through the Cloud Drive IPC door (read, write, commit, push, status).
4. Cloud Me > Configs > Profile > Sync: drift per app, then Sync now over IPC (see `2080` design: secrets go
   vault to device only; configs both ways through the existing backup path, never secret-class keys).

## Cloud Me tree (Configs bar page, section id `declarative`)

| Page | Content |
|---|---|
| Repos, Android, Desktop, C3, Import / Export | unchanged (the Configs files) |
| Devices | Mesh, Peer Control, Backup (Databases, Bundle, Me), Setup (Services, Perms, ADB Shell) |
| Profile > Connect | 1 Sign-in, 2 Repo keys, 3 Repos (in Cloud Drive), 4 Drive connections (Git, Rclone, FUSE, Fsync) |
| Profile > Sync | 1 Drift, 2 Sync now, 3 Health, 4 Activity |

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

Cloud > Apps > Me gets the tile `Me - Connect` after `Me - Configs`, opening Cloud Me > Configs > Profile > Connect.

## Owner alerts

`POST /fleet/alert` on c3-public-api (closed code set, dedupe, rate limit) and the phone client (outbox, backoff).
Server deploy only with owner approval.
