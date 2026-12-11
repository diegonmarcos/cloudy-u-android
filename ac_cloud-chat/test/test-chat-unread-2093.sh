#!/usr/bin/env bash
# #2093 Cloud Chat's unread report for the fleet door (`unread/report`) and the row tap that opens the exact channel.
#
#   U  ChatUnreadRows.java (plain Java, compiled with javac here): a muted channel counts its mentions only, an unread one its unread messages (at least 1),
#      a read one nothing; rows with no unread are left out; most unread first; the DMs and group messages sit in their own group
#   T  a row's target is `<kind>/<host>/<team>/<name>` with every part encoded, a DM carries the other user's name, a group name is the team's display name
#   L  deepLink: a channel -> mattermost://<host>/<team>/channels/<name>, a DM -> .../messages/@<user>, a team or an empty part opens nothing
#   S  every table and column the SQL in ChatUnreadReport.kt reads is declared in app/database/schema (a renamed column turns this red)
#   W  the producer is set in MainApplication, the receiver rewrites the intent in MainActivity (onCreate and onNewIntent), build.json::prepare runs this guard
#   MUT each property broken on a copy turns this tester red; a mutation that leaves it green fails it ("hollow").
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
command -v javac >/dev/null 2>&1 || { echo "FAIL   javac is not installed: nothing was checked"; exit 1; }
command -v python3 >/dev/null 2>&1 || { echo "FAIL   python3 is not installed: nothing was checked"; exit 1; }
SRC="$APP/android/app/src/main/java/com/mattermost/rnbeta/ChatUnreadRows.java"
[ -f "$SRC" ] || { echo "FAIL   $SRC is missing"; exit 1; }
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

cat >"$WORK/Harness.java" <<'JAVA'
import com.mattermost.rnbeta.ChatUnreadRows;
import com.mattermost.rnbeta.ChatUnreadRows.*;
import java.util.*;

