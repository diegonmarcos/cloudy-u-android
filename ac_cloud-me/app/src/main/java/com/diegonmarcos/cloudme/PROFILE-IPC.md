# Cloud Me > Profile over the constellation IPC (#2153)

Cloud Me serves its Profile Connect and Sync data and actions on the fleet IPC door (the same door as `trackers/...`: `content://com.diegonmarcos.cloudme.fleet`,
method `fleet.ipc.v1`, signature permission `CONSTELLATION_DATA`, the fleet token; gateway `/app/cloud-me/api/profile/<op>`). The route group is `profile`; an op's
parameters are the query string. ACL is the door's: only a constellation-signed app can ask. Code: `ProfileIpc.kt` (routes), `ProfileScan.kt` (Connect data),
`SyncReports.kt` (Sync data). Test: `ProfileIpcContractTest`.

Every answer is JSON and carries `asOf` (ISO instant). State routes are cache-first (`refresh=1` forces a read). An error is `{ "error": "<code>", "reason": "<sentence>" }`
(codes: `bad_request`, `unknown_provider`, `unknown_op`, `not_offered`, `failed`). No answer ever holds a token, a credential or a field value: names, counts and field paths only.

## profile.connect.state (read-only)
`GET profile/connect.state[?refresh=1]` returns

    { "asOf": "...",
      "identities": [ { "provider": "github", "id": "login", "label": "login via GitHub", "provedBy": "GitHub", "evidence": "GitHub listed 82 repos for login" } ],
      "providers":  [ { "provider": "cloud-drive", "kind": "repo|forge|identity", "label": "Cloud Drive", "tag": "", "status": "connected|not_connected|error",
                        "reason": "the real result of its last call", "ids": ["owner@host"], "actions": ["Re-scan"] } ] }

Providers, in order: `cloud-drive`, `external-drive` (removable storage AND the emulated shared storage), `cloudflare`, `cloud-authelia`, `github`, `gitea`, `google`.
A provider may hold several `ids`. Identities are derived from whatever produced the repos (the Cloud Drive scan, a forge's listing) or from a sign-in.

## profile.connect.run (`provider`, `action`)
`action` is `Scan`, `Re-scan`, `Re-check`, `Sign in` or `Add account`. Scan, Re-scan and Re-check re-read and answer `{ "asOf", "provider": <the new provider entry> }`.
A sign-in needs Cloud Me's screen: `{ "needsUi": true, "provider", "intent": { "package": "com.diegonmarcos.cloudme", "activity": ".MainActivity", "extra": "shortcut_action", "value": "page:me-profile/..." } }`;
the caller starts that activity with the extra. An action the provider does not offer now answers `not_offered`.

## profile.sync.state (read-only)
`GET profile/sync.state` returns

    { "asOf": "...",
      "apps": [ { "app": "cloud-mail", "label": "Cloud Mail",
                  "secrets": { "count": 12, "state": "in_sync|drift|missing|newer_on_device|none", "lastSync": "ISO or empty" },
                  "configs": { "count": 40, "state": "...", "lastSync": "..." } } ],
      "lastReport": null or <a report> }

## profile.sync.run (`scope`, `app`, `kind`, `mode`)
`scope=all|app` (`app` required for `app`), `kind=secrets|configs|both` (default both), `mode=sync|dryRun|push|pull` (default sync):
`sync` moves everything in scope; `dryRun` reads and writes nothing; `push` is "Push changes back" (a newer device value goes to the repo); `pull` is "Pull only" (the repo goes to the apps, nothing is written to the repo).
Answers `{ "reportId": "r2026...", "report": { "id", "mode", "scope", "at", "ok", "lines": [...], "apps": [ { "app", "label", "secrets": LANE, "configs": LANE } ] } }`
with LANE = `{ "push": [paths], "pull": [paths], "held": [paths], "inSync": n, "attention": n }` (field paths, never values).
