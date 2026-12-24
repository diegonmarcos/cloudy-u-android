// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the live figures of the dense sidebar. Per channel: its latest posts (again when its last post time moves) and its member
// count, fetched with a small concurrency and kept in memory. The filter chip in use and the header totals live here too.

import {BehaviorSubject} from 'rxjs';

import NetworkManager from '@managers/network_manager';
import {logDebug} from '@utils/log';

import {channelStats, type ChannelStats, type StatPost} from './stats';

export type Filter = 'all' | 'unread' | 'errors' | 'mentions' | 'muted' | 'feeds';

export type Known = {stats?: ChannelStats; members?: number; at?: number};

export type Totals = {channels: number; unread: number; errors: number; errors1h: number; mentions: number; muted: number; feeds: number; tree?: number};

export const PAGE = 60;
const PARALLEL = 4;

export const known$ = new BehaviorSubject<{channels: Map<string, Known>; syncedAt: number}>({channels: new Map(), syncedAt: 0});
export const filter$ = new BehaviorSubject<Filter>('all');
export const totals$ = new BehaviorSubject<Totals>({channels: 0, unread: 0, errors: 0, errors1h: 0, mentions: 0, muted: 0, feeds: 0});

const queue = new Map<string, {serverUrl: string; at: number}>();
let running = 0;
let flush: ReturnType<typeof setTimeout> | undefined;
const done = new Map<string, Known>();

const publish = () => {
    flush = undefined;
    const channels = new Map(known$.value.channels);
    done.forEach((v, k) => channels.set(k, v));
    done.clear();
    known$.next({channels, syncedAt: Date.now()});
};

async function fetchOne(serverUrl: string, id: string, at: number) {
    const before = known$.value.channels.get(id);
    try {
        const client = NetworkManager.getClient(serverUrl);
        const page = await client.getPosts(id, 0, PAGE);
        const posts = Object.values(page.posts || {}) as StatPost[];
        const members = before?.members ?? (await client.getChannelStats(id)).member_count;
        done.set(id, {stats: channelStats(posts, Date.now(), PAGE), members, at});
    } catch (error) {
        logDebug('c3_slack: channel figures not read', id, error);
        done.set(id, {...before, at});
    }
    flush = flush || setTimeout(publish, 500);
}

const finished = () => {
    running--;
    pump();
};

function pump() {
    while (running < PARALLEL && queue.size) {
        const [id, job] = queue.entries().next().value as [string, {serverUrl: string; at: number}];
        queue.delete(id);
        running++;
        fetchOne(job.serverUrl, id, job.at).finally(finished);
    }
}

/** Fetch the figures of every channel whose last post time is not the one already read. */
export function ensureStats(serverUrl: string, channels: Array<{id: string; lastPostAt: number}>) {
    for (const c of channels) {
        if (known$.value.channels.get(c.id)?.at !== c.lastPostAt) {
            queue.set(c.id, {serverUrl, at: c.lastPostAt});
        }
    }
    pump();
}

/** Ages move with the clock: tell the observers to redraw. */
export const tick = () => known$.next({...known$.value});
