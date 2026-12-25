---
name: c3-containers
description: Pack for container service work (cloudy-u-containers) - per-service ship, secrets_from, SOPS. Load when changing a service's build.json, src or secrets.
---
# c3-containers

- One folder per service with build.json as its declaration and src/ as its source; dist/ is rendered and committed by CI. Why: declarative source of truth. Guard: render-dist and the generated-up-to-date checks.
- Ship is per service: change only the service in scope. Why: a ship recreates containers, and the agent containers kill their running agents on recreate (claude-api declares a drain). Guard: deploy.drain.
- Shared secrets are imported with build.json `secrets_from` (names a source service's keys), never copied into a second vault file. Why: one owner per secret. Guard: build engine.
- Secrets are SOPS-encrypted src/secrets*.yaml; never decrypt into the tree or print a value; list env names only. Why: logs and transcripts leak. Guard: hooks no-secrets-commit, no-env-dump.