public class Harness {
    static int fails = 0;
    static void check(String what, boolean ok) { if (!ok) { System.out.println("FAIL   " + what); fails++; } }
    static Channel ch(String id, String team, String type, String name, String disp, String dm, String props, int msgs, int ments, boolean unread) {
        return new Channel(id, team, type, name, disp, dm, props, msgs, ments, unread, 1000L);
    }
    public static void main(String[] a) {
        String muted = "{\"mark_unread\": \"mention\"}", all = "{\"mark_unread\":\"all\"}";
        check("U muted counts mentions only", ChatUnreadRows.unreadOf(ch("1", "t", "O", "n", "N", "", muted, 50, 2, true)) == 2);
        check("U unread counts the messages", ChatUnreadRows.unreadOf(ch("1", "t", "O", "n", "N", "", all, 50, 2, true)) == 50);
        check("U unread with a zero counter is at least 1", ChatUnreadRows.unreadOf(ch("1", "t", "O", "n", "N", "", all, 0, 0, true)) == 1);
        check("U read with a mention counts the mention", ChatUnreadRows.unreadOf(ch("1", "t", "O", "n", "N", "", all, 0, 3, false)) == 3);
        check("U read counts nothing", ChatUnreadRows.unreadOf(ch("1", "t", "O", "n", "N", "", all, 0, 0, false)) == 0);

        List<Channel> chans = Arrays.asList(
            ch("c1", "t1", "O", "town-square", "Town Square", "", all, 1342, 0, true),
            ch("c2", "t1", "P", "ops room", "Ops", "", all, 4, 1, true),
            ch("c3", "t1", "O", "quiet", "Quiet", "", all, 0, 0, false),
            ch("c4", "t1", "O", "noisy", "Noisy", "", muted, 900, 0, true),
            ch("c5", "", "D", "uid1__uid2", "", "ana", all, 2, 2, true),
            ch("c6", "", "G", "gmhash", "Ana, Bo", "", all, 7, 0, true));
        Server s = new Server("chat.example.com", "Example", Arrays.asList(new Team("t1", "eng", "Engineering"), new Team("t2", "ops", "")), chans);
        List<Group> g = ChatUnreadRows.build(Arrays.asList(s));
        check("U three groups: two teams and the direct messages, got " + g.size(), g.size() == 3);
        Group eng = g.get(0);
        check("U team group named by the display name, got " + eng.name, eng.name.equals("Engineering"));
        check("U only rows with unread (quiet and the muted one with no mention are out), got " + eng.rows.size(), eng.rows.size() == 2);
        check("U exact count past 200 is kept and sorted first", eng.rows.get(0).unread == 1342 && eng.rows.get(0).name.equals("Town Square"));
        check("U second row is Ops with 4", eng.rows.get(1).unread == 4 && eng.rows.get(1).name.equals("Ops"));
        check("T channel target is encoded kind/host/team/name, got " + eng.rows.get(1).target, eng.rows.get(1).target.equals("channel/chat.example.com/eng/ops%20room"));
        check("T team group target, got " + eng.target, eng.target.equals("team/chat.example.com/eng"));
        check("U a team with no display name uses its name and has no rows", g.get(1).name.equals("ops") && g.get(1).rows.isEmpty());
        Group dm = g.get(2);
        check("U direct messages group, got " + dm.name, dm.name.equals("Direct messages") && dm.rows.size() == 2);
        check("U most unread first in the DMs (group message 7, DM 2)", dm.rows.get(0).unread == 7 && dm.rows.get(1).unread == 2);
        check("T a DM without a display name is named @user, got " + dm.rows.get(1).name, dm.rows.get(1).name.equals("@ana"));
        check("T a DM target carries the other user's name and the first team, got " + dm.rows.get(1).target, dm.rows.get(1).target.equals("dm/chat.example.com/eng/ana"));
        check("T a group message target, got " + dm.rows.get(0).target, dm.rows.get(0).target.equals("group/chat.example.com/eng/gmhash"));
        Server s2 = new Server("b.example.org", "Other", Arrays.asList(new Team("x", "x", "X")), new ArrayList<Channel>());
        List<Group> two = ChatUnreadRows.build(Arrays.asList(s, s2));
        check("U with two servers every group is prefixed by its server, got " + two.get(0).name, two.get(0).name.equals("Example · Engineering"));
        check("U a server with no teams still gives the direct messages group", ChatUnreadRows.build(Arrays.asList(new Server("h", "H", new ArrayList<Team>(), new ArrayList<Channel>()))).size() == 1);

        check("L channel link", "mattermost://chat.example.com/eng/channels/ops%20room".equals(ChatUnreadRows.deepLink("channel", "chat.example.com", "eng", "ops room")));
        check("L dm link", "mattermost://chat.example.com/eng/messages/@ana".equals(ChatUnreadRows.deepLink("dm", "chat.example.com", "eng", "ana")));
        check("L group link", "mattermost://chat.example.com/eng/channels/gmhash".equals(ChatUnreadRows.deepLink("group", "chat.example.com", "eng", "gmhash")));
        check("L a slash in a name is encoded", "mattermost://h/eng/channels/a%2Fb".equals(ChatUnreadRows.deepLink("channel", "h", "eng", "a/b")));
        check("L a team opens nothing exact", ChatUnreadRows.deepLink("team", "chat.example.com", "eng", "") == null);
        check("L an empty team opens nothing", ChatUnreadRows.deepLink("dm", "chat.example.com", "", "ana") == null);
        System.exit(fails == 0 ? 0 : 1);
    }
}
JAVA

run() {  # run <label> <source file> -> 0 when every check holds
    local out="$WORK/out-$1"
    rm -rf "$out"; mkdir -p "$out"
    javac -encoding UTF-8 -nowarn -d "$out" "$2" "$WORK/Harness.java" >"$WORK/javac.log" 2>&1 || { cat "$WORK/javac.log"; return 2; }
    java -cp "$out" Harness
}

fails=0
if run real "$SRC"; then echo "ok     ChatUnreadRows: counts, rows, targets and deep links"; else echo "FAIL   ChatUnreadRows"; fails=$((fails + 1)); fi

