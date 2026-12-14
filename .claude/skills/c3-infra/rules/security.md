# Security
- Never print secrets: no `sops -d` to output, no credentials as CLI args, no tokens in URLs. Why: transcripts and logs persist. Guard: hook no-secrets-commit (commits), gitleaks in CI.
- Never hardcode secrets; secrets files are always encrypted (sops). Why: several repos are public. Guard: gitleaks, hook no-secrets-commit.
- Public requests are geo-fenced to Europe and the USA at Cloudflare/Caddy; auth surfaces included (ticket #1102). Why: cuts hostile traffic. Guard: edge config tests.
- Fleet MCPs reach the fleet mesh-first, else public with a bearer (FLEET_BEARER / AUTHELIA_BEARER_TOKEN from the environment's own secrets), never OAuth. Why: owner decision 31. Guard: .claude/mcp-connect.mjs.
- The GitHub MCP is denied; use gh or cloudy-c3-mcp. Why: token cost and a second credential path. Guard: settings.json deniedMcpServers.
- Rotate any credential that touched a third-party host (for example the vault master password after the .app leak). Why: exposure is permanent. Guard: none.

## GCP admin access (owner rule, 2026-12-14)
- The working GCP admin path is the fleet gcloud proxy: MCP `infra_obs` method `vps_gcloud` with `{"command": "<raw gcloud args>"}` (presets: iam, projects, billing, firewall, tf-plan, tf-apply, ...). It runs on the fleet with a live credential and can change project IAM. Why: it restored diego-cli's lost roles in one call (2026-12-14) after sessions wrongly called it owner-only.
- Do NOT conclude a GCP task needs the owner until `vps_gcloud` has been tried. The container's own gcloud has no login (`CLOUDSDK_AUTH_ACCESS_TOKEN=proxy-injected`), and the vault's stored user credential (`b2-gcloud/api-key_opaque/credentials.db`) is expired; neither is the admin path.
- Never print tokens; read-only checks first; IAM changes go back into `terraform.json` (declarative) after any emergency fix.
