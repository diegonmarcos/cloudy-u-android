---
name: c3-fleet
description: Pack for fleet and VM work (cloudy-t-infra) - the home-manager ship consent gate, vm-pilot, addressing. Load when changing VMs, b_infra, the mesh or fleet declarations.
---
# c3-fleet

- Home-manager ships are consent-gated: a manual dispatch needs confirm_fleet_deploy=true, and a push ships only with the required deploy-authorization marker (ship-home-manager.yml gate). Why: a ship restarts services on every affected VM. Guard: the workflow's consent gate.
- vm-pilot (cloudy-t-infra b_infra/_shared/vm-pilot) holds the VM agent (vm-pilotd) and the shared VM modules, wireguard included; a standby VM is left out of the hub peers. Why: declared state decides membership. Guard: vm-pilotd-test and the dist byte-equal test.
- Addressing: mesh first, public bearer fallback; see the c3-infra rules/addressing.md. Why: the mesh needs no token. Guard: fleet-addressing guard in cloudy-u-containers CI.
- Never run `nix eval` or manual docker compose on small VMs; ship through CI. Why: memory spikes kill them. Guard: principles hook warnings.
- Free tier only; no machine or instance type change without explicit approval. Why: cost. Guard: none.