mutant() {  # mutant <label> <find> <replace>
    python3 - "$SRC" "$WORK/mut/ChatUnreadRows.java" "$2" "$3" <<'PY' || { echo "FAIL   MUT $1: the code it breaks is gone (stale mutation)"; fails=$((fails + 1)); return; }
import os, sys
src, dst, find, repl = sys.argv[1:5]
s = open(src, encoding="utf-8").read()
if find not in s:
    sys.exit(1)
os.makedirs(os.path.dirname(dst), exist_ok=True)
open(dst, "w", encoding="utf-8").write(s.replace(find, repl, 1))
PY
    if run "m" "$WORK/mut/ChatUnreadRows.java" >/dev/null 2>&1; then echo "FAIL   MUT $1 left the tester green (hollow)"; fails=$((fails + 1)); else echo "ok     MUT $1"; fi
}
mutant "muted channels count their messages" 'if (muted(c.notifyProps)) return Math.max(0, c.mentionsCount);' ''
mutant "unread count capped at 200" 'return Math.max(1, Math.max(c.messageCount, c.mentionsCount));' 'return Math.min(200, Math.max(1, Math.max(c.messageCount, c.mentionsCount)));'
mutant "read channels with a mention dropped" 'return Math.max(0, c.mentionsCount);
    }

    public static String enc' 'return 0;
    }

    public static String enc'
mutant "rows with nothing unread listed" 'if (n > 0) rows.add(' 'rows.add('
mutant "least unread first" 'Integer.compare(b.unread, a.unread)' 'Integer.compare(a.unread, b.unread)'
mutant "a slash in a name left raw" 'replace("+", "%20")' 'replace("%2F", "/").replace("+", "%20")'
mutant "DM named by its id" 'return c.dmUser != null && !c.dmUser.isEmpty() ? "@" + c.dmUser : "Direct message";' 'return c.name;'
mutant "DM link without the at sign" '/messages/@"' '/messages/"'
mutant "DM target without the other user" '(c.dmUser == null || c.dmUser.isEmpty() ? c.name : c.dmUser)' 'c.name'
mutant "server prefix dropped" 'boolean many = servers.size() > 1;' 'boolean many = false;'

# S: the SQL only names columns the app's schema declares
python3 - "$APP" <<'PY' || fails=$((fails + 1))
import os, re, sys
app = sys.argv[1]
kt = open(os.path.join(app, "android/app/src/main/java/com/mattermost/rnbeta/ChatUnreadReport.kt"), encoding="utf-8").read()
sql = " ".join(re.findall(r'const val (?:TEAMS|CHANNELS|SERVERS) = ((?:"[^"]*"\s*\+?\s*)+)', kt))
sql = " ".join(re.findall(r'"([^"]*)"', sql))
schema = {
    "Team": "server/table_schemas/team.ts", "MyTeam": "server/table_schemas/my_team.ts", "Channel": "server/table_schemas/channel.ts", "MyChannel": "server/table_schemas/my_channel.ts",
    "MyChannelSettings": "server/table_schemas/my_channel_settings.ts", "ChannelMembership": "server/table_schemas/channel_membership.ts", "User": "server/table_schemas/user.ts",
    "Servers": "app/table_schemas/servers.ts",
}
cols = {}
for t, f in schema.items():
    body = open(os.path.join(app, "app/database/schema", f), encoding="utf-8").read()
    cols[t] = set(re.findall(r"name: '([a-z_]+)'", body)) - {t.lower()} | {"id"}
alias = {"t": "Team", "m": "MyTeam", "c": "Channel", "mc": "MyChannel", "s": "MyChannelSettings", "cm": "ChannelMembership", "u": "User"}
bad = []
if not sql: bad.append("no SQL found in ChatUnreadReport.kt")
tables_used = set(re.findall(r"(?:FROM|JOIN)\s+([A-Za-z]+)", sql))
for t in tables_used:
    if t not in cols: bad.append("table %s is not declared in app/database/schema" % t)
