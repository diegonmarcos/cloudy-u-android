// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 what each row of the dense sidebar shows (pure): channel rows, folder roll-ups, the chip filter and the header totals.

import {channelFeeds} from '../c3_tree/info';
import {treePaths, type ChatTree} from '../c3_tree/tree';

import {age, worst, type Severity} from './stats';

import type {Filter, Known, Totals} from './store';
import type {CategoryData, FlattenedItem} from '@screens/home/channel_list/categories_list/categories/helpers/flatten_categories';

export type ChannelInfo = {id: string; name: string; display: string; unread: number; isUnread: boolean; mentions: number; muted: boolean; lastPostAt: number};

export type RowData = {
    name?: string; // the short name of a tree channel
    sev?: Severity;
    count?: number; // members of a channel, channels of a folder
    unread: number;
    alert: boolean; // red pill: mentions or error unreads
    mentions: number;
    age: string;
    preview: string;
};

export type FolderData = RowData & {subfolders: string; errors24?: number; muted: number; lastAt: number; byActivity?: boolean; errorsOnly?: boolean};

// #2243 the folder sheet's Sort and Errors only: cloud_chat preferences holding the folder node ids they are on for
export const PREF_SORT = 'tree_sort_activity';
export const PREF_ERRORS = 'tree_errors_only';

export const shortName = (display: string) => display.replace(/^[^:]+: /, '').toLowerCase();

export function channelInfos(categories: CategoryData[]): Map<string, ChannelInfo> {
    const out = new Map<string, ChannelInfo>();
    for (const c of categories) {
        for (const ch of c.sortedChannels) {
            const isUnread = c.unreadIds.has(ch.id);
            out.set(ch.id, {
                id: ch.id,
                name: ch.name,
                display: ch.displayName || ch.name,
                isUnread,
                unread: isUnread ? Math.max(c.unreadCounts?.get(ch.id) || 0, 1) : 0,
                mentions: c.mentionCounts?.get(ch.id) || 0,
                muted: Boolean(c.mutedIds?.has(ch.id)),
                lastPostAt: c.lastPostAts?.get(ch.id) || 0,
            });
        }
    }
    return out;
}

export function matches(filter: Filter, c: ChannelInfo, known: Map<string, Known>, feeds: Array<{name: string; value: string}>): boolean {
    switch (filter) {
        case 'unread': return c.isUnread;
        case 'errors': return known.get(c.id)?.stats?.sev === 'error';
        case 'mentions': return c.mentions > 0;
        case 'muted': return c.muted;
        case 'feeds': return channelFeeds(feeds, c.name).length > 0;
        default: return true;
    }
}

export function totalsOf(infos: Map<string, ChannelInfo>, known: Map<string, Known>, feeds: Array<{name: string; value: string}>): Totals {
    const t: Totals = {channels: infos.size, unread: 0, errors: 0, errors1h: 0, mentions: 0, muted: 0, feeds: 0};
    infos.forEach((c) => {
        t.unread += c.isUnread ? 1 : 0;
        t.errors += matches('errors', c, known, feeds) ? 1 : 0;
        t.errors1h += known.get(c.id)?.stats?.errors1h || 0;
        t.mentions += c.mentions;
        t.muted += c.muted ? 1 : 0;
        t.feeds += matches('feeds', c, known, feeds) ? 1 : 0;
    });
    return t;
}

const channelRow = (c: ChannelInfo, known: Map<string, Known>, now: number, name?: string): RowData => {
    const k = known.get(c.id);
    const sev = k?.stats?.sev;
    const alert = c.mentions > 0 || sev === 'error';
    return {
        name,
        sev,
        count: k?.members,
        unread: c.unread,
        alert,
        mentions: c.mentions,
        age: age(c.lastPostAt || k?.stats?.lastAt, now),
        preview: (c.isUnread || sev === 'error') && k?.stats ? k.stats.lastMessage : '',
    };
};

