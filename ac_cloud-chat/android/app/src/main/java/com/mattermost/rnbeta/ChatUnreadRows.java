package com.mattermost.rnbeta;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * #2093 Cloud Chat's unread report, the pure half (plain Java so the shell tester test/test-chat-unread-2093.sh compiles and runs it with javac, like
 * CacheDetailScan): the teams, channels and counters the app's own database (WatermelonDB, read by ChatUnreadReport.kt) holds become groups and rows
 * for the fleet door `unread/report`: a group per server team (the DMs and group messages in one more), a row per channel / DM / group message with its
 * exact unread. A row's [Row.target] is the fleet row-tap grammar `<kind>/<server host>/<team>/<channel name | username>` (libs:devtools PageLink),
 * and [deepLink] turns the same words into the mattermost:// link the React Native app already opens (MainActivity.kt hands it to Linking).
 */
public final class ChatUnreadRows {
    private ChatUnreadRows() {}

    public static final class Team {
        public final String id, name, displayName;
        public Team(String id, String name, String displayName) { this.id = id; this.name = name; this.displayName = displayName; }
    }

    /** One MyChannel joined to its Channel: [type] O public, P private, D direct, G group message; [dmUser] the other user's username (D only). */
    public static final class Channel {
        public final String id, teamId, type, name, displayName, dmUser, notifyProps;
        public final int messageCount, mentionsCount;
        public final boolean isUnread;
        public final long lastPostAt;
        public Channel(String id, String teamId, String type, String name, String displayName, String dmUser, String notifyProps, int messageCount, int mentionsCount, boolean isUnread, long lastPostAt) {
            this.id = id; this.teamId = teamId; this.type = type; this.name = name; this.displayName = displayName; this.dmUser = dmUser; this.notifyProps = notifyProps;
            this.messageCount = messageCount; this.mentionsCount = mentionsCount; this.isUnread = isUnread; this.lastPostAt = lastPostAt;
        }
    }

    public static final class Server {
        public final String host, title;
        public final List<Team> teams;
        public final List<Channel> channels;
        public Server(String host, String title, List<Team> teams, List<Channel> channels) { this.host = host; this.title = title; this.teams = teams; this.channels = channels; }
    }

    public static final class Row {
        public final String name, kind, target;
        public final int unread;
        public final long newest;
        Row(String name, int unread, long newest, String kind, String target) { this.name = name; this.unread = unread; this.newest = newest; this.kind = kind; this.target = target; }
    }

    public static final class Group {
        public final String name, kind, target;
        public final List<Row> rows;
        Group(String name, String kind, String target, List<Row> rows) { this.name = name; this.kind = kind; this.target = target; this.rows = rows; }
    }

    private static final Pattern MUTED = Pattern.compile("\"mark_unread\"\\s*:\\s*\"mention\"");

    /** A channel set to "mentions only" counts only its mentions. */
    public static boolean muted(String notifyProps) { return notifyProps != null && MUTED.matcher(notifyProps).find(); }

    /** The unread the app shows for the channel: a muted channel its mentions, an unread one the messages not yet read (at least 1), else the mentions. */
    public static int unreadOf(Channel c) {
        if (muted(c.notifyProps)) return Math.max(0, c.mentionsCount);
        if (c.isUnread) return Math.max(1, Math.max(c.messageCount, c.mentionsCount));
        return Math.max(0, c.mentionsCount);
    }

    public static String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20"); } catch (UnsupportedEncodingException e) { return s; }
    }

    /** `<kind>/<host>/<team>/<name>`: the row's fleet link target (every part percent-encoded). */
    public static String target(String kind, String host, String team, String name) { return kind + "/" + enc(host) + "/" + enc(team) + "/" + enc(name); }

    /** The mattermost:// link the React Native app opens for a row-tap link, or null for a kind it cannot open exactly (team, nothing). Parts are already decoded. */
    public static String deepLink(String kind, String host, String team, String name) {
        if (host == null || host.isEmpty() || team == null || team.isEmpty() || name == null || name.isEmpty()) return null;
        if ("channel".equals(kind) || "group".equals(kind)) return "mattermost://" + host + "/" + enc(team) + "/channels/" + enc(name);
        if ("dm".equals(kind)) return "mattermost://" + host + "/" + enc(team) + "/messages/@" + enc(name);
        return null;
    }

    static String kindOf(Channel c) { return "D".equals(c.type) ? "dm" : "G".equals(c.type) ? "group" : "channel"; }

    static String rowName(Channel c) {
        if (c.displayName != null && !c.displayName.trim().isEmpty()) return c.displayName.trim();
        if ("D".equals(c.type)) return c.dmUser != null && !c.dmUser.isEmpty() ? "@" + c.dmUser : "Direct message";
        if ("G".equals(c.type)) return "Group message";
        return c.name == null ? "" : c.name;
    }

    /** Groups for every server: its teams (a team with nothing unread is a group with no rows) and one "Direct messages" group. Only rows with unread. */
    public static List<Group> build(List<Server> servers) {
        List<Group> out = new ArrayList<>();
        boolean many = servers.size() > 1;
        for (Server s : servers) {
            String first = s.teams.isEmpty() ? "" : s.teams.get(0).name;
            for (Team t : s.teams) {
                List<Row> rows = new ArrayList<>();
                for (Channel c : s.channels) {
                    if (!t.id.equals(c.teamId) || "D".equals(c.type) || "G".equals(c.type)) continue;
                    int n = unreadOf(c);
                    if (n > 0) rows.add(new Row(rowName(c), n, c.lastPostAt, kindOf(c), target("channel", s.host, t.name, c.name)));
                }
                out.add(new Group((many ? s.title + " · " : "") + (t.displayName == null || t.displayName.isEmpty() ? t.name : t.displayName), "team", "team/" + enc(s.host) + "/" + enc(t.name), sorted(rows)));
            }
            List<Row> dms = new ArrayList<>();
            for (Channel c : s.channels) {
                if (!"D".equals(c.type) && !"G".equals(c.type)) continue;
                int n = unreadOf(c);
                if (n <= 0) continue;
                String name = "D".equals(c.type) ? (c.dmUser == null || c.dmUser.isEmpty() ? c.name : c.dmUser) : c.name;
                dms.add(new Row(rowName(c), n, c.lastPostAt, kindOf(c), target(kindOf(c), s.host, first, name)));
            }
            out.add(new Group((many ? s.title + " · " : "") + "Direct messages", "dm", "team/" + enc(s.host) + "/" + enc(first), sorted(dms)));
        }
        return out;
    }

    private static List<Row> sorted(List<Row> rows) {
        Collections.sort(rows, new Comparator<Row>() {
            @Override public int compare(Row a, Row b) { return a.unread != b.unread ? Integer.compare(b.unread, a.unread) : a.name.compareToIgnoreCase(b.name); }
        });
        return rows;
    }
}
