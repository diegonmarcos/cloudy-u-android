// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// Cloud Chat Groups (#2082): the pure part. A group is a set of public topic channels named <group>--<topic>; every
// topic channel's purpose ends with ONE marker line `cloud-chat-group:{json}` (contract v1, written by the bridge's
// ensure_groups and by this app's Add a Group / New Topic). Nothing here touches the database or the network.

export const GROUP_MARKER = 'cloud-chat-group:';
export const PURPOSE_MAX_RUNES = 250; // Mattermost model.ChannelPurposeMaxRunes
export const TOPIC_LABEL_MAX = 30;
export const GROUP_NAME_MAX = 30;
export const ALL_TOPIC_ID = '__all__';
export const GROUP_CATEGORY_ID_MARK = 'c3group:';

export type GroupMarker = {
    v: 1;
    g: string; // group slug
    gn: string; // group display name
    t: string; // topic slug (the channel name for a catch-all group)
    l: string; // topic label
    o: number; // 1-based topic order
    i: string; // topic icon (emoji or glyph), '' = none
    pin: boolean;
    gen: boolean; // the General topic
    ca: boolean; // catch-all: an existing channel marked, never created by the group
};

export type TopicSource = {channelId: string; purpose: string};

export type GroupTopic = GroupMarker & {channelId: string};

export type Group = {
    slug: string;
    name: string;
    catchAll: boolean;
    topics: GroupTopic[]; // rail order: pinned first, then by o, then by label
};

const isStr = (x: unknown): x is string => typeof x === 'string';

/** The marker of a channel purpose, or null when there is none, it is not valid JSON, or its version is unknown. */
export function parseGroupMarker(purpose?: string | null): GroupMarker | null {
    if (!purpose) {
        return null;
    }
    const lines = purpose.split('\n');
    for (let n = lines.length - 1; n >= 0; n--) {
        const line = lines[n].trim();
        if (!line.startsWith(GROUP_MARKER)) {
            continue;
        }
        try {
            const m = JSON.parse(line.slice(GROUP_MARKER.length));
            if (m && m.v === 1 && isStr(m.g) && m.g && isStr(m.gn) && isStr(m.t) && m.t && isStr(m.l) && typeof m.o === 'number' && Number.isFinite(m.o)) {
                return {
                    v: 1, g: m.g, gn: m.gn || m.g, t: m.t, l: m.l || m.t, o: m.o, i: isStr(m.i) ? m.i : '',
                    pin: m.pin === true, gen: m.gen === true, ca: m.ca === true,
                };
            }
        } catch {
            // a broken marker is no marker
        }
        return null;
    }
    return null;
}

/** The marker line, key order is part of the contract (same as the bridge's group_marker). */
export function buildGroupMarker(m: Omit<GroupMarker, 'v'>): string {
    return GROUP_MARKER + JSON.stringify({v: 1, g: m.g, gn: m.gn, t: m.t, l: m.l, o: m.o, i: m.i, pin: m.pin, gen: m.gen, ca: m.ca});
}

export function sortTopics<T extends {pin: boolean; o: number; l: string}>(topics: T[]): T[] {
    return [...topics].sort((a, b) => {
        if (a.pin !== b.pin) {
            return a.pin ? -1 : 1;
        }
        if (a.o !== b.o) {
            return a.o - b.o;
        }
        return a.l.localeCompare(b.l);
    });
}

/** Groups of a set of channels (purposes), catch-all last, others by name. Channels without a marker are ignored. */
export function buildGroups(sources: TopicSource[]): Group[] {
    const bySlug = new Map<string, Group>();
    for (const s of sources) {
        const m = parseGroupMarker(s.purpose);
        if (!m) {
            continue;
        }
        let g = bySlug.get(m.g);
        if (!g) {
            g = {slug: m.g, name: m.gn, catchAll: m.ca, topics: []};
            bySlug.set(m.g, g);
        }
        g.catchAll = g.catchAll || m.ca;
        g.topics.push({...m, channelId: s.channelId});
    }
    const groups = [...bySlug.values()].map((g) => ({...g, topics: sortTopics(g.topics)}));
    return groups.sort((a, b) => {
        if (a.catchAll !== b.catchAll) {
            return a.catchAll ? 1 : -1;
        }
        return a.name.localeCompare(b.name);
    });
}

export function slugify(text: string): string {
    return text.toLowerCase().normalize('NFKD').replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 24);
}

/** A slug for text, never empty and never in taken (a numeric suffix, or `fallback` for text with no latin letters). */
export function uniqueSlug(text: string, taken: Iterable<string>, fallback = 'topic'): string {
    const used = new Set(taken);
    const base = slugify(text) || fallback;
    if (!used.has(base)) {
        return base;
    }
    for (let n = 2; ; n++) {
        const candidate = `${base}-${n}`;
        if (!used.has(candidate)) {
            return candidate;
        }
    }
}

export const topicChannelName = (groupSlug: string, topicSlug: string) => `${groupSlug}--${topicSlug}`;

export const nextTopicOrder = (topics: Array<{o: number}>) => topics.reduce((max, t) => Math.max(max, t.o), 0) + 1;

/** purpose text + the marker, never above Mattermost's purpose limit; null when the marker alone does not fit. */
export function purposeWithMarker(text: string, marker: string): string | null {
    const runes = (s: string) => Array.from(s).length;
    if (runes(marker) > PURPOSE_MAX_RUNES) {
        return null;
    }
    const clean = text.split('\n').filter((l) => !l.startsWith(GROUP_MARKER)).join('\n').trim();
    const full = clean ? `${clean}\n${marker}` : marker;
    return runes(full) <= PURPOSE_MAX_RUNES ? full : marker;
}