/** Adds its row data to every channel and folder item of the list. */
export function withRowData(items: FlattenedItem[], infos: Map<string, ChannelInfo>, known: Map<string, Known>, tree: ChatTree | null, now: number): FlattenedItem[] {
    const children = new Map(treePaths(tree?.nodes).map((p) => [p[p.length - 1].id, p[p.length - 1].children || []]));
    return items.map((item) => {
        if (item.type === 'channel') {
            const c = infos.get(item.channelId);
            const inTree = item.depth !== undefined;
            return c ? {...item, row: channelRow(c, known, now, inTree ? shortName(item.channel.displayName || c.name) : undefined)} : item;
        }
        if (item.type !== 'folder') {
            return item;
        }
        let sev: Severity | undefined;
        let lastAt = 0;
        let errors24: number | undefined;
        let muted = 0;
        let preview: {at: number; text: string} | undefined;
        for (const id of item.channelIds) {
            const c = infos.get(id);
            const stats = known.get(id)?.stats;
            sev = worst(sev, stats?.sev);
            lastAt = Math.max(lastAt, c?.lastPostAt || 0);
            muted += c?.muted ? 1 : 0;
            if (stats) {
                errors24 = (errors24 || 0) + stats.errors24;
                if (c && (stats.sev === 'error' || c.isUnread) && stats.lastMessage && (!preview || stats.lastAt > preview.at)) {
                    preview = {at: stats.lastAt, text: `${shortName(c.display)}: ${stats.lastMessage}`};
                }
            }
        }
        const row: FolderData = {
            sev,
            count: item.count,
            unread: item.unreadCount,
            alert: item.mentions > 0 || sev === 'error',
            mentions: item.mentions,
            age: age(lastAt, now),
            preview: item.collapsed && preview ? preview.text : '',
            subfolders: item.collapsed ? (children.get(item.nodeId) || []).map((n) => n.label).join('·') : '',
            errors24,
            muted,
            lastAt,
        };
        return {...item, row};
    });
}

/** The rows under a folder set to "Errors only" keep only channels whose latest post is an error; under "Sort: activity" the channels
 *  of each folder come newest first. Both cover the folder's sub-folders, and the folder row says which is on. */
export function arrange(items: FlattenedItem[], byActivity: Set<string>, errorsOnly: Set<string>, infos: Map<string, ChannelInfo>): FlattenedItem[] {
    const out: FlattenedItem[] = [];
    const open: Array<{depth: number; sort: boolean; errors: boolean}> = [];
    let run: FlattenedItem[] = [];
    const lastAt = (i: FlattenedItem) => (i.type === 'channel' ? infos.get(i.channelId)?.lastPostAt || 0 : 0);
    const flush = () => {
        out.push(...(open[open.length - 1]?.sort ? [...run].sort((a, b) => lastAt(b) - lastAt(a)) : run));
        run = [];
    };
    for (const item of items) {
        if (item.type === 'channel' && item.depth !== undefined) {
            while (open.length && open[open.length - 1].depth >= item.depth) {
                flush();
                open.pop();
            }
            if (!open[open.length - 1]?.errors || item.row?.sev === 'error') {
                run.push(item);
            }
            continue;
        }
        flush();
        if (item.type !== 'folder') {
            open.length = 0;
            out.push(item);
            continue;
        }
        while (open.length && open[open.length - 1].depth >= item.depth) {
            open.pop();
        }
        const above = open[open.length - 1];
        const state = {depth: item.depth, sort: byActivity.has(item.nodeId) || Boolean(above?.sort), errors: errorsOnly.has(item.nodeId) || Boolean(above?.errors)};
        open.push(state);
        out.push(item.row ? {...item, row: {...item.row, byActivity: byActivity.has(item.nodeId), errorsOnly: errorsOnly.has(item.nodeId)}} : item);
    }
    flush();
    return out;
}
