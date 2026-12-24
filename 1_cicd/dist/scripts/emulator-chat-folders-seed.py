# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/emulator-chat-folders-seed.py ───
#!/usr/bin/env python3
"""#2243 / #2215 seed a throwaway Mattermost for the Cloud Chat folder walk (emulator-chat-folders.py).

The fleet server is mesh-only, so CI runs its own. The channels, display names and tree are the app's own shared fixture
(app/products/c3_tree/tree_fixture.json, generated from the declaration); the sidebar categories, the cloud_chat/channel_tree and
cloud_chat/channel_feeds preferences are written by the server's real provisioner (mm-provision.py, functions reused unchanged).

  emulator-chat-folders-seed.py <mm-url> <tree_fixture.json> <dir of mm-provision.py> <password> <expect.json out>
"""
import importlib.util
import json
import sys
import time

import requests

url, fixture_path, provision_dir, password, out = sys.argv[1:6]
spec = importlib.util.spec_from_file_location("mm_provision", provision_dir + "/mm-provision.py")
mmp = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mmp)

fixture = json.load(open(fixture_path, encoding="utf-8"))
tree = fixture["tree"]

for _ in range(90):
    try:
        if requests.get(url + "/api/v4/system/ping", timeout=5).ok:
            break
    except requests.RequestException:
        pass
    time.sleep(2)


def ok(r):
    if not r.ok:
        sys.exit("%s %s: %s %s" % (r.request.method, r.url, r.status_code, r.text[:300]))
    return r.json()


def user(name):
    return ok(requests.post(url + "/api/v4/users", json={"email": name + "@emulator.invalid", "username": name, "password": password}, timeout=30))


user("owner")  # the first user of an empty server is its system admin
owner = mmp.MM(url, "owner", password)
owner.login()
owner_id = ok(owner.api("GET", "/users/me"))["id"]
team = ok(owner.api("POST", "/teams", json={"name": "main", "display_name": "Main", "type": "O"}))
r = requests.post(url + "/api/v4/users", headers={"Authorization": "Bearer " + owner.token},
                  json={"email": "feeder@emulator.invalid", "username": "feeder", "password": password}, timeout=30)
feeder_id = ok(r)["id"]
ok(owner.api("POST", "/teams/%s/members" % team["id"], json={"team_id": team["id"], "user_id": feeder_id}))
feeder = mmp.MM(url, "feeder", password)
feeder.login()

descriptions = {"c3-stores-1-src-commits": "Commits of every fleet repository", "c3-stores-2-build-gha": "Failed GitHub Actions runs"}
channels = {}
for case in fixture["cases"]:
    slug = case["slug"]
    if not case["category"] or "--" in slug or slug in channels:
        continue
    ch = ok(owner.api("POST", "/channels", json={"team_id": team["id"], "name": slug, "display_name": case["display"],
                                                 "purpose": descriptions.get(slug, ""), "type": "O"}))
    ok(owner.api("POST", "/channels/%s/members" % ch["id"], json={"user_id": feeder_id}))
    channels[slug] = {"id": ch["id"], "display": case["display"], "path": case["path"], "category": case["category"]}

prov = mmp.Provisioner(owner, {})
prov.bootstrap()
prov.refresh_channels()
want = mmp.OrderedDict((c["id"], mmp.tree_category(slug, tree)) for slug, c in channels.items())
prov.sync_categories(owner_id, want, "AGENTS", {}, tree_order=list(mmp.tree_categories(tree).values()))
prov.sync_tree_preference(owner_id, tree)
feeds = {"c3-stores-1-src-commits": ["https://feeds.emulator.invalid/commits.atom", "https://feeds.emulator.invalid/dev_commits.atom"],
         "c3-stores-2-build-gha": ["https://feeds.emulator.invalid/ci_gha.atom"]}
prov.sync_preference(owner_id, mmp.PREF_FEEDS, mmp.tree_preference_values({"v": 1, "feeds": feeds}, name=mmp.PREF_FEEDS))
# no onboarding overlay over the screenshots
ok(owner.api("PUT", "/users/%s/preferences" % owner_id, json=[{"user_id": owner_id, "category": "tutorial_step", "name": owner_id, "value": "999"}]))

for c in ok(owner.api("GET", "/users/me/teams/%s/channels" % team["id"])):
    ok(owner.api("POST", "/channels/members/me/view", json={"channel_id": c["id"]}))
unread = {"c3-obsv-engines-backups": 2, "c3-obsv-engines-mail-health-full": 4, "c3-obsv-sec-audit": 2, "c3-obsv-sec-tls": 1,
          "c3-obsv-alerts-critical": 2, "c3-stores-2-build-gha": 3, "c3-infra-host-oci-apps": 1, "c3-bot-2-questions": 1}
# the newest post of a channel decides its severity dot: the notify bridge's own marks, a warning, a recovery, plain text
texts = {"c3-obsv-engines-backups": "**ALERT**\n**dagu: backup_db FAILED**\nrestic: repo locked", "c3-obsv-sec-tls": "**sec-tls: certificate expires in 9 d**",
         "c3-stores-2-build-gha": "**ALERT**\n**cloudy-u-android Ship failed**\nrun 51519062050", "c3-obsv-engines-mail-health-full": "**mail health warning**: queue degraded",
         "c3-obsv-sec-audit": "[RESOLVED] **audit error**"}
for slug, n in unread.items():
    for i in range(n):
        mention = "@owner " if (slug == "c3-obsv-alerts-critical" and i == 0) else ""
        ok(feeder.api("POST", "/posts", json={"channel_id": channels[slug]["id"], "message": mention + texts.get(slug, "emulator seed %s %d" % (slug, i + 1))}))
ok(feeder.api("POST", "/posts", json={"channel_id": channels["c3-stores-1-src-commits"]["id"], "message": "**push ok**: 3 commits"}))
ok(owner.api("POST", "/channels/members/me/view", json={"channel_id": channels["c3-stores-1-src-commits"]["id"]}))

# expected: every folder of the tree that holds a seeded channel, with its depth, channel count and unread messages
folders = {}
for slug, c in channels.items():
    hit = mmp.tree_place(slug, tree)
    for depth, node in enumerate(hit[0]):
        f = folders.setdefault(node["id"], {"label": node["label"], "depth": depth, "count": 0, "unread": 0})
        f["count"] += 1
        f["unread"] += unread.get(slug, 0)
cats = ok(owner.api("GET", "/users/%s/teams/%s/channels/categories" % (owner_id, team["id"])))
server_categories = [c["display_name"] for c in cats["categories"] if c["type"] == "custom"]
json.dump({"folders": folders, "channels": {s: c["display"] for s, c in channels.items()}, "server_categories": server_categories},
          open(out, "w", encoding="utf-8"), indent=1)
print("seeded %d channels; server categories: %s" % (len(channels), " | ".join(server_categories)))