export type FormCheck = {ok: true} | {ok: false; reason: 'empty' | 'too_long' | 'taken' | 'marker_too_long'};

export function checkGroupName(name: string, takenNames: string[]): FormCheck {
    const n = name.trim();
    if (!n) {
        return {ok: false, reason: 'empty'};
    }
    if (Array.from(n).length > GROUP_NAME_MAX) {
        return {ok: false, reason: 'too_long'};
    }
    if (takenNames.some((t) => t.trim().toLowerCase() === n.toLowerCase())) {
        return {ok: false, reason: 'taken'};
    }
    return {ok: true};
}

export function checkTopicLabel(label: string, takenLabels: string[]): FormCheck {
    const n = label.trim();
    if (!n) {
        return {ok: false, reason: 'empty'};
    }
    if (Array.from(n).length > TOPIC_LABEL_MAX) {
        return {ok: false, reason: 'too_long'};
    }
    if (takenLabels.some((t) => t.trim().toLowerCase() === n.toLowerCase())) {
        return {ok: false, reason: 'taken'};
    }
    return {ok: true};
}

/** What Add a Group creates: the group's General topic (pinned, first), in Telegram's shape. */
export function newGroupTopic(name: string, takenSlugs: string[]) {
    const gname = name.trim();
    const slug = uniqueSlug(gname, takenSlugs, 'group');
    const marker = buildGroupMarker({g: slug, gn: gname, t: 'general', l: 'General', o: 1, i: '#', pin: true, gen: true, ca: false});
    return {slug, channelName: topicChannelName(slug, 'general'), displayName: 'General', marker};
}

/** What New Topic creates inside an existing group. */
export function newTopicOfGroup(group: {slug: string; name: string; topics: Array<{t: string; o: number}>}, label: string, icon: string) {
    const l = label.trim();
    const t = uniqueSlug(l, group.topics.map((x) => x.t), 'topic');
    const marker = buildGroupMarker({g: group.slug, gn: group.name, t, l, o: nextTopicOrder(group.topics), i: icon.trim(), pin: false, gen: false, ca: false});
    return {topicSlug: t, channelName: topicChannelName(group.slug, t), displayName: l, marker};
}

// ── the rail ──────────────────────────────────────────────────────────────────────────────────────────────────

export type RailItem = {
    id: string; // channel id, or ALL_TOPIC_ID
    label: string;
    icon: string;
    pinned: boolean;
    unread: boolean;
    mentions: number;
};

export type ChannelState = {unread: boolean; mentions: number; archived: boolean};

/** The rail of a group: All first, then the topics in order; unread/mention state from my channels; archived topics are left out. */
export function railItems(group: Group, state: Record<string, ChannelState | undefined>, allLabel = 'All'): RailItem[] {
    const topics = group.topics.filter((t) => !state[t.channelId]?.archived);
    const total = topics.reduce((sum, t) => sum + (state[t.channelId]?.mentions || 0), 0);
    return [
        {id: ALL_TOPIC_ID, label: allLabel, icon: '', pinned: false, unread: topics.some((t) => state[t.channelId]?.unread), mentions: total},
        ...topics.map((t) => ({
            id: t.channelId, label: t.l, icon: t.i, pinned: t.pin,
            unread: Boolean(state[t.channelId]?.unread), mentions: state[t.channelId]?.mentions || 0,
        })),
    ];
}

// ── the sidebar: one local category per group ──────────────────────────────────────────────────────────────

export type GroupCategory = {
    id: string; team_id: string; display_name: string; sort_order: number; sorting: 'manual';
    type: 'custom'; muted: false; collapsed: boolean; channel_ids: string[];
};

export const groupCategoryId = (managedPrefix: string, teamId: string, slug: string) => `${managedPrefix}${teamId}:${GROUP_CATEGORY_ID_MARK}${slug}`;

/** The sidebar categories wanted for the groups (the channels of every topic, in rail order). */
export function desiredGroupCategories(groups: Group[], teamId: string, managedPrefix: string, collapsed: Record<string, boolean | undefined>, sortOrderOf: (index: number) => number): GroupCategory[] {
    return groups.map((g, index) => {
        const id = groupCategoryId(managedPrefix, teamId, g.slug);
        return {
            id, team_id: teamId, display_name: g.name, sort_order: sortOrderOf(index), sorting: 'manual', type: 'custom',
            muted: false, collapsed: collapsed[id] ?? false, channel_ids: g.topics.map((t) => t.channelId),
        };
    });
}

type ExistingCategory = {id: string; display_name: string; sort_order: number; channel_ids: string[]};

/** What to write and what to drop so the local group categories equal the wanted ones (nothing when already equal). */
export function diffGroupCategories(wanted: GroupCategory[], existing: ExistingCategory[], teamId: string, managedPrefix: string) {
    const mine = `${managedPrefix}${teamId}:${GROUP_CATEGORY_ID_MARK}`;
    const have = new Map(existing.filter((c) => c.id.startsWith(mine)).map((c) => [c.id, c]));
    const upsert = wanted.filter((w) => {
        const e = have.get(w.id);
        return !e || e.display_name !== w.display_name || e.sort_order !== w.sort_order || e.channel_ids.join(',') !== w.channel_ids.join(',');
    });
    const keep = new Set(wanted.map((w) => w.id));
    const remove = [...have.keys()].filter((id) => !keep.has(id));
    return {upsert, remove};
}
