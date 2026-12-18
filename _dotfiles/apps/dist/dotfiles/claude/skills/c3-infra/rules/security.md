# Security
- Never print secrets: no `sops -d` to output, no credentials as CLI args, no tokens in URLs. Why: transcripts and logs persist. Guard: hook no-secrets-commit (commits), gitleaks in CI.
- Never hardcode secrets; secrets files are always encrypted (sops). Why: several repos are public. Guard: gitleaks, hook no-secrets-commit.
- Public requests are geo-fenced to Europe and the USA at Cloudflare/Caddy; auth surfaces included (ticket #1102). Why: cuts hostile traffic. Guard: edge config tests.
- Fleet MCPs reach the fleet mesh-first, else public with a bearer (FLEET_BEARER / AUTHELIA_BEARER_TOKEN from the environment's own secrets), never OAuth. Why: owner decision 31. Guard: .claude/mcp-connect.mjs.
- The GitHub MCP is denied; use gh or the router's `github.*` tools. Why: token cost and a second credential path. Guard: settings.json deniedMcpServers.
- Rotate any credential that touched a third-party host (for example the vault master password after the .app leak). Why: exposure is permanent. Guard: none.

## GCP admin access (owner rule, 2026-12-14)
- The working GCP admin path is the fleet gcloud proxy, catalogued in the router as `gcp.run_cli` (ADMIN, param `command` = a preset such as iam, projects, billing, firewall, tf-plan, tf-apply, or raw gcloud args; legacy name `infra_obs` method `vps_gcloud`, moved out of obs in #2110) with the wrappers `gcp.iam.grant_role`, `gcp.iam.revoke_role`, `gcp.iam.get_policy`, `gcp.iam.list_service_accounts`. It runs on the fleet with a live credential and can change project IAM. Why: it restored diego-cli's lost roles in one call (2026-12-14) after sessions wrongly called it owner-only. Guard: test-mcp-catalogue.mjs (gcp.* is not in a read-only group).
- Do NOT conclude a GCP task needs the owner until `gcp.run_cli` (`vps_gcloud`) has been tried. The container's own gcloud has no login (`CLOUDSDK_AUTH_ACCESS_TOKEN=proxy-injected`), and the vault's stored user credential (`b2-gcloud/api-key_opaque/credentials.db`) is expired; neither is the admin path. Why: sessions stopped at the expired paths. Guard: none.
- Never print tokens; read-only checks first; IAM changes go back into `terraform.json` (declarative) after any emergency fix. Why: declarative rule. Guard: none.

- Container images built from a PUBLIC repo are PUBLIC on ghcr.io (owner rule 2026-12-18). No pull credential is used for them; the publish step links each package to its source repo so it is born public, and a CI guard fails when such an image cannot be pulled anonymously. Only images from private repos may be private. Why: a missing pull token left oci-apps deploying stale images. Guard: anonymous-pull CI guard (cloudy-u-containers / cloudy-t-infra).