servers_sql = [q for q in re.findall(r'"([^"]*)"', kt) if q.startswith("SELECT url")]
for al, col in set(re.findall(r"\b([a-z]{1,2})\.([a-z_]+)\b", sql)):
    t = alias.get(al)
    if t and col not in cols[t]: bad.append("column %s.%s (%s) is not declared in the schema" % (al, col, t))
for col in re.findall(r"SELECT ([a-z_, ]+) FROM Servers", sql):
    for c in [x.strip() for x in col.split(",")]:
        if c not in cols["Servers"]: bad.append("Servers.%s is not declared" % c)
for col in re.findall(r"(?:WHERE|AND)\s+(?:last_active_at|identifier)", sql): pass
if bad:
    for b in bad: print("FAIL   S " + b)
    sys.exit(1)
print("ok     S the SQL reads %d tables and only declared columns" % len(tables_used))
PY

# S mutation: a column the schema does not declare must turn S red
python3 - "$APP" "$WORK" <<'PY' || fails=$((fails + 1))
import os, re, subprocess, sys, shutil
app, work = sys.argv[1:3]
p = os.path.join(app, "android/app/src/main/java/com/mattermost/rnbeta/ChatUnreadReport.kt")
orig = open(p, encoding="utf-8").read()
mut = orig.replace("mc.mentions_count", "mc.mentions_total", 1)
if mut == orig:
    print("FAIL   MUT S: the column it breaks is gone"); sys.exit(1)
# run the S block on a scratch app tree holding the mutated Kotlin file
scratch = os.path.join(work, "scratch"); os.makedirs(os.path.join(scratch, "android/app/src/main/java/com/mattermost/rnbeta"), exist_ok=True)
shutil.copytree(os.path.join(app, "app/database/schema"), os.path.join(scratch, "app/database/schema"), dirs_exist_ok=True)
open(os.path.join(scratch, "android/app/src/main/java/com/mattermost/rnbeta/ChatUnreadReport.kt"), "w", encoding="utf-8").write(mut)
sh = open(os.path.join(app, "test/test-chat-unread-2093.sh"), encoding="utf-8").read()
block = sh[sh.index("python3 - \"$APP\" <<'PY' || fails=$((fails + 1))\n") + len("python3 - \"$APP\" <<'PY' || fails=$((fails + 1))\n"):]
block = block[:block.index("\nPY\n")]
r = subprocess.run([sys.executable, "-", scratch], input=block, capture_output=True, text=True)
if r.returncode == 0: print("FAIL   MUT S: an undeclared column left the schema check green (hollow)"); sys.exit(1)
print("ok     MUT S an undeclared column turns the schema check red")
PY

# W: the wiring
python3 - "$APP" <<'PY' || fails=$((fails + 1))
import json, os, sys
app = sys.argv[1]
def rd(p): return open(os.path.join(app, p), encoding="utf-8").read()
base = "android/app/src/main/java/com/mattermost/rnbeta/"
bad = []
if "UnreadReport.producer = { c -> ChatUnreadReport.read(c) }" not in rd(base + "MainApplication.kt"): bad.append("W MainApplication does not set the UnreadReport producer")
m = rd(base + "MainActivity.kt")
if "override fun onNewIntent" not in m or "fleetRowLink(intent)" not in m: bad.append("W MainActivity does not rewrite the intent in onCreate and onNewIntent")
if "ChatUnreadRows.deepLink(" not in m or "PageLink.consume(" not in m: bad.append("W MainActivity does not turn the page link into the mattermost:// link")
if m.find("fleetRowLink(intent)\n        super.onCreate") < 0: bad.append("W the intent is rewritten after super.onCreate")
if "test/test-chat-unread-2093.sh" not in json.dumps(json.load(open(os.path.join(app, "build.json")))["forks"]["chat"]["build"]["prepare"]): bad.append("W build.json::prepare does not run this guard")
if bad:
    for b in bad: print("FAIL   " + b)
    sys.exit(1)
print("ok     W producer, receiver and prepare step are wired")
PY
echo "test-chat-unread-2093: $fails failure(s)"
exit $((fails > 0))
